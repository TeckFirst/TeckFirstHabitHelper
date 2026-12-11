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
            current.copy(isCompletedToday = !current.isCompletedToday)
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
}