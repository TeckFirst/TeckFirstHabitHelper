package com.TeckFirst.TeckFirstHabitHelper

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitRepository
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitScheduler
import com.TeckFirst.TeckFirstHabitHelper.domain.InMemoryHabitRepository
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.TimeZone
import java.util.UUID

/**
 * Screen-level ViewModel driving the Habit Tracker under MVVM + Unidirectional Data Flow (UDF).
 *
 * Uses manual constructor injection for the [repository], clock ([currentTimeMillisProvider]),
 * time zone ([timeZoneProvider]), and UUID generator ([idGenerator]) so cycle rollovers,
 * timezone edge cases, and CRUD transitions are deterministic in unit tests.
 */
class HabitViewModel(
    private val repository: HabitRepository = InMemoryHabitRepository(),
    private val currentTimeMillisProvider: () -> Long = { System.currentTimeMillis() },
    private val timeZoneProvider: () -> TimeZone = { TimeZone.currentSystemDefault() },
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) : ViewModel() {

    // Serializes asynchronous repository writes so rapid taps (e.g., toggle + edit) cannot persist out of order.
    private val persistMutex = Mutex()
    // Local cache of active habits enabling optimistic UI updates before Room emits the updated Flow.
    private var activeHabitsById: Map<String, Habit> = emptyMap()
    private var lastDeletedHabit: Habit? = null

    private val _uiState = MutableStateFlow(HabitUiState())

    /** Observed by the Compose UI to render the current habit list, dialog state, and Undo banner. */
    val uiState: StateFlow<HabitUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.observeActiveHabits().collect { habits ->
                activeHabitsById = habits.associateBy { it.id }
                syncUiStateFromHabits(habits)
            }
        }
    }

    /**
     * Re-evaluates cycle completion status and due-status badges against the current clock.
     * Invoked on lifecycle resume and periodic UI ticks so habits flip back to "Due now" automatically.
     */
    fun refreshForCurrentDate() {
        syncUiStateFromHabits(activeHabitsById.values.toList())
    }

    /** Opens the Create/Edit dialog pre-populated with default daily-habit values. */
    fun openCreateHabitDialog() {
        _uiState.update { current ->
            current.copy(
                editorDialog = HabitEditorDialogState(
                    habitId = null,
                    draftTitle = "",
                    intervalValueInput = Habit.DEFAULT_INTERVAL_VALUE.toString(),
                    intervalUnit = Habit.DEFAULT_INTERVAL_UNIT,
                    showTitleError = false,
                    showIntervalError = false,
                ),
            )
        }
    }

    /**
     * Opens the editor dialog populated with an existing habit's fields.
     * No-ops if [habitId] is not currently active.
     */
    fun openEditHabitDialog(habitId: String) {
        val habit = activeHabitsById[habitId] ?: return
        _uiState.update { current ->
            current.copy(
                editorDialog = HabitEditorDialogState(
                    habitId = habit.id,
                    draftTitle = habit.title,
                    intervalValueInput = habit.intervalValue.toString(),
                    // The V0.4 dialog only exposes HOURS and DAYS chips; map legacy/placeholder UNSCHEDULED to DAYS.
                    intervalUnit = if (habit.intervalUnit == IntervalUnit.UNSCHEDULED) {
                        IntervalUnit.DAYS
                    } else {
                        habit.intervalUnit
                    },
                    showTitleError = false,
                    showIntervalError = false,
                ),
            )
        }
    }

    /** Updates the dialog's draft title and clears any prior title validation error. */
    fun onDialogTitleChange(newTitle: String) {
        _uiState.update { current ->
            val dialog = current.editorDialog ?: return@update current
            current.copy(
                editorDialog = dialog.copy(
                    draftTitle = newTitle,
                    showTitleError = false,
                ),
            )
        }
    }

    /** Sanitizes interval input to at most 3 ASCII digits and clears any prior interval error. */
    fun onDialogIntervalValueChange(newValue: String) {
        val sanitized = newValue.filter { it.isDigit() }.take(3)
        _uiState.update { current ->
            val dialog = current.editorDialog ?: return@update current
            current.copy(
                editorDialog = dialog.copy(
                    intervalValueInput = sanitized,
                    showIntervalError = false,
                ),
            )
        }
    }

    /** Switches the selected repeating unit in the active editor dialog. */
    fun onDialogIntervalUnitChange(newUnit: IntervalUnit) {
        _uiState.update { current ->
            val dialog = current.editorDialog ?: return@update current
            current.copy(
                editorDialog = dialog.copy(
                    intervalUnit = newUnit,
                    showIntervalError = false,
                ),
            )
        }
    }

    /** Closes the Create/Edit dialog without saving draft changes. */
    fun dismissHabitDialog() {
        _uiState.update { current ->
            current.copy(editorDialog = null)
        }
    }

    /**
     * Validates the active editor dialog and commits either a create or update operation.
     * Leaves the dialog open with inline error flags if the title is blank or a scheduled interval is `< 1`.
     */
    fun saveHabitFromDialog() {
        val dialog = _uiState.value.editorDialog ?: return
        val trimmedTitle = dialog.draftTitle.trim()
        val parsedInterval = dialog.intervalValueInput.toIntOrNull()
        val isTitleInvalid = trimmedTitle.isEmpty()
        val isIntervalInvalid = dialog.intervalUnit != IntervalUnit.UNSCHEDULED &&
            (parsedInterval == null || parsedInterval < 1)

        if (isTitleInvalid || isIntervalInvalid) {
            _uiState.update { current ->
                current.copy(
                    editorDialog = dialog.copy(
                        showTitleError = isTitleInvalid,
                        showIntervalError = isIntervalInvalid,
                    ),
                )
            }
            return
        }

        val effectiveIntervalValue = parsedInterval ?: Habit.DEFAULT_INTERVAL_VALUE
        if (dialog.habitId == null) {
            createHabit(
                title = trimmedTitle,
                intervalValue = effectiveIntervalValue,
                intervalUnit = dialog.intervalUnit,
            )
        } else {
            updateHabit(
                habitId = dialog.habitId,
                newTitle = trimmedTitle,
                intervalValue = effectiveIntervalValue,
                intervalUnit = dialog.intervalUnit,
            )
        }
        dismissHabitDialog()
    }

    /**
     * Creates a new habit that starts immediately due (for scheduled units) and persists it asynchronously.
     * Blank titles are ignored; non-positive [intervalValue] values are clamped to `1`.
     */
    fun createHabit(
        title: String,
        intervalValue: Int = Habit.DEFAULT_INTERVAL_VALUE,
        intervalUnit: IntervalUnit = Habit.DEFAULT_INTERVAL_UNIT,
    ) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return

        val nowMillis = currentTimeMillisProvider()
        val safeIntervalValue = intervalValue.coerceAtLeast(1)
        val newHabit = Habit(
            id = idGenerator(),
            title = trimmed,
            intervalValue = safeIntervalValue,
            intervalUnit = intervalUnit,
            lastCompletedEpochDay = null,
            lastCompletedTimestamp = null,
            nextDueTimestamp = HabitScheduler.calculateNextDueOnCreate(nowMillis, intervalUnit),
            completedCount = 0,
            updatedAt = nowMillis,
            isDeleted = false,
        )
        // Update local cache and UI state immediately so new rows appear without waiting for disk I/O.
        activeHabitsById = activeHabitsById + (newHabit.id to newHabit)
        syncUiStateFromHabits(activeHabitsById.values.toList(), nowMillis)
        persistHabit(newHabit)
    }

    /**
     * Updates an existing habit's title and/or repeating schedule while preserving its completion history.
     *
     * If the cadence changes, `nextDueTimestamp` is recalculated from the last completion timestamp
     * (or legacy V0.3 epoch day for `DAYS` habits) so the updated schedule takes effect immediately.
     */
    fun updateHabit(
        habitId: String,
        newTitle: String,
        intervalValue: Int,
        intervalUnit: IntervalUnit,
    ) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return
        val existing = activeHabitsById[habitId] ?: return

        val nowMillis = currentTimeMillisProvider()
        val timeZone = timeZoneProvider()
        val safeIntervalValue = intervalValue.coerceAtLeast(1)
        val scheduleChanged = existing.intervalValue != safeIntervalValue ||
            existing.intervalUnit != intervalUnit

        val recalculatedNextDue = if (scheduleChanged) {
            when {
                intervalUnit == IntervalUnit.UNSCHEDULED -> null
                existing.lastCompletedTimestamp != null -> HabitScheduler.calculateNextDueAfterCompletion(
                    completedAtMillis = existing.lastCompletedTimestamp,
                    intervalValue = safeIntervalValue,
                    intervalUnit = intervalUnit,
                    timeZone = timeZone,
                )

                // Preserve completion credit for legacy V0.3 rows that only have lastCompletedEpochDay.
                existing.lastCompletedEpochDay != null && intervalUnit == IntervalUnit.DAYS -> {
                    HabitScheduler.resolveEffectiveNextDueTimestamp(
                        habit = existing.copy(
                            intervalValue = safeIntervalValue,
                            intervalUnit = intervalUnit,
                            nextDueTimestamp = null,
                        ),
                        timeZone = timeZone,
                    )
                }

                else -> HabitScheduler.calculateNextDueOnCreate(nowMillis, intervalUnit)
            }
        } else {
            existing.nextDueTimestamp
        }

        val updatedHabit = existing.copy(
            title = trimmed,
            intervalValue = safeIntervalValue,
            intervalUnit = intervalUnit,
            nextDueTimestamp = recalculatedNextDue,
            updatedAt = nowMillis,
        )
        activeHabitsById = activeHabitsById + (updatedHabit.id to updatedHabit)
        syncUiStateFromHabits(activeHabitsById.values.toList(), nowMillis, timeZone)
        persistHabit(updatedHabit)
    }

    /**
     * Toggles a habit's completion state for the active cycle.
     *
     * Marking complete increments [Habit.completedCount] and advances `nextDueTimestamp`.
     * Unchecking decrements [Habit.completedCount] (clamped at `0`), clears completion timestamps,
     * and makes the habit immediately due again.
     */
    fun toggleHabitCompleted(habitId: String) {
        val existing = activeHabitsById[habitId] ?: return
        val nowMillis = currentTimeMillisProvider()
        val timeZone = timeZoneProvider()
        val wasCompleted = HabitScheduler.isCompletedForCurrentCycle(existing, nowMillis, timeZone)
        val nextCompleted = !wasCompleted
        val nextCount = if (nextCompleted) {
            existing.completedCount + 1
        } else {
            // Defensive floor prevents negative counts if historical data was ever zeroed out.
            (existing.completedCount - 1).coerceAtLeast(0)
        }

        val updatedHabit = if (nextCompleted) {
            existing.copy(
                lastCompletedEpochDay = HabitScheduler.epochDayFor(nowMillis, timeZone),
                lastCompletedTimestamp = nowMillis,
                nextDueTimestamp = HabitScheduler.calculateNextDueAfterCompletion(
                    completedAtMillis = nowMillis,
                    intervalValue = existing.intervalValue,
                    intervalUnit = existing.intervalUnit,
                    timeZone = timeZone,
                ),
                completedCount = nextCount,
                updatedAt = nowMillis,
            )
        } else {
            existing.copy(
                lastCompletedEpochDay = null,
                lastCompletedTimestamp = null,
                nextDueTimestamp = HabitScheduler.calculateNextDueOnCreate(nowMillis, existing.intervalUnit),
                completedCount = nextCount,
                updatedAt = nowMillis,
            )
        }

        activeHabitsById = activeHabitsById + (updatedHabit.id to updatedHabit)
        syncUiStateFromHabits(activeHabitsById.values.toList(), nowMillis, timeZone)
        persistHabit(updatedHabit)
    }

    /**
     * Soft-deletes [habitId] by setting `isDeleted = true` rather than removing the row,
     * and exposes a [DeletedHabitNotice] so the UI can offer an Undo snackbar.
     */
    fun deleteHabit(habitId: String) {
        val existing = activeHabitsById[habitId] ?: return
        val nowMillis = currentTimeMillisProvider()
        val deletedHabit = existing.copy(
            isDeleted = true,
            updatedAt = nowMillis,
        )
        lastDeletedHabit = deletedHabit
        activeHabitsById = activeHabitsById - habitId
        syncUiStateFromHabits(
            habits = activeHabitsById.values.toList(),
            nowMillis = nowMillis,
            pendingUndoOverride = DeletedHabitNotice(
                habitId = deletedHabit.id,
                title = deletedHabit.title,
            ),
        )
        persistHabit(deletedHabit)
    }

    /** Restores the most recently soft-deleted habit by flipping `isDeleted` back to `false`. */
    fun undoDeleteHabit() {
        val deleted = lastDeletedHabit ?: return
        val nowMillis = currentTimeMillisProvider()
        val restoredHabit = deleted.copy(
            isDeleted = false,
            updatedAt = nowMillis,
        )
        lastDeletedHabit = null
        activeHabitsById = activeHabitsById + (restoredHabit.id to restoredHabit)
        syncUiStateFromHabits(
            habits = activeHabitsById.values.toList(),
            nowMillis = nowMillis,
            clearPendingUndo = true,
        )
        persistHabit(restoredHabit)
    }

    /** Clears the transient Undo notice once the snackbar is dismissed without action. */
    fun dismissUndoDelete() {
        lastDeletedHabit = null
        _uiState.update { current ->
            current.copy(pendingUndoDelete = null)
        }
    }

    /**
     * Projects domain [habits] into a sorted, partitioned [HabitUiState] snapshot for the given clock/timezone.
     */
    private fun syncUiStateFromHabits(
        habits: List<Habit>,
        nowMillis: Long = currentTimeMillisProvider(),
        timeZone: TimeZone = timeZoneProvider(),
        pendingUndoOverride: DeletedHabitNotice? = null,
        clearPendingUndo: Boolean = false,
    ) {
        val sortedItems = HabitScheduler.sortedForTime(habits, nowMillis, timeZone)
            .map { habit ->
                val completedForCycle = HabitScheduler.isCompletedForCurrentCycle(habit, nowMillis, timeZone)
                HabitItemUiState(
                    id = habit.id,
                    title = habit.title,
                    isCompletedToday = completedForCycle,
                    completedCount = habit.completedCount,
                    intervalValue = habit.intervalValue,
                    intervalUnit = habit.intervalUnit,
                    intervalLabel = HabitScheduler.formatIntervalLabel(habit.intervalValue, habit.intervalUnit),
                    dueStatusBadge = HabitScheduler.formatDueStatusBadge(habit, nowMillis, timeZone),
                    nextDueTimestamp = HabitScheduler.resolveEffectiveNextDueTimestamp(habit, timeZone),
                    completionMessage = if (completedForCycle) COMPLETION_MESSAGE else "",
                )
            }
        val (completed, remaining) = sortedItems.partition { it.isCompletedToday }

        _uiState.update { current ->
            current.copy(
                habits = sortedItems,
                remainingToday = remaining,
                completedToday = completed,
                pendingUndoDelete = when {
                    clearPendingUndo -> null
                    pendingUndoOverride != null -> pendingUndoOverride
                    else -> current.pendingUndoDelete
                },
            )
        }
    }

    private fun persistHabit(habit: Habit) {
        viewModelScope.launch {
            persistMutex.withLock {
                repository.upsertHabit(habit)
            }
        }
    }

    companion object {
        /** Supportive feedback shown beneath any habit currently marked complete for its active cycle. */
        const val COMPLETION_MESSAGE = "Great job showing up today!"

        /**
         * Manual [ViewModelProvider.Factory] wiring [HabitViewModel] dependencies without a DI framework.
         */
        fun factory(
            repository: HabitRepository,
            currentTimeMillisProvider: () -> Long = { System.currentTimeMillis() },
            timeZoneProvider: () -> TimeZone = { TimeZone.currentSystemDefault() },
            idGenerator: () -> String = { UUID.randomUUID().toString() },
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(HabitViewModel::class.java)) {
                    return HabitViewModel(
                        repository = repository,
                        currentTimeMillisProvider = currentTimeMillisProvider,
                        timeZoneProvider = timeZoneProvider,
                        idGenerator = idGenerator,
                    ) as T
                }
                throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
            }
        }
    }
}
