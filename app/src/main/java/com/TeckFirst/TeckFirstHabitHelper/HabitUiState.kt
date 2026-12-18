package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.domain.CompletionStatus
import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import com.TeckFirst.TeckFirstHabitHelper.domain.ThemeMode
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

/**
 * Immutable UI snapshot of a single habit row rendered in the tracker list.
 *
 * Precomputes display strings ([intervalLabel], [dueStatusBadge], [completionMessage]) inside
 * [HabitViewModel] so Composables stay stateless and avoid performing time calculations during composition.
 */
data class HabitItemUiState(
    val id: String,
    val title: String,
    val isCompletedToday: Boolean,
    val completedCount: Int,
    val intervalValue: Int = Habit.DEFAULT_INTERVAL_VALUE,
    val intervalUnit: IntervalUnit = Habit.DEFAULT_INTERVAL_UNIT,
    val scheduledDays: Set<DayOfWeek> = emptySet(),
    val scheduledTimes: List<LocalTime> = emptyList(),
    val intervalLabel: String = "Daily",
    val dueStatusBadge: String = "Due now",
    val nextDueTimestamp: Long? = null,
    val completionMessage: String = "",
    val isReminderEnabled: Boolean = false,
    val customReminderMessage: String? = null,
    val isOverdue: Boolean = false,
    val overdueSummary: String = "",
    val recoveryMessage: String = "",
)

/**
 * Immutable UI representation of a single historical completion event displayed on the Habit Detail screen.
 */
data class HabitCompletionLogUiState(
    val id: String,
    val formattedTimestamp: String,
    val status: CompletionStatus,
    val statusLabel: String,
    val scheduledDueLabel: String? = null,
)

/**
 * Immutable UI state for one day cell in the 7-day weekly completion calendar on the Habit Detail screen.
 */
data class WeeklyCalendarDayUiState(
    val date: LocalDate,
    val dayOfWeekShort: String,
    val dayOfMonth: Int,
    val isToday: Boolean,
    val status: CompletionStatus? = null,
    val completionsOnDay: Int = 0,
)

/**
 * Immutable form state for logging a missed or past completion retroactively.
 */
data class RetroactiveLogDialogState(
    val selectedDate: LocalDate,
    val selectedTime: LocalTime,
    val selectedStatus: CompletionStatus = CompletionStatus.COMPLETED_LATE,
    val showFutureError: Boolean = false,
)

/**
 * Immutable UI state for the Habit Detail screen displaying lifetime stats, weekly completion view,
 * recent history logs, undo-last-check-off control, and retroactive log dialog.
 */
data class HabitDetailUiState(
    val habit: HabitItemUiState,
    val weeklyDays: List<WeeklyCalendarDayUiState> = emptyList(),
    val recentLogs: List<HabitCompletionLogUiState> = emptyList(),
    val canUndoLatestCompletion: Boolean = false,
    val retroactiveLogDialog: RetroactiveLogDialogState? = null,
)

/**
 * Immutable form state for the Create/Edit habit dialog.
 *
 * When [habitId] is `null`, the dialog operates in Create mode; otherwise it edits the matching habit.
 * [intervalValueInput] is kept as a raw string so partial/empty edits don't force premature numeric coercion,
 * while [scheduledDays] and [scheduledTimes] back the V0.5 [IntervalUnit.PRESCHEDULED] mode.
 */
data class HabitEditorDialogState(
    val habitId: String? = null,
    val draftTitle: String = "",
    val intervalValueInput: String = Habit.DEFAULT_INTERVAL_VALUE.toString(),
    val intervalUnit: IntervalUnit = Habit.DEFAULT_INTERVAL_UNIT,
    val scheduledDays: Set<DayOfWeek> = Habit.DEFAULT_SCHEDULED_DAYS,
    val scheduledTimes: List<LocalTime> = Habit.DEFAULT_SCHEDULED_TIMES,
    val isReminderEnabled: Boolean = false,
    val draftReminderMessage: String = "",
    val showTitleError: Boolean = false,
    val showIntervalError: Boolean = false,
    val showScheduleError: Boolean = false,
) {
    /** `true` when editing an existing habit; `false` when creating a new one. */
    val isEditing: Boolean get() = habitId != null
}

/**
 * Transient metadata describing the most recently soft-deleted habit for the Undo snackbar.
 */
data class DeletedHabitNotice(
    val habitId: String,
    val title: String,
)

/**
 * Immutable modal state for the "Get Back on Track" bounce-back recovery dialog on an overdue habit.
 */
data class BounceBackDialogState(
    val habitId: String,
    val habitTitle: String,
    val completedCount: Int,
    val overdueSummary: String,
    val encouragementMessage: String,
)

/**
 * Immutable status feedback shown on the Settings screen after exporting or importing a JSON backup.
 */
data class BackupStatusNotice(
    val message: String,
    val isError: Boolean = false,
)

/**
 * Single source of truth for the Habit Tracker, Habit Detail, and Settings screens under UDF.
 *
 * @property habits All active habits sorted with due/upcoming items first, then completed items.
 * @property remainingToday Subset of [habits] not yet completed for the active cycle.
 * @property completedToday Subset of [habits] already completed for the active cycle.
 * @property editorDialog Non-null while the Create/Edit dialog is open.
 * @property bounceBackDialog Non-null while the "Get Back on Track" recovery dialog is open.
 * @property pendingUndoDelete Non-null while an Undo snackbar should be displayed after soft-deletion.
 * @property pendingRecoveryMessage Non-null while a supportive bounce-back confirmation snackbar should be shown.
 * @property overdueBannerMessage Non-blank encouragement banner copy when one or more habits are overdue.
 * @property selectedHabitDetail Non-null when the user has navigated into a habit's detail & history view.
 * @property isSettingsOpen `true` when the user has navigated to the Settings & local backup screen.
 * @property isBackupInProgress `true` while a JSON backup export or import operation is running.
 * @property backupStatusNotice Non-null feedback banner displayed after a backup export or import finishes.
 * @property themeMode User-selected appearance mode (`SYSTEM`, `LIGHT`, or `DARK`), defaulting to [ThemeMode.SYSTEM].
 */
data class HabitUiState(
    val habits: List<HabitItemUiState> = emptyList(),
    val remainingToday: List<HabitItemUiState> = emptyList(),
    val completedToday: List<HabitItemUiState> = emptyList(),
    val editorDialog: HabitEditorDialogState? = null,
    val bounceBackDialog: BounceBackDialogState? = null,
    val pendingUndoDelete: DeletedHabitNotice? = null,
    val pendingRecoveryMessage: String? = null,
    val overdueBannerMessage: String = "",
    val selectedHabitDetail: HabitDetailUiState? = null,
    val isSettingsOpen: Boolean = false,
    val isBackupInProgress: Boolean = false,
    val backupStatusNotice: BackupStatusNotice? = null,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
) {
    /** `true` when there are no active habits to display, triggering the empty onboarding state. */
    val isEmpty: Boolean get() = habits.isEmpty()

    /** Aggregate lifetime completions across all currently active habits. */
    val totalCompletions: Int get() = habits.sumOf { it.completedCount }

    /** `true` when at least one active habit is currently overdue and eligible for bounce-back recovery. */
    val hasOverdueHabits: Boolean get() = habits.any { it.isOverdue }

    /** Number of active habits currently overdue. */
    val overdueCount: Int get() = habits.count { it.isOverdue }
}
