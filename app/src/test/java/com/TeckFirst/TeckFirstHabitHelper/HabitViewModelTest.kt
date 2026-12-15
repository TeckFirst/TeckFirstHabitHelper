package com.TeckFirst.TeckFirstHabitHelper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HabitViewModelTest {

    private lateinit var viewModel: HabitViewModel

    @Before
    fun setUp() {
        viewModel = HabitViewModel()
    }

    @Test
    fun initialState_hasDefaultHabitTitleUncompletedAndEmptyStatusMessage() {
        val state = viewModel.uiState.value

        assertEquals("Daily Walk", state.habitTitle)
        assertFalse(state.isCompletedToday)
        assertEquals("", state.completionMessage)
        assertFalse(state.isEditingTitle)
        assertEquals("Daily Walk", state.draftTitle)
    }

    @Test
    fun toggleCompletedToday_whenUncompleted_marksCompletedAndPopulatesMessage() {
        viewModel.toggleCompletedToday()

        val state = viewModel.uiState.value
        assertTrue(state.isCompletedToday)
        assertTrue(state.completionMessage.isNotBlank())
        assertEquals("Great job showing up today!", state.completionMessage)
    }

    @Test
    fun toggleCompletedToday_whenAlreadyCompleted_resetsToUncompletedAndClearsMessage() {
        viewModel.toggleCompletedToday()
        viewModel.toggleCompletedToday()

        val state = viewModel.uiState.value
        assertFalse(state.isCompletedToday)
        assertEquals("", state.completionMessage)
    }

    @Test
    fun saveHabitTitle_updatesTitleAndTrimsSurroundingWhitespace() {
        viewModel.startEditingTitle()
        assertTrue(viewModel.uiState.value.isEditingTitle)

        viewModel.onDraftTitleChange("  Read 20 Minutes  ")
        viewModel.saveHabitTitle()

        val state = viewModel.uiState.value
        assertEquals("Read 20 Minutes", state.habitTitle)
        assertEquals("Read 20 Minutes", state.draftTitle)
        assertFalse(state.isEditingTitle)
    }

    @Test
    fun saveHabitTitle_whenBlankInput_preservesCurrentTitleSafely() {
        viewModel.startEditingTitle()
        viewModel.onDraftTitleChange("   ")
        viewModel.saveHabitTitle()

        val state = viewModel.uiState.value
        assertEquals("Daily Walk", state.habitTitle)
        assertEquals("Daily Walk", state.draftTitle)
        assertFalse(state.isEditingTitle)
    }

    @Test
    fun saveHabitTitle_whenEmptyInput_preservesCurrentTitleSafely() {
        viewModel.startEditingTitle()
        viewModel.onDraftTitleChange("")
        viewModel.saveHabitTitle()

        val state = viewModel.uiState.value
        assertEquals("Daily Walk", state.habitTitle)
        assertEquals("Daily Walk", state.draftTitle)
        assertFalse(state.isEditingTitle)
    }

    @Test
    fun cancelEditingTitle_discardsDraftAndRestoresCurrentTitle() {
        viewModel.startEditingTitle()
        viewModel.onDraftTitleChange("Temporary Title")
        viewModel.cancelEditingTitle()

        val state = viewModel.uiState.value
        assertEquals("Daily Walk", state.habitTitle)
        assertEquals("Daily Walk", state.draftTitle)
        assertFalse(state.isEditingTitle)
    }

    @Test
    fun editingAndSavingTitle_preservesCompletedStateAndSupportiveMessage() {
        viewModel.toggleCompletedToday()
        val messageBeforeEdit = viewModel.uiState.value.completionMessage

        viewModel.startEditingTitle()
        viewModel.onDraftTitleChange("Evening Stretch")
        viewModel.saveHabitTitle()

        val state = viewModel.uiState.value
        assertEquals("Evening Stretch", state.habitTitle)
        assertTrue(state.isCompletedToday)
        assertEquals(messageBeforeEdit, state.completionMessage)
    }

    @Test
    fun cancelingTitleEdit_preservesCompletedStateAndSupportiveMessage() {
        viewModel.toggleCompletedToday()
        val messageBeforeEdit = viewModel.uiState.value.completionMessage

        viewModel.startEditingTitle()
        viewModel.onDraftTitleChange("Unsaved Habit")
        viewModel.cancelEditingTitle()

        val state = viewModel.uiState.value
        assertEquals("Daily Walk", state.habitTitle)
        assertTrue(state.isCompletedToday)
        assertEquals(messageBeforeEdit, state.completionMessage)
    }
}
