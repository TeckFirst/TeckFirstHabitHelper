package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime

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
)

data class HabitEditorDialogState(
    val habitId: String? = null,
    val draftTitle: String = "",
    val intervalValueInput: String = Habit.DEFAULT_INTERVAL_VALUE.toString(),
    val intervalUnit: IntervalUnit = Habit.DEFAULT_INTERVAL_UNIT,
    val scheduledDays: Set<DayOfWeek> = Habit.DEFAULT_SCHEDULED_DAYS,
    val scheduledTimes: List<LocalTime> = Habit.DEFAULT_SCHEDULED_TIMES,
    val showTitleError: Boolean = false,
    val showIntervalError: Boolean = false,
    val showScheduleError: Boolean = false,
) {
    val isEditing: Boolean get() = habitId != null
}

data class DeletedHabitNotice(
    val habitId: String,
    val title: String,
)

data class HabitUiState(
    val habits: List<HabitItemUiState> = emptyList(),
    val remainingToday: List<HabitItemUiState> = emptyList(),
    val completedToday: List<HabitItemUiState> = emptyList(),
    val editorDialog: HabitEditorDialogState? = null,
    val pendingUndoDelete: DeletedHabitNotice? = null,
) {
    val isEmpty: Boolean get() = habits.isEmpty()
    val totalCompletions: Int get() = habits.sumOf { it.completedCount }
}
