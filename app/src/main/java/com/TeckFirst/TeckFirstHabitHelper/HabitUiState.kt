package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit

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
    val intervalLabel: String = "Daily",
    val dueStatusBadge: String = "Due now",
    val nextDueTimestamp: Long? = null,
    val completionMessage: String = "",
)

/**
 * Immutable form state for the Create/Edit habit dialog.
 *
 * When [habitId] is `null`, the dialog operates in Create mode; otherwise it edits the matching habit.
 * [intervalValueInput] is stored as a raw string so partial/empty edits don't force premature numeric coercion.
 */
data class HabitEditorDialogState(
    val habitId: String? = null,
    val draftTitle: String = "",
    val intervalValueInput: String = Habit.DEFAULT_INTERVAL_VALUE.toString(),
    val intervalUnit: IntervalUnit = Habit.DEFAULT_INTERVAL_UNIT,
    val showTitleError: Boolean = false,
    val showIntervalError: Boolean = false,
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
 * Single source of truth for the Habit Tracker screen under Unidirectional Data Flow (UDF).
 *
 * @property habits All active habits sorted with due items first, then completed items.
 * @property remainingToday Subset of [habits] currently due in the active cycle.
 * @property completedToday Subset of [habits] already completed for the active cycle.
 * @property editorDialog Non-null while the Create/Edit dialog is open.
 * @property pendingUndoDelete Non-null while an Undo snackbar should be displayed after soft-deletion.
 */
data class HabitUiState(
    val habits: List<HabitItemUiState> = emptyList(),
    val remainingToday: List<HabitItemUiState> = emptyList(),
    val completedToday: List<HabitItemUiState> = emptyList(),
    val editorDialog: HabitEditorDialogState? = null,
    val pendingUndoDelete: DeletedHabitNotice? = null,
) {
    /** `true` when there are no active habits to display, triggering the empty onboarding state. */
    val isEmpty: Boolean get() = habits.isEmpty()

    /** Aggregate lifetime completions across all currently active habits. */
    val totalCompletions: Int get() = habits.sumOf { it.completedCount }
}
