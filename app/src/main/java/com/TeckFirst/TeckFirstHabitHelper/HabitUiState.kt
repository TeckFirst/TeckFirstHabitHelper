package com.TeckFirst.TeckFirstHabitHelper

data class HabitUiState(
    val habitTitle: String = "Daily Walk",
    val isCompletedToday: Boolean = false,
    val isEditingTitle: Boolean = false,
    val draftTitle: String = "Daily Walk",
    val completionMessage: String = "Great job showing up today!"
)
