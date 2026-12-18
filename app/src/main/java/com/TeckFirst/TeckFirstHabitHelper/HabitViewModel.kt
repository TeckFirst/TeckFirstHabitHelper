package com.TeckFirst.TeckFirstHabitHelper

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.TeckFirst.TeckFirstHabitHelper.domain.BackupImportResult
import com.TeckFirst.TeckFirstHabitHelper.domain.BounceBackMode
import com.TeckFirst.TeckFirstHabitHelper.domain.CompletionStatus
import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitBackupService
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitCompletionLog
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitRecoveryEngine
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitReminderScheduler
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitRepository
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitScheduler
import com.TeckFirst.TeckFirstHabitHelper.domain.InMemoryHabitRepository
import com.TeckFirst.TeckFirstHabitHelper.domain.InMemoryThemePreferenceRepository
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import com.TeckFirst.TeckFirstHabitHelper.domain.NoOpHabitReminderScheduler
import com.TeckFirst.TeckFirstHabitHelper.domain.ThemeMode
import com.TeckFirst.TeckFirstHabitHelper.domain.ThemePreferenceRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Screen-level ViewModel driving the Habit Tracker, Habit Detail, and Settings screens under MVVM + UDF.
 *
 * Uses manual constructor injection for [repository], clock ([currentTimeMillisProvider]),
 * timezone ([timeZoneProvider]), UUID generation ([idGenerator]), [reminderScheduler], and
 * [backupService] so interval rollovers, prescheduled slot transitions, completion log history,
 * bounce-back recovery, and local JSON backup/restore are deterministic in unit tests.
 */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTime::class, ExperimentalUuidApi::class)
