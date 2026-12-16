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
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import java.util.UUID

class HabitViewModel(
    private val repository: HabitRepository = InMemoryHabitRepository(),
    private val currentTimeMillisProvider: () -> Long = { System.currentTimeMillis() },
    private val timeZoneProvider: () -> TimeZone = { TimeZone.currentSystemDefault() },
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) : ViewModel() {

    private val persistMutex = Mutex()
    private var activeHabitsById: Map<String, Habit> = emptyMap()
    private var lastDeletedHabit: Habit? = null

    private val _uiState = MutableStateFlow(HabitUiState())
    val uiState: StateFlow<HabitUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.observeActiveHabits().collect { habits ->
                activeHabitsById = habits.associateBy { it.id }
                syncUiStateFromHabits(habits)
            }
        }
    }

    fun refreshForCurrentDate() {
        syncUiStateFromHabits(activeHabitsById.values.toList())
    }

    fun openCreateHabitDialog() {
        _uiState.update { current ->
            current.copy(
                editorDialog = HabitEditorDialogState(
                    habitId = null,
                    draftTitle = "",
                    intervalValueInput = Habit.DEFAULT_INTERVAL_VALUE.toString(),
                    intervalUnit = Habit.DEFAULT_INTERVAL_UNIT,
                    scheduledDays = Habit.DEFAULT_SCHEDULED_DAYS,
                    scheduledTimes = Habit.DEFAULT_SCHEDULED_TIMES,
                    showTitleError = false,
                    showIntervalError = false,
                    showScheduleError = false,
                ),
            )
        }
    }

    fun openEditHabitDialog(habitId: String) {
        val habit = activeHabitsById[habitId] ?: return
        _uiState.update { current ->
            current.copy(
                editorDialog = HabitEditorDialogState(
                    habitId = habit.id,
                    draftTitle = habit.title,
                    intervalValueInput = habit.intervalValue.toString(),
                    intervalUnit = if (habit.intervalUnit == IntervalUnit.UNSCHEDULED) {
                        IntervalUnit.DAYS
                    } else {
                        habit.intervalUnit
                    },
                    scheduledDays = habit.scheduledDays.ifEmpty { Habit.DEFAULT_SCHEDULED_DAYS },
                    scheduledTimes = habit.scheduledTimes.ifEmpty { Habit.DEFAULT_SCHEDULED_TIMES },
                    showTitleError = false,
                    showIntervalError = false,
                    showScheduleError = false,
                ),
            )
        }
    }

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

    fun onDialogIntervalUnitChange(newUnit: IntervalUnit) {
        _uiState.update { current ->
            val dialog = current.editorDialog ?: return@update current
            current.copy(
                editorDialog = dialog.copy(
                    intervalUnit = newUnit,
                    showIntervalError = false,
                    showScheduleError = false,
                ),
            )
        }
    }

    fun onDialogToggleScheduledDay(day: DayOfWeek) {
        _uiState.update { current ->
            val dialog = current.editorDialog ?: return@update current
            val updatedDays = if (day in dialog.scheduledDays) {
                dialog.scheduledDays - day
            } else {
                dialog.scheduledDays + day
            }
            current.copy(
                editorDialog = dialog.copy(
                    scheduledDays = updatedDays,
                    showScheduleError = false,
                ),
            )
        }
    }

    fun onDialogScheduledDaysChange(days: Set<DayOfWeek>) {
        _uiState.update { current ->
            val dialog = current.editorDialog ?: return@update current
            current.copy(
                editorDialog = dialog.copy(
                    scheduledDays = days,
                    showScheduleError = false,
                ),
            )
        }
    }

    fun onDialogScheduledTimesChange(times: List<LocalTime>) {
        _uiState.update { current ->
            val dialog = current.editorDialog ?: return@update current
            current.copy(
                editorDialog = dialog.copy(
                    scheduledTimes = times.distinct().sorted(),
                    showScheduleError = false,
                ),
            )
        }
    }

    fun onDialogAddScheduledTime(time: LocalTime) {
        _uiState.update { current ->
            val dialog = current.editorDialog ?: return@update current
            current.copy(
                editorDialog = dialog.copy(
                    scheduledTimes = (dialog.scheduledTimes + time).distinct().sorted(),
                    showScheduleError = false,
                ),
            )
        }
    }

    fun onDialogRemoveScheduledTime(time: LocalTime) {
        _uiState.update { current ->
            val dialog = current.editorDialog ?: return@update current
            current.copy(
                editorDialog = dialog.copy(
                    scheduledTimes = dialog.scheduledTimes.filterNot { it == time },
                    showScheduleError = false,
                ),
            )
        }
    }

    fun dismissHabitDialog() {
        _uiState.update { current ->
            current.copy(editorDialog = null)
        }
    }

    fun saveHabitFromDialog() {
        val dialog = _uiState.value.editorDialog ?: return
        val trimmedTitle = dialog.draftTitle.trim()
        val parsedInterval = dialog.intervalValueInput.toIntOrNull()
        val isTitleInvalid = trimmedTitle.isEmpty()
        val isIntervalInvalid = (dialog.intervalUnit == IntervalUnit.HOURS || dialog.intervalUnit == IntervalUnit.DAYS) &&
            (parsedInterval == null || parsedInterval < 1)
        val isScheduleInvalid = dialog.intervalUnit == IntervalUnit.PRESCHEDULED &&
            (dialog.scheduledDays.isEmpty() || dialog.scheduledTimes.isEmpty())

        if (isTitleInvalid || isIntervalInvalid || isScheduleInvalid) {
            _uiState.update { current ->
                current.copy(
                    editorDialog = dialog.copy(
                        showTitleError = isTitleInvalid,
                        showIntervalError = isIntervalInvalid,
                        showScheduleError = isScheduleInvalid,
                    ),
                )
            }
            return
        }

        val effectiveIntervalValue = parsedInterval ?: Habit.DEFAULT_INTERVAL_VALUE
        val effectiveDays = if (dialog.intervalUnit == IntervalUnit.PRESCHEDULED) {
            dialog.scheduledDays
        } else {
            emptySet()
        }
        val effectiveTimes = if (dialog.intervalUnit == IntervalUnit.PRESCHEDULED) {
            dialog.scheduledTimes.distinct().sorted()
        } else {
            emptyList()
        }

        if (dialog.habitId == null) {
            createHabit(
                title = trimmedTitle,
                intervalValue = effectiveIntervalValue,
                intervalUnit = dialog.intervalUnit,
                scheduledDays = effectiveDays,
                scheduledTimes = effectiveTimes,
            )
        } else {
            updateHabit(
                habitId = dialog.habitId,
                newTitle = trimmedTitle,
                intervalValue = effectiveIntervalValue,
                intervalUnit = dialog.intervalUnit,
                scheduledDays = effectiveDays,
                scheduledTimes = effectiveTimes,
            )
        }
        dismissHabitDialog()
    }

    fun createHabit(
        title: String,
        intervalValue: Int = Habit.DEFAULT_INTERVAL_VALUE,
        intervalUnit: IntervalUnit = Habit.DEFAULT_INTERVAL_UNIT,
        scheduledDays: Set<DayOfWeek> = emptySet(),
        scheduledTimes: List<LocalTime> = emptyList(),
    ) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return

        val nowMillis = currentTimeMillisProvider()
        val timeZone = timeZoneProvider()
        val safeIntervalValue = intervalValue.coerceAtLeast(1)
        val normalizedTimes = scheduledTimes.distinct().sorted()
        val newHabit = Habit(
            id = idGenerator(),
            title = trimmed,
            intervalValue = safeIntervalValue,
            intervalUnit = intervalUnit,
            scheduledDays = scheduledDays,
            scheduledTimes = normalizedTimes,
            lastCompletedEpochDay = null,
            lastCompletedTimestamp = null,
            nextDueTimestamp = HabitScheduler.calculateNextDueOnCreate(
                nowMillis = nowMillis,
                intervalUnit = intervalUnit,
                scheduledDays = scheduledDays,
                scheduledTimes = normalizedTimes,
                timeZone = timeZone,
            ),
            completedCount = 0,
            updatedAt = nowMillis,
            isDeleted = false,
        )
        activeHabitsById = activeHabitsById + (newHabit.id to newHabit)
        syncUiStateFromHabits(activeHabitsById.values.toList(), nowMillis, timeZone)
        persistHabit(newHabit)
    }

    fun updateHabit(
        habitId: String,
        newTitle: String,
        intervalValue: Int,
        intervalUnit: IntervalUnit,
        scheduledDays: Set<DayOfWeek> = emptySet(),
        scheduledTimes: List<LocalTime> = emptyList(),
    ) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return
        val existing = activeHabitsById[habitId] ?: return

        val nowMillis = currentTimeMillisProvider()
        val timeZone = timeZoneProvider()
        val safeIntervalValue = intervalValue.coerceAtLeast(1)
        val normalizedTimes = scheduledTimes.distinct().sorted()
        val scheduleChanged = existing.intervalValue != safeIntervalValue ||
            existing.intervalUnit != intervalUnit ||
            existing.scheduledDays != scheduledDays ||
            existing.scheduledTimes != normalizedTimes

        val recalculatedNextDue = if (scheduleChanged) {
            when {
                intervalUnit == IntervalUnit.UNSCHEDULED -> null
                intervalUnit == IntervalUnit.PRESCHEDULED -> HabitScheduler.calculateNextDueOnCreate(
                    nowMillis = nowMillis,
                    intervalUnit = intervalUnit,
                    scheduledDays = scheduledDays,
                    scheduledTimes = normalizedTimes,
                    timeZone = timeZone,
                )

                existing.lastCompletedTimestamp != null -> HabitScheduler.calculateNextDueAfterCompletion(
                    completedAtMillis = existing.lastCompletedTimestamp,
                    intervalValue = safeIntervalValue,
                    intervalUnit = intervalUnit,
                    timeZone = timeZone,
                )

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
            scheduledDays = scheduledDays,
            scheduledTimes = normalizedTimes,
            nextDueTimestamp = recalculatedNextDue,
            updatedAt = nowMillis,
        )
        activeHabitsById = activeHabitsById + (updatedHabit.id to updatedHabit)
        syncUiStateFromHabits(activeHabitsById.values.toList(), nowMillis, timeZone)
        persistHabit(updatedHabit)
    }

    fun toggleHabitCompleted(habitId: String) {
        val existing = activeHabitsById[habitId] ?: return
        val nowMillis = currentTimeMillisProvider()
        val timeZone = timeZoneProvider()
        val wasCompleted = HabitScheduler.isCompletedForCurrentCycle(existing, nowMillis, timeZone)
        val nextCompleted = !wasCompleted
        val nextCount = if (nextCompleted) {
            existing.completedCount + 1
        } else {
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
                    scheduledDays = existing.scheduledDays,
                    scheduledTimes = existing.scheduledTimes,
                    currentDueTimestamp = existing.nextDueTimestamp,
                ),
                completedCount = nextCount,
                updatedAt = nowMillis,
            )
        } else {
            existing.copy(
                lastCompletedEpochDay = null,
                lastCompletedTimestamp = null,
                nextDueTimestamp = when (existing.intervalUnit) {
                    IntervalUnit.HOURS, IntervalUnit.DAYS, IntervalUnit.PRESCHEDULED -> nowMillis
                    IntervalUnit.UNSCHEDULED -> null
                },
                completedCount = nextCount,
                updatedAt = nowMillis,
            )
        }

        activeHabitsById = activeHabitsById + (updatedHabit.id to updatedHabit)
        syncUiStateFromHabits(activeHabitsById.values.toList(), nowMillis, timeZone)
        persistHabit(updatedHabit)
    }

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

    fun dismissUndoDelete() {
        lastDeletedHabit = null
        _uiState.update { current ->
            current.copy(pendingUndoDelete = null)
        }
    }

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
                    scheduledDays = habit.scheduledDays,
                    scheduledTimes = habit.scheduledTimes,
                    intervalLabel = HabitScheduler.formatIntervalLabel(
                        intervalValue = habit.intervalValue,
                        intervalUnit = habit.intervalUnit,
                        scheduledDays = habit.scheduledDays,
                        scheduledTimes = habit.scheduledTimes,
                    ),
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
        const val COMPLETION_MESSAGE = "Great job showing up today!"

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
