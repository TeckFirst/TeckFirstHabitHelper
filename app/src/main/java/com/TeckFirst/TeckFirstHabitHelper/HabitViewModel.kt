package com.TeckFirst.TeckFirstHabitHelper

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class HabitViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(HabitUiState())
    val uiState: StateFlow<HabitUiState> = _uiState.asStateFlow()

    fun toggleCompletedToday() {
        _uiState.update { current ->
            val nextCompleted = !current.isCompletedToday
            current.copy(
                isCompletedToday = nextCompleted,
                completionMessage = if (nextCompleted) COMPLETION_MESSAGE else ""
            )
        }
    }

    fun startEditingTitle() {
        _uiState.update { current ->
            current.copy(
                isEditingTitle = true,
                draftTitle = current.habitTitle
            )
        }
    }

    fun onDraftTitleChange(newDraft: String) {
        _uiState.update { current ->
            current.copy(draftTitle = newDraft)
        }
    }

    fun saveHabitTitle() {
        _uiState.update { current ->
            val trimmed = current.draftTitle.trim()
            val finalTitle = trimmed.ifEmpty { current.habitTitle }
            current.copy(
                habitTitle = finalTitle,
                draftTitle = finalTitle,
                isEditingTitle = false
            )
        }
    }

    fun cancelEditingTitle() {
        _uiState.update { current ->
            current.copy(
                draftTitle = current.habitTitle,
                isEditingTitle = false
            )
        }
    }

    companion object {
        const val COMPLETION_MESSAGE = "Great job showing up today!"
    }
}