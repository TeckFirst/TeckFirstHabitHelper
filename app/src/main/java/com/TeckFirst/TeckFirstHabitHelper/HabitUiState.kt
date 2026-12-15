package com.TeckFirst.TeckFirstHabitHelper

data class HabitItemUiState(
    val id: String,
    val title: String,
    val isCompletedToday: Boolean,
    val completedCount: Int,
    val completionMessage: String = "",
)

data class HabitEditorDialogState(
    val habitId: String? = null,
    val draftTitle: String = "",
    val showValidationError: Boolean = false,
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
