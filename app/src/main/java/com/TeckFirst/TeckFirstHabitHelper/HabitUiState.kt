package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit

data class HabitItemUiState(
    val id: String,
    val title: String,
    val isCompletedToday: Boolean,
    val completedCount: Int,
    val intervalValue: Int = Habit.DEFAULT_INTERVAL_VALUE,
    val intervalUnit: IntervalUnit = Habit.DEFAULT_INTERVAL_UNIT,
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
    val showTitleError: Boolean = false,
    val showIntervalError: Boolean = false,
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