class HabitViewModel(
    private val repository: HabitRepository = InMemoryHabitRepository(),
    private val currentTimeMillisProvider: () -> Long = { System.currentTimeMillis() },
    private val timeZoneProvider: () -> TimeZone = { TimeZone.currentSystemDefault() },
    private val idGenerator: () -> String = { Uuid.random().toString() },
    private val reminderScheduler: HabitReminderScheduler = NoOpHabitReminderScheduler,
    private val themePreferenceRepository: ThemePreferenceRepository = InMemoryThemePreferenceRepository(),
    private val backupService: HabitBackupService = HabitBackupService(
        repository = repository,
        clockMillisProvider = currentTimeMillisProvider,
        themePreferenceRepository = themePreferenceRepository,
    ),
) : ViewModel() {

    // Serializes async repository writes so rapid taps (e.g., toggle + undo + edit) cannot persist out of order.
    private val persistMutex = Mutex()
    // Local caches enabling optimistic UI updates before Room emits the updated Flow.
    private var activeHabitsById: Map<String, Habit> = emptyMap()
    private var logsByHabitId: Map<String, List<HabitCompletionLog>> = emptyMap()
    private var lastDeletedHabit: Habit? = null

    private val selectedHabitIdFlow = MutableStateFlow<String?>(null)
    private var retroactiveDialogState: RetroactiveLogDialogState? = null

    private val _uiState = MutableStateFlow(
        HabitUiState(themeMode = themePreferenceRepository.themeMode.value),
    )

    /** Observed by the Compose UI to render the habit list, Habit Detail history, dialogs, and Undo banner. */
    val uiState: StateFlow<HabitUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            themePreferenceRepository.themeMode.collect { mode ->
                _uiState.update { current -> current.copy(themeMode = mode) }
            }
        }
        viewModelScope.launch {
            repository.observeActiveHabits().collect { habits ->
                activeHabitsById = habits.associateBy { it.id }
                syncUiStateFromHabits(habits)
            }
        }
        viewModelScope.launch {
            selectedHabitIdFlow
                .flatMapLatest { habitId ->
                    if (habitId == null) {
                        flowOf<Pair<String?, List<HabitCompletionLog>>>(null to emptyList())
                    } else {
                        repository.observeCompletionLogs(habitId).map { logs ->
                            Pair<String?, List<HabitCompletionLog>>(habitId, logs)
                        }
                    }
                }
                .collect { (habitId, logs) ->
                    if (habitId != null) {
                        logsByHabitId = logsByHabitId + (habitId to logs)
                        syncUiStateFromHabits(activeHabitsById.values.toList())
                    }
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

    /** Opens the Create/Edit dialog pre-populated with default daily and prescheduled form values. */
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
                    isReminderEnabled = false,
                    draftReminderMessage = "",
                    showTitleError = false,
                    showIntervalError = false,
                    showScheduleError = false,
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
                    // The editor exposes Days, Hours, and Scheduled chips; map placeholder UNSCHEDULED to DAYS.
                    intervalUnit = if (habit.intervalUnit == IntervalUnit.UNSCHEDULED) {
                        IntervalUnit.DAYS
                    } else {
                        habit.intervalUnit
                    },
                    // Pre-seed sensible defaults when editing an interval habit so switching to "Scheduled" is ready to save.
                    scheduledDays = habit.scheduledDays.ifEmpty { Habit.DEFAULT_SCHEDULED_DAYS },
                    scheduledTimes = habit.scheduledTimes.ifEmpty { Habit.DEFAULT_SCHEDULED_TIMES },
                    isReminderEnabled = habit.isReminderEnabled,
                    draftReminderMessage = habit.customReminderMessage.orEmpty(),
                    showTitleError = false,
                    showIntervalError = false,
                    showScheduleError = false,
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

    /** Switches the selected schedule mode in the active editor dialog and clears mode-specific errors. */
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

    /** Toggles a single [day] on or off in the active dialog's prescheduled day selection. */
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

    /** Replaces the active dialog's selected weekdays (e.g., via the "Every day" / "M/W/F" preset toggle). */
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

    /** Replaces the active dialog's prescheduled times, keeping them deduplicated and chronologically sorted. */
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

    /** Adds [time] to the active dialog's prescheduled time list, deduplicating and sorting chronologically. */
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

    /** Removes [time] from the active dialog's prescheduled time list. */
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

    /** Toggles whether motivational reminders are enabled inside the active editor dialog. */
    fun onDialogReminderEnabledChange(enabled: Boolean) {
        _uiState.update { current ->
            val dialog = current.editorDialog ?: return@update current
            current.copy(
                editorDialog = dialog.copy(isReminderEnabled = enabled),
            )
        }
    }

    /** Updates the optional custom motivational message inside the active editor dialog. */
    fun onDialogReminderMessageChange(message: String) {
        _uiState.update { current ->
            val dialog = current.editorDialog ?: return@update current
            current.copy(
                editorDialog = dialog.copy(draftReminderMessage = message.take(MAX_REMINDER_MESSAGE_LENGTH)),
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
     *
     * Keeps the dialog open with inline error flags if the title is blank, a `HOURS`/`DAYS`
     * interval is `< 1`, or a [IntervalUnit.PRESCHEDULED] habit is missing days or times.
     */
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
        // Clear prescheduled fields when saving a non-prescheduled habit so stale slots don't linger in Room.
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

        val normalizedReminderMessage = dialog.draftReminderMessage.trim().ifEmpty { null }

        if (dialog.habitId == null) {
            createHabit(
                title = trimmedTitle,
                intervalValue = effectiveIntervalValue,
                intervalUnit = dialog.intervalUnit,
                scheduledDays = effectiveDays,
                scheduledTimes = effectiveTimes,
                isReminderEnabled = dialog.isReminderEnabled,
                customReminderMessage = normalizedReminderMessage,
            )
        } else {
            updateHabit(
                habitId = dialog.habitId,
                newTitle = trimmedTitle,
                intervalValue = effectiveIntervalValue,
                intervalUnit = dialog.intervalUnit,
                scheduledDays = effectiveDays,
                scheduledTimes = effectiveTimes,
                isReminderEnabled = dialog.isReminderEnabled,
                customReminderMessage = normalizedReminderMessage,
            )
        }
        dismissHabitDialog()
    }

    /**
     * Creates a new habit with its initial `nextDueTimestamp` and persists it asynchronously.
     * Blank titles are ignored; non-positive [intervalValue] values are clamped to `1`, and
     * [scheduledTimes] are normalized (deduplicated + sorted).
     */
    fun createHabit(
        title: String,
        intervalValue: Int = Habit.DEFAULT_INTERVAL_VALUE,
        intervalUnit: IntervalUnit = Habit.DEFAULT_INTERVAL_UNIT,
        scheduledDays: Set<DayOfWeek> = emptySet(),
        scheduledTimes: List<LocalTime> = emptyList(),
        isReminderEnabled: Boolean = false,
        customReminderMessage: String? = null,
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
            isReminderEnabled = isReminderEnabled,
            customReminderMessage = customReminderMessage?.trim()?.ifEmpty { null },
        )
        // Update local cache and UI state immediately so new rows appear without waiting for disk I/O.
        activeHabitsById = activeHabitsById + (newHabit.id to newHabit)
        syncUiStateFromHabits(activeHabitsById.values.toList(), nowMillis, timeZone)
        syncReminderForHabit(newHabit)
        persistHabit(newHabit)
    }

    /**
     * Updates an existing habit's title, schedule, and reminder settings while preserving its completion count.
     *
     * Whenever the cadence or prescheduled slots change, `nextDueTimestamp` is recalculated:
     * - [IntervalUnit.PRESCHEDULED] snaps to the next upcoming slot from `nowMillis`.
     * - `HOURS`/`DAYS` recompute from the prior completion timestamp (or legacy V0.3 epoch day).
     */
    fun updateHabit(
        habitId: String,
        newTitle: String,
        intervalValue: Int,
        intervalUnit: IntervalUnit,
        scheduledDays: Set<DayOfWeek> = emptySet(),
        scheduledTimes: List<LocalTime> = emptyList(),
        isReminderEnabled: Boolean? = null,
        customReminderMessage: String? = null,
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
                // Prescheduled edits anchor from now so the user immediately sees the next valid slot on the new timetable.
                intervalUnit == IntervalUnit.PRESCHEDULED -> HabitScheduler.calculateNextDueOnCreate(
                    nowMillis = nowMillis,
                    intervalUnit = intervalUnit,
                    scheduledDays = scheduledDays,
                    scheduledTimes = normalizedTimes,
                    timeZone = timeZone,
                )

                existing.lastCompletedTimestamp != null -> HabitScheduler.calculateNextDueAfterCompletion(
                    completedAtMillis = requireNotNull(existing.lastCompletedTimestamp),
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

        val resolvedReminderEnabled = isReminderEnabled ?: existing.isReminderEnabled
        val resolvedReminderMessage = if (isReminderEnabled != null) {
            customReminderMessage?.trim()?.ifEmpty { null }
        } else {
            existing.customReminderMessage
        }

        val updatedHabit = existing.copy(
            title = trimmed,
            intervalValue = safeIntervalValue,
            intervalUnit = intervalUnit,
            scheduledDays = scheduledDays,
            scheduledTimes = normalizedTimes,
            nextDueTimestamp = recalculatedNextDue,
            updatedAt = nowMillis,
            isReminderEnabled = resolvedReminderEnabled,
            customReminderMessage = resolvedReminderMessage,
        )
        activeHabitsById = activeHabitsById + (updatedHabit.id to updatedHabit)
        syncUiStateFromHabits(activeHabitsById.values.toList(), nowMillis, timeZone)
        syncReminderForHabit(updatedHabit)
        persistHabit(updatedHabit)
    }

    /**
     * Toggles a habit's completion state for the active cycle.
     *
     * Marking complete appends an immutable [HabitCompletionLog] (classified as on-time or late
     * against the active `scheduledDueTimestamp`), increments [Habit.completedCount], and advances
     * `nextDueTimestamp`. Unchecking delegates to [reverseLatestCompletion] to delete the latest
     * log entry and restore prior scheduling state.
     */
    fun toggleHabitCompleted(habitId: String) {
        val existing = activeHabitsById[habitId] ?: return
        val nowMillis = currentTimeMillisProvider()
        val timeZone = timeZoneProvider()
        val wasCompleted = HabitScheduler.isCompletedForCurrentCycle(existing, nowMillis, timeZone)
        val nextCompleted = !wasCompleted

        if (!nextCompleted) {
            reverseLatestCompletion(habitId = habitId, requireExistingLog = false)
            return
        }

        val scheduledDue = HabitScheduler.resolveEffectiveNextDueTimestamp(existing, timeZone)
        val status = HabitScheduler.determineCompletionStatus(
            scheduledDueTimestamp = scheduledDue,
            actualActionTimestamp = nowMillis,
            intervalUnit = existing.intervalUnit,
            timeZone = timeZone,
        )
        val newLog = HabitCompletionLog(
            id = idGenerator(),
            habitId = existing.id,
            scheduledDueTimestamp = scheduledDue,
            actualActionTimestamp = nowMillis,
            status = status,
        )
        val updatedHabit = existing.copy(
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
            completedCount = existing.completedCount + 1,
            updatedAt = nowMillis,
        )

        val updatedLogs = sortLogsDesc((logsByHabitId[habitId] ?: emptyList()) + newLog)
        activeHabitsById = activeHabitsById + (updatedHabit.id to updatedHabit)
        logsByHabitId = logsByHabitId + (habitId to updatedLogs)
        syncUiStateFromHabits(activeHabitsById.values.toList(), nowMillis, timeZone)
        syncReminderForHabit(updatedHabit)

        viewModelScope.launch {
            persistMutex.withLock {
                // Persist parent habit first so the HabitCompletionLog foreign key is guaranteed valid.
                repository.upsertHabit(updatedHabit)
                repository.insertCompletionLog(newLog)
            }
        }
    }

    /**
     * Undoes the most recent completion log for [habitId], deleting that log entry and restoring
     * the habit's prior `completedCount`, `lastCompletedTimestamp`, and `nextDueTimestamp`.
     */
    fun undoLatestCompletion(habitId: String) {
        reverseLatestCompletion(habitId = habitId, requireExistingLog = true)
    }

    /**
     * Records a historical [HabitCompletionLog] at [actionTimestampMillis] (must not be in the future).
     *
     * Increments [Habit.completedCount] for completion statuses. If [actionTimestampMillis] is older
     * than the habit's latest completion, current scheduling fields (`lastCompletedTimestamp`,
     * `nextDueTimestamp`) are preserved untouched so past entries never regress the active cycle.
     */
    fun logRetroactiveCompletion(
        habitId: String,
        actionTimestampMillis: Long,
        status: CompletionStatus = CompletionStatus.COMPLETED_LATE,
    ) {
        val existing = activeHabitsById[habitId] ?: return
        val nowMillis = currentTimeMillisProvider()
        val timeZone = timeZoneProvider()
        if (actionTimestampMillis > nowMillis) return

        val isCompletion = status != CompletionStatus.MISSED
        val existingLast = existing.lastCompletedTimestamp
        val isNewerThanLatest = existingLast == null || actionTimestampMillis >= existingLast

        val scheduledDueForLog = if (isNewerThanLatest) {
            HabitScheduler.resolveEffectiveNextDueTimestamp(existing, timeZone)
        } else {
            null
        }
        val newLog = HabitCompletionLog(
            id = idGenerator(),
            habitId = existing.id,
            scheduledDueTimestamp = scheduledDueForLog,
            actualActionTimestamp = actionTimestampMillis,
            status = status,
        )

        val updatedHabit = if (isCompletion) {
            val nextCount = existing.completedCount + 1
            if (isNewerThanLatest) {
                existing.copy(
                    lastCompletedEpochDay = HabitScheduler.epochDayFor(actionTimestampMillis, timeZone),
                    lastCompletedTimestamp = actionTimestampMillis,
                    nextDueTimestamp = HabitScheduler.calculateNextDueAfterCompletion(
                        completedAtMillis = actionTimestampMillis,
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
                    completedCount = nextCount,
                    updatedAt = nowMillis,
                )
            }
        } else {
            existing.copy(updatedAt = nowMillis)
        }

        val updatedLogs = sortLogsDesc((logsByHabitId[habitId] ?: emptyList()) + newLog)
        activeHabitsById = activeHabitsById + (updatedHabit.id to updatedHabit)
        logsByHabitId = logsByHabitId + (habitId to updatedLogs)
        syncUiStateFromHabits(activeHabitsById.values.toList(), nowMillis, timeZone)
        syncReminderForHabit(updatedHabit)

        viewModelScope.launch {
            persistMutex.withLock {
                repository.upsertHabit(updatedHabit)
                repository.insertCompletionLog(newLog)
            }
        }
    }

    /** Navigates into the Habit Detail screen for [habitId] and starts observing its completion logs. */
    fun openHabitDetail(habitId: String) {
        if (habitId !in activeHabitsById) return
        retroactiveDialogState = null
        selectedHabitIdFlow.value = habitId
        syncUiStateFromHabits(activeHabitsById.values.toList())
    }

    /** Leaves the Habit Detail screen and returns to the main habit list. */
    fun closeHabitDetail() {
        retroactiveDialogState = null
        selectedHabitIdFlow.value = null
        syncUiStateFromHabits(activeHabitsById.values.toList())
    }

    /** Opens the retroactive completion dialog on the active Habit Detail screen, defaulting to yesterday at noon or current time. */
    fun openRetroactiveLogDialog() {
        if (selectedHabitIdFlow.value == null) return
        val nowMillis = currentTimeMillisProvider()
        val timeZone = timeZoneProvider()
        val nowDateTime = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(timeZone)
        retroactiveDialogState = RetroactiveLogDialogState(
            selectedDate = nowDateTime.date,
            selectedTime = LocalTime(nowDateTime.hour, nowDateTime.minute),
            selectedStatus = CompletionStatus.COMPLETED_LATE,
            showFutureError = false,
        )
        syncUiStateFromHabits(activeHabitsById.values.toList(), nowMillis, timeZone)
    }

    /** Updates the selected local date inside the retroactive log dialog. */
    fun onRetroactiveDateChange(date: LocalDate) {
        val current = retroactiveDialogState ?: return
        retroactiveDialogState = current.copy(selectedDate = date, showFutureError = false)
        syncUiStateFromHabits(activeHabitsById.values.toList())
    }

    /** Updates the selected local time inside the retroactive log dialog. */
    fun onRetroactiveTimeChange(time: LocalTime) {
        val current = retroactiveDialogState ?: return
        retroactiveDialogState = current.copy(selectedTime = time, showFutureError = false)
        syncUiStateFromHabits(activeHabitsById.values.toList())
    }

    /** Updates whether the retroactive completion should be tagged as on-time or late. */
    fun onRetroactiveStatusChange(status: CompletionStatus) {
        val current = retroactiveDialogState ?: return
        retroactiveDialogState = current.copy(selectedStatus = status)
        syncUiStateFromHabits(activeHabitsById.values.toList())
    }

    /** Closes the retroactive completion dialog without recording a log. */
    fun dismissRetroactiveLogDialog() {
        retroactiveDialogState = null
        syncUiStateFromHabits(activeHabitsById.values.toList())
    }

    /**
     * Validates that the chosen retroactive date/time is not in the future, then records the
     * historical [HabitCompletionLog] and dismisses the dialog.
     */
    fun saveRetroactiveLogFromDialog() {
        val habitId = selectedHabitIdFlow.value ?: return
        val dialog = retroactiveDialogState ?: return
        val nowMillis = currentTimeMillisProvider()
        val timeZone = timeZoneProvider()
        val selectedMillis = LocalDateTime(dialog.selectedDate, dialog.selectedTime)
            .toInstant(timeZone)
            .toEpochMilliseconds()

        if (selectedMillis > nowMillis) {
            retroactiveDialogState = dialog.copy(showFutureError = true)
            syncUiStateFromHabits(activeHabitsById.values.toList(), nowMillis, timeZone)
            return
        }

        retroactiveDialogState = null
        logRetroactiveCompletion(
            habitId = habitId,
            actionTimestampMillis = selectedMillis,
            status = dialog.selectedStatus,
        )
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
        if (selectedHabitIdFlow.value == habitId) {
            retroactiveDialogState = null
            selectedHabitIdFlow.value = null
        }
        syncUiStateFromHabits(
            habits = activeHabitsById.values.toList(),
            nowMillis = nowMillis,
            pendingUndoOverride = DeletedHabitNotice(
                habitId = deletedHabit.id,
                title = deletedHabit.title,
            ),
        )
        reminderScheduler.cancelReminder(deletedHabit.id)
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
        syncReminderForHabit(restoredHabit)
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
     * Opens the supportive "Get Back on Track" dialog for an overdue habit so the user can
     * either complete it right now or reset cleanly forward guilt-free.
     */
    fun openBounceBackDialog(habitId: String) {
        val habit = activeHabitsById[habitId] ?: return
        val nowMillis = currentTimeMillisProvider()
        val timeZone = timeZoneProvider()
        val assessment = HabitRecoveryEngine.assessOverdue(habit, nowMillis, timeZone)
        val encouragement = assessment.encouragementMessage.ifBlank {
            HabitRecoveryEngine.resolveEncouragementMessage(habit)
        }
        _uiState.update { current ->
            current.copy(
                bounceBackDialog = BounceBackDialogState(
                    habitId = habit.id,
                    habitTitle = habit.title,
                    completedCount = habit.completedCount,
                    overdueSummary = assessment.overdueSummary.ifBlank { "Past due" },
                    encouragementMessage = encouragement,
                ),
            )
        }
    }

    /** Closes the "Get Back on Track" recovery dialog without modifying the habit. */
    fun dismissBounceBackDialog() {
        _uiState.update { current ->
            current.copy(bounceBackDialog = null)
        }
    }

    /** Clears the transient bounce-back confirmation message after the snackbar finishes. */
    fun dismissRecoveryNotice() {
        _uiState.update { current ->
            current.copy(pendingRecoveryMessage = null)
        }
    }

    /**
     * Executes a bounce-back recovery action for [habitId] under [mode]:
     * - [BounceBackMode.RESET_FORWARD]: records at most one `MISSED` log for the overdue window,
     *   preserves `completedCount`, and advances `nextDueTimestamp` cleanly from `now`.
     * - [BounceBackMode.COMPLETE_NOW]: records `COMPLETED_LATE`, increments `completedCount`,
     *   and schedules the next future due window.
     */
    fun recoverHabit(
        habitId: String,
        mode: BounceBackMode,
    ) {
        val initialHabit = activeHabitsById[habitId] ?: return
        val nowMillis = currentTimeMillisProvider()
        val timeZone = timeZoneProvider()

        _uiState.update { current ->
            if (current.bounceBackDialog?.habitId == habitId) {
                current.copy(bounceBackDialog = null)
            } else {
                current
            }
        }

        viewModelScope.launch {
            persistMutex.withLock {
                val currentHabit = activeHabitsById[habitId] ?: initialHabit
                val persistedLogs = repository.getCompletionLogs(habitId)
                val result = HabitRecoveryEngine.performBounceBack(
                    habit = currentHabit,
                    mode = mode,
                    existingLogs = persistedLogs,
                    nowMillis = nowMillis,
                    timeZone = timeZone,
                    logId = idGenerator(),
                )

                // Persist parent habit first so the HabitCompletionLog foreign key is guaranteed valid.
                repository.upsertHabit(result.updatedHabit)
                result.newLog?.let { log ->
                    repository.insertCompletionLog(log)
                }

                val updatedLogs = result.newLog?.let { log ->
                    sortLogsDesc(persistedLogs + log)
                } ?: persistedLogs

                activeHabitsById = activeHabitsById + (result.updatedHabit.id to result.updatedHabit)
                logsByHabitId = logsByHabitId + (habitId to updatedLogs)
                syncUiStateFromHabits(
                    habits = activeHabitsById.values.toList(),
                    nowMillis = nowMillis,
                    timeZone = timeZone,
                    pendingRecoveryOverride = result.confirmationMessage,
                )
                syncReminderForHabit(result.updatedHabit)
            }
        }
    }

    /**
     * Reverses the latest completion log for [habitId] under [persistMutex] so the log table and
     * parent habit row stay consistent even across rapid taps or app restarts.
     */
    private fun reverseLatestCompletion(
        habitId: String,
        requireExistingLog: Boolean,
    ) {
        val initialHabit = activeHabitsById[habitId] ?: return
        val nowMillis = currentTimeMillisProvider()
        val timeZone = timeZoneProvider()

        viewModelScope.launch {
            persistMutex.withLock {
                val currentHabit = activeHabitsById[habitId] ?: initialHabit
                val persistedLogs = repository.getCompletionLogs(habitId)
                val latestCompletionLog = persistedLogs.firstOrNull { it.status != CompletionStatus.MISSED }
                if (requireExistingLog && latestCompletionLog == null) return@withLock

                val remainingLogs = if (latestCompletionLog != null) {
                    persistedLogs.filterNot { it.id == latestCompletionLog.id }
                } else {
                    persistedLogs
                }
                val previousCompletionLog = remainingLogs.firstOrNull { it.status != CompletionStatus.MISSED }

                // Defensive floor prevents negative counts if historical data was ever zeroed out.
                val nextCount = (currentHabit.completedCount - 1).coerceAtLeast(0)
                val restoredLastTimestamp = previousCompletionLog?.actualActionTimestamp
                val restoredLastEpochDay = restoredLastTimestamp?.let {
                    HabitScheduler.epochDayFor(it, timeZone)
                }
                // Prefer the exact scheduledDueTimestamp snapshotted on the undone log so nextDueTimestamp restores losslessly.
                val restoredNextDue = when {
                    currentHabit.intervalUnit == IntervalUnit.UNSCHEDULED -> null
                    latestCompletionLog?.scheduledDueTimestamp != null -> latestCompletionLog.scheduledDueTimestamp
                    previousCompletionLog != null -> HabitScheduler.calculateNextDueAfterCompletion(
                        completedAtMillis = previousCompletionLog.actualActionTimestamp,
                        intervalValue = currentHabit.intervalValue,
                        intervalUnit = currentHabit.intervalUnit,
                        timeZone = timeZone,
                        scheduledDays = currentHabit.scheduledDays,
                        scheduledTimes = currentHabit.scheduledTimes,
                    )

                    else -> nowMillis
                }

                val restoredHabit = currentHabit.copy(
                    lastCompletedEpochDay = restoredLastEpochDay,
                    lastCompletedTimestamp = restoredLastTimestamp,
                    nextDueTimestamp = restoredNextDue,
                    completedCount = nextCount,
                    updatedAt = nowMillis,
                )

                if (latestCompletionLog != null) {
                    repository.deleteCompletionLog(latestCompletionLog.id)
                }
                repository.upsertHabit(restoredHabit)

                activeHabitsById = activeHabitsById + (restoredHabit.id to restoredHabit)
                logsByHabitId = logsByHabitId + (habitId to remainingLogs)
                syncUiStateFromHabits(activeHabitsById.values.toList(), nowMillis, timeZone)
                syncReminderForHabit(restoredHabit)
            }
        }
    }

    /** Projects domain [habits] into a sorted, partitioned [HabitUiState] snapshot for the given clock/timezone. */
    private fun syncUiStateFromHabits(
        habits: List<Habit>,
        nowMillis: Long = currentTimeMillisProvider(),
        timeZone: TimeZone = timeZoneProvider(),
        pendingUndoOverride: DeletedHabitNotice? = null,
        clearPendingUndo: Boolean = false,
        pendingRecoveryOverride: String? = null,
    ) {
        val sortedItems = HabitScheduler.sortedForTime(habits, nowMillis, timeZone)
            .map { habit ->
                val latestLog = logsByHabitId[habit.id]?.firstOrNull()
                val lastCompletedAt = habit.lastCompletedTimestamp
                val wasResetWithoutCompletion = latestLog?.status == CompletionStatus.MISSED &&
                    (lastCompletedAt == null || latestLog.actualActionTimestamp >= lastCompletedAt)
                val completedForCycle = !wasResetWithoutCompletion &&
                    HabitScheduler.isCompletedForCurrentCycle(habit, nowMillis, timeZone)
                val overdue = if (completedForCycle) {
                    com.TeckFirst.TeckFirstHabitHelper.domain.OverdueAssessment(isOverdue = false)
                } else {
                    HabitRecoveryEngine.assessOverdue(habit, nowMillis, timeZone)
                }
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
                    isReminderEnabled = habit.isReminderEnabled,
                    customReminderMessage = habit.customReminderMessage,
                    isOverdue = overdue.isOverdue,
                    overdueSummary = overdue.overdueSummary,
                    recoveryMessage = overdue.encouragementMessage,
                )
            }
        val (completed, remaining) = sortedItems.partition { it.isCompletedToday }

        val selectedId = selectedHabitIdFlow.value
        val selectedItem = selectedId?.let { id -> sortedItems.firstOrNull { it.id == id } }
        val detailState = if (selectedItem != null) {
            val habitLogs = logsByHabitId[selectedItem.id].orEmpty()
            HabitDetailUiState(
                habit = selectedItem,
                weeklyDays = buildWeeklyCalendarDays(habitLogs, nowMillis, timeZone),
                recentLogs = habitLogs.map { log ->
                    HabitCompletionLogUiState(
                        id = log.id,
                        formattedTimestamp = HabitScheduler.formatLogTimestamp(log.actualActionTimestamp, timeZone),
                        status = log.status,
                        statusLabel = HabitScheduler.formatCompletionStatusLabel(log.status),
                        scheduledDueLabel = log.scheduledDueTimestamp?.let { due ->
                            "Due ${HabitScheduler.formatLogTimestamp(due, timeZone)}"
                        },
                    )
                },
                canUndoLatestCompletion = habitLogs.any { it.status != CompletionStatus.MISSED },
                retroactiveLogDialog = retroactiveDialogState,
            )
        } else {
            if (selectedId != null) {
                selectedHabitIdFlow.value = null
                retroactiveDialogState = null
            }
            null
        }

        val overdueBanner = if (sortedItems.any { it.isOverdue }) {
            HabitRecoveryEngine.OVERDUE_BANNER_MESSAGE
        } else {
            ""
        }

        _uiState.update { current ->
            val activeIds = sortedItems.mapTo(mutableSetOf()) { it.id }
            current.copy(
                habits = sortedItems,
                remainingToday = remaining,
                completedToday = completed,
                selectedHabitDetail = detailState,
                overdueBannerMessage = overdueBanner,
                bounceBackDialog = current.bounceBackDialog?.takeIf { it.habitId in activeIds },
                pendingUndoDelete = when {
                    clearPendingUndo -> null
                    pendingUndoOverride != null -> pendingUndoOverride
                    else -> current.pendingUndoDelete
                },
                pendingRecoveryMessage = pendingRecoveryOverride ?: current.pendingRecoveryMessage,
            )
        }
    }

    /** Builds a rolling 7-day calendar strip ending on the local date for [nowMillis]. */
    private fun buildWeeklyCalendarDays(
        logs: List<HabitCompletionLog>,
        nowMillis: Long,
        timeZone: TimeZone,
    ): List<WeeklyCalendarDayUiState> {
        val today = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(timeZone).date
        val logsByDate = logs.groupBy { log ->
            Instant.fromEpochMilliseconds(log.actualActionTimestamp).toLocalDateTime(timeZone).date
        }

        return (6 downTo 0).map { offset ->
            val date = today.minus(offset, DateTimeUnit.DAY)
            val dayLogs = logsByDate[date].orEmpty()
            val completions = dayLogs.count { it.status != CompletionStatus.MISSED }
            val dayStatus = when {
                dayLogs.any { it.status == CompletionStatus.COMPLETED_ON_TIME } -> CompletionStatus.COMPLETED_ON_TIME
                dayLogs.any { it.status == CompletionStatus.COMPLETED_LATE } -> CompletionStatus.COMPLETED_LATE
                dayLogs.any { it.status == CompletionStatus.MISSED } -> CompletionStatus.MISSED
                else -> null
            }
            WeeklyCalendarDayUiState(
                date = date,
                dayOfWeekShort = HabitScheduler.formatShortWeekday(date.dayOfWeek),
                dayOfMonth = date.day,
                isToday = date == today,
                status = dayStatus,
                completionsOnDay = completions,
            )
        }
    }

    private fun sortLogsDesc(logs: List<HabitCompletionLog>): List<HabitCompletionLog> =
        logs.sortedWith(
            compareByDescending<HabitCompletionLog> { it.actualActionTimestamp }
                .thenByDescending { it.id },
        )

    private fun syncReminderForHabit(habit: Habit) {
        if (habit.isReminderEnabled && !habit.isDeleted) {
            reminderScheduler.scheduleReminder(habit)
        } else {
            reminderScheduler.cancelReminder(habit.id)
        }
    }

    private fun persistHabit(habit: Habit) {
        viewModelScope.launch {
            persistMutex.withLock {
                repository.upsertHabit(habit)
            }
        }
    }

    /** Opens the Settings & local JSON backup screen. */
    fun openSettings() {
        selectedHabitIdFlow.value = null
        retroactiveDialogState = null
        _uiState.update { current ->
            current.copy(
                isSettingsOpen = true,
                selectedHabitDetail = null,
            )
        }
    }

    /** Closes the Settings screen and clears transient backup feedback notices. */
    fun closeSettings() {
        _uiState.update { current ->
            current.copy(
                isSettingsOpen = false,
                backupStatusNotice = null,
            )
        }
    }

    /** Clears the Settings backup status banner once acknowledged. */
    fun dismissBackupNotice() {
        _uiState.update { it.copy(backupStatusNotice = null) }
    }

    /** Updates whether a SAF backup export/import is currently running. */
    fun setBackupInProgress(inProgress: Boolean) {
        _uiState.update { it.copy(isBackupInProgress = inProgress) }
    }

    /**
     * Produces a deterministic, human-friendly default file name for SAF `CreateDocument`,
     * e.g. `"teckfirst-habits-backup-2026-06-15.json"`.
     */
    fun suggestedBackupFileName(): String {
        val localDate = Instant.fromEpochMilliseconds(currentTimeMillisProvider())
            .toLocalDateTime(timeZoneProvider())
            .date
        return "teckfirst-habits-backup-$localDate.json"
    }

    /**
     * Generates a serialized local JSON backup snapshot of all persisted habits (including
     * soft-deleted tombstones) and completion logs while holding [persistMutex].
     */
    suspend fun createBackupJson(): String = persistMutex.withLock {
        backupService.exportBackupJson()
    }

    /** Records the outcome of a SAF JSON backup export write in [uiState]. */
    fun onBackupExportCompleted(success: Boolean, errorMessage: String? = null) {
        _uiState.update { current ->
            current.copy(
                isBackupInProgress = false,
                backupStatusNotice = if (success) {
                    BackupStatusNotice(
                        message = "Backup exported successfully. Keep this JSON file anywhere safe.",
                        isError = false,
                    )
                } else {
                    BackupStatusNotice(
                        message = errorMessage ?: "Could not export backup file.",
                        isError = true,
                    )
                },
            )
        }
    }

    /**
     * Validates and atomically restores [rawJson] into [repository], refreshes UI caches,
     * and reschedules local reminders for all restored active habits.
     */
    fun importBackupJson(rawJson: String) {
        _uiState.update { it.copy(isBackupInProgress = true, backupStatusNotice = null) }
        viewModelScope.launch {
            val previousActiveIds = activeHabitsById.keys.toSet()
            val result = persistMutex.withLock {
                backupService.importBackupJson(rawJson)
            }

            when (result) {
                is BackupImportResult.Success -> {
                    val restoredActive = persistMutex.withLock {
                        repository.getActiveHabits()
                    }
                    val restoredActiveIds = restoredActive.mapTo(mutableSetOf()) { it.id }
                    // Cancel reminders for habits that no longer exist or are soft-deleted after restore.
                    previousActiveIds
                        .filterNot { it in restoredActiveIds }
                        .forEach { removedId -> reminderScheduler.cancelReminder(removedId) }
                    reminderScheduler.rescheduleAllReminders(restoredActive)

                    lastDeletedHabit = null
                    selectedHabitIdFlow.value = null
                    retroactiveDialogState = null
                    logsByHabitId = emptyMap()
                    activeHabitsById = restoredActive.associateBy { it.id }
                    syncUiStateFromHabits(restoredActive, clearPendingUndo = true)

                    val habitWord = if (result.activeHabitCount == 1) "habit" else "habits"
                    val logWord = if (result.importedLogCount == 1) "log" else "logs"
                    _uiState.update { current ->
                        current.copy(
                            isBackupInProgress = false,
                            backupStatusNotice = BackupStatusNotice(
                                message = "Restored ${result.activeHabitCount} active $habitWord and ${result.importedLogCount} history $logWord.",
                                isError = false,
                            ),
                        )
                    }
                }

                is BackupImportResult.Failure -> {
                    _uiState.update { current ->
                        current.copy(
                            isBackupInProgress = false,
                            backupStatusNotice = BackupStatusNotice(
                                message = result.reason,
                                isError = true,
                            ),
                        )
                    }
                }
            }
        }
    }

    /** Persists the user's selected appearance [mode] and immediately updates [uiState]. */
    fun setThemeMode(mode: ThemeMode) {
        themePreferenceRepository.setThemeMode(mode)
        _uiState.update { current -> current.copy(themeMode = mode) }
    }

    companion object {
        /** Supportive feedback shown beneath any habit currently marked complete for its active cycle. */
        const val COMPLETION_MESSAGE = "Great job showing up today!"
        private const val MAX_REMINDER_MESSAGE_LENGTH = 140

        /** Manual [ViewModelProvider.Factory] wiring [HabitViewModel] dependencies without a DI framework. */
        fun factory(
            repository: HabitRepository,
            currentTimeMillisProvider: () -> Long = { System.currentTimeMillis() },
            timeZoneProvider: () -> TimeZone = { TimeZone.currentSystemDefault() },
            idGenerator: () -> String = { Uuid.random().toString() },
            reminderScheduler: HabitReminderScheduler = NoOpHabitReminderScheduler,
            themePreferenceRepository: ThemePreferenceRepository = InMemoryThemePreferenceRepository(),
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(HabitViewModel::class.java)) {
                    return HabitViewModel(
                        repository = repository,
                        currentTimeMillisProvider = currentTimeMillisProvider,
                        timeZoneProvider = timeZoneProvider,
                        idGenerator = idGenerator,
                        reminderScheduler = reminderScheduler,
                        themePreferenceRepository = themePreferenceRepository,
                    ) as T
                }
                throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
            }
        }
    }
}
