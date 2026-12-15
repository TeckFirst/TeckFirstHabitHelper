package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.domain.Habit

data class HabitUiState(
    val habitTitle: String = Habit.DEFAULT_TITLE,
    val isCompletedToday: Boolean = false,
    val completedCount: Int = 0,
    val isEditingTitle: Boolean = false,
    val draftTitle: String = Habit.DEFAULT_TITLE,
    val completionMessage: String = "",
)
