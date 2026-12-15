package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.InMemoryHabitRepository
import com.TeckFirst.TeckFirstHabitHelper.domain.sortedForDay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.util.UUID

class HabitViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun initialState_whenNoHabitsExist_isEmpty() {
        val viewModel = HabitViewModel(
            repository = InMemoryHabitRepository(),
            currentDateProvider = { LocalDate.of(2026, 6, 15) },
            currentTimeMillisProvider = { 1_000L },
        )

        val state = viewModel.uiState.value
        assertTrue(state.isEmpty)
        assertTrue(state.habits.isEmpty())
        assertTrue(state.remainingToday.isEmpty())
        assertTrue(state.completedToday.isEmpty())
        assertEquals(0, state.totalCompletions)
        assertNull(state.editorDialog)
        assertNull(state.pendingUndoDelete)
    }

    @Test
    fun creatingMultipleHabits_assignsUniqueUuidsAndExcludesDeletedRecords() = runTest {
        val deletedHabit = Habit(
            id = UUID.randomUUID().toString(),
            title = "Archived Habit",
            completedCount = 4,
            updatedAt = 500L,
            isDeleted = true,
        )
        val repository = InMemoryHabitRepository(initialHabits = listOf(deletedHabit))
        var nowMillis = 1_000L

        val viewModel = HabitViewModel(
            repository = repository,
            currentDateProvider = { LocalDate.of(2026, 6, 15) },
            currentTimeMillisProvider = { nowMillis },
        )

        nowMillis = 2_000L
        viewModel.createHabit("  Daily Walk  ")
        nowMillis = 3_000L
        viewModel.createHabit("Read 20 Minutes")
        nowMillis = 4_000L
        viewModel.createHabit("   ") // blank input safely ignored

        val activeHabits = repository.getActiveHabits()
        assertEquals(2, activeHabits.size)
        assertTrue(activeHabits.none { it.isDeleted })
        assertTrue(activeHabits.none { it.id == deletedHabit.id })

        val ids = activeHabits.map { it.id }
        assertNotEquals(ids[0], ids[1])
        ids.forEach { id ->
            assertEquals(id, UUID.fromString(id).toString())
        }

        val uiTitles = viewModel.uiState.value.habits.map { it.title }
        assertEquals(listOf("Daily Walk", "Read 20 Minutes"), uiTitles)
        assertFalse(viewModel.uiState.value.isEmpty)
    }

    @Test
    fun editingHabitTitle_updatesTitleAndAdvancesUpdatedAtWithoutResettingCompletedCount() = runTest {
        val today = LocalDate.of(2026, 6, 15)
        var nowMillis = 1_000L
        val repository = InMemoryHabitRepository()

        val viewModel = HabitViewModel(
            repository = repository,
            currentDateProvider = { today },
            currentTimeMillisProvider = { nowMillis },
        )

        viewModel.createHabit("Daily Walk")
        val habitId = viewModel.uiState.value.habits.single().id

        nowMillis = 2_000L
        viewModel.toggleHabitCompleted(habitId)
        val beforeEdit = repository.getHabitById(habitId)!!
        assertEquals(1, beforeEdit.completedCount)
        assertEquals(today.toEpochDay(), beforeEdit.lastCompletedEpochDay)
        assertEquals(2_000L, beforeEdit.updatedAt)

        // Edit via dialog workflow
        nowMillis = 5_000L
        viewModel.openEditHabitDialog(habitId)
        assertTrue(viewModel.uiState.value.editorDialog?.isEditing == true)
        assertEquals("Daily Walk", viewModel.uiState.value.editorDialog?.draftTitle)

        viewModel.onDialogTitleChange("  Evening Run  ")
        viewModel.saveHabitFromDialog()

        assertNull(viewModel.uiState.value.editorDialog)

        val afterEdit = repository.getHabitById(habitId)!!
        assertEquals("Evening Run", afterEdit.title)
        assertEquals(1, afterEdit.completedCount)
        assertEquals(today.toEpochDay(), afterEdit.lastCompletedEpochDay)
        assertTrue(afterEdit.updatedAt > beforeEdit.updatedAt)
        assertEquals(5_000L, afterEdit.updatedAt)

        val uiItem = viewModel.uiState.value.habits.single()
        assertEquals("Evening Run", uiItem.title)
        assertTrue(uiItem.isCompletedToday)
        assertEquals(1, uiItem.completedCount)
    }

    @Test
    fun savingBlankTitleInDialog_showsValidationErrorAndPreservesHabit() {
        val repository = InMemoryHabitRepository()
        val viewModel = HabitViewModel(
            repository = repository,
            currentDateProvider = { LocalDate.of(2026, 6, 15) },
            currentTimeMillisProvider = { 1_000L },
        )

        viewModel.openCreateHabitDialog()
        viewModel.onDialogTitleChange("   ")
        viewModel.saveHabitFromDialog()

        val dialog = viewModel.uiState.value.editorDialog
        assertNotNull(dialog)
        assertTrue(dialog!!.showValidationError)
        assertTrue(viewModel.uiState.value.habits.isEmpty())

        viewModel.onDialogTitleChange("Drink Water")
        assertFalse(viewModel.uiState.value.editorDialog!!.showValidationError)
        viewModel.saveHabitFromDialog()

        assertNull(viewModel.uiState.value.editorDialog)
        assertEquals(listOf("Drink Water"), viewModel.uiState.value.habits.map { it.title })
    }

    @Test
    fun softDeletingHabit_setsIsDeletedAndUpdatedAt_andUndoRestoresHabit() = runTest {
        val today = LocalDate.of(2026, 6, 15)
        var nowMillis = 1_000L
        val repository = InMemoryHabitRepository()

        val viewModel = HabitViewModel(
            repository = repository,
            currentDateProvider = { today },
            currentTimeMillisProvider = { nowMillis },
        )

        viewModel.createHabit("Daily Walk")
        val habitId = viewModel.uiState.value.habits.single().id

        nowMillis = 2_000L
        viewModel.toggleHabitCompleted(habitId)

        // Soft-delete
        nowMillis = 3_000L
        viewModel.deleteHabit(habitId)

        assertTrue(viewModel.uiState.value.habits.isEmpty())
        assertTrue(viewModel.uiState.value.isEmpty)
        assertEquals(habitId, viewModel.uiState.value.pendingUndoDelete?.habitId)
        assertEquals("Daily Walk", viewModel.uiState.value.pendingUndoDelete?.title)

        val deletedRecord = repository.getHabitById(habitId)!!
        assertTrue(deletedRecord.isDeleted)
        assertEquals(3_000L, deletedRecord.updatedAt)
        assertTrue(repository.getActiveHabits().isEmpty())

        // Snackbar Undo restores isDeleted = false and advances updatedAt
        nowMillis = 4_000L
        viewModel.undoDeleteHabit()

        assertNull(viewModel.uiState.value.pendingUndoDelete)
        assertEquals(1, viewModel.uiState.value.habits.size)

        val restoredRecord = repository.getHabitById(habitId)!!
        assertFalse(restoredRecord.isDeleted)
        assertEquals(4_000L, restoredRecord.updatedAt)
        assertEquals(1, restoredRecord.completedCount)
        assertEquals(today.toEpochDay(), restoredRecord.lastCompletedEpochDay)

        val restoredUi = viewModel.uiState.value.habits.single()
        assertEquals("Daily Walk", restoredUi.title)
        assertTrue(restoredUi.isCompletedToday)
        assertEquals(1, restoredUi.completedCount)
    }

    @Test
    fun sortingLogic_placesAllUncompletedHabitsAboveCompletedHabitsForToday() {
        val today = LocalDate.of(2026, 6, 15)
        val todayEpochDay = today.toEpochDay()
        val yesterdayEpochDay = today.minusDays(1).toEpochDay()

        val habits = listOf(
            Habit(id = "1", title = "Alpha Done", lastCompletedEpochDay = todayEpochDay, completedCount = 3, updatedAt = 100L),
            Habit(id = "2", title = "Zeta Remaining", lastCompletedEpochDay = yesterdayEpochDay, completedCount = 2, updatedAt = 200L),
            Habit(id = "3", title = "Beta Done", lastCompletedEpochDay = todayEpochDay, completedCount = 1, updatedAt = 300L),
            Habit(id = "4", title = "Mid Remaining", lastCompletedEpochDay = null, completedCount = 0, updatedAt = 400L),
            Habit(id = "5", title = "Deleted Remaining", lastCompletedEpochDay = null, completedCount = 0, updatedAt = 500L, isDeleted = true),
        )

        val sorted = habits.sortedForDay(todayEpochDay)
        assertEquals(
            listOf("Mid Remaining", "Zeta Remaining", "Alpha Done", "Beta Done"),
            sorted.map { it.title },
        )

        // Verify ViewModel exposes the same ordering and separated sections
        val repository = InMemoryHabitRepository(initialHabits = habits)
        val viewModel = HabitViewModel(
            repository = repository,
            currentDateProvider = { today },
            currentTimeMillisProvider = { 1_000L },
        )

        val state = viewModel.uiState.value
        assertEquals(
            listOf("Mid Remaining", "Zeta Remaining", "Alpha Done", "Beta Done"),
            state.habits.map { it.title },
        )
        assertEquals(listOf("Mid Remaining", "Zeta Remaining"), state.remainingToday.map { it.title })
        assertEquals(listOf("Alpha Done", "Beta Done"), state.completedToday.map { it.title })
        assertTrue(state.remainingToday.all { !it.isCompletedToday })
        assertTrue(state.completedToday.all { it.isCompletedToday })
    }

    @Test
    fun toggleCompletedAndDayRollover_workIndependentlyAcrossMultipleHabits() = runTest {
        var currentDate = LocalDate.of(2026, 6, 15)
        var nowMillis = 1_000L
        val repository = InMemoryHabitRepository()

        val viewModel = HabitViewModel(
            repository = repository,
            currentDateProvider = { currentDate },
            currentTimeMillisProvider = { nowMillis },
        )

        viewModel.createHabit("Daily Walk")
        viewModel.createHabit("Meditate")
        val walkId = viewModel.uiState.value.habits.first { it.title == "Daily Walk" }.id
        val meditateId = viewModel.uiState.value.habits.first { it.title == "Meditate" }.id

        // Complete Daily Walk only
        nowMillis = 2_000L
        viewModel.toggleHabitCompleted(walkId)
        assertEquals(listOf("Meditate"), viewModel.uiState.value.remainingToday.map { it.title })
        assertEquals(listOf("Daily Walk"), viewModel.uiState.value.completedToday.map { it.title })
        assertEquals(1, viewModel.uiState.value.habits.first { it.id == walkId }.completedCount)
        assertEquals(0, viewModel.uiState.value.habits.first { it.id == meditateId }.completedCount)

        // Toggle Daily Walk off on the same day -> decrements back to 0 (never negative)
        nowMillis = 3_000L
        viewModel.toggleHabitCompleted(walkId)
        assertEquals(0, viewModel.uiState.value.habits.first { it.id == walkId }.completedCount)
        assertNull(repository.getHabitById(walkId)?.lastCompletedEpochDay)

        // Complete both on Day 1, then advance clock to Day 2
        nowMillis = 4_000L
        viewModel.toggleHabitCompleted(walkId)
        viewModel.toggleHabitCompleted(meditateId)
        assertEquals(2, viewModel.uiState.value.completedToday.size)

        currentDate = currentDate.plusDays(1)
        viewModel.refreshForCurrentDate()

        val nextDayState = viewModel.uiState.value
        assertEquals(2, nextDayState.remainingToday.size)
        assertTrue(nextDayState.completedToday.isEmpty())
        assertEquals(1, nextDayState.habits.first { it.id == walkId }.completedCount)
        assertEquals(1, nextDayState.habits.first { it.id == meditateId }.completedCount)
    }

    @Test
    fun togglingOffWhenPersistedCountIsZero_neverDropsBelowZero() = runTest {
        val today = LocalDate.of(2026, 6, 15)
        val habitId = UUID.randomUUID().toString()
        val repository = InMemoryHabitRepository(
            initialHabits = listOf(
                Habit(
                    id = habitId,
                    title = "Daily Walk",
                    lastCompletedEpochDay = today.toEpochDay(),
                    completedCount = 0,
                    updatedAt = 1_000L,
                ),
            ),
        )

        val viewModel = HabitViewModel(
            repository = repository,
            currentDateProvider = { today },
            currentTimeMillisProvider = { 2_000L },
        )

        viewModel.toggleHabitCompleted(habitId)

        val item = viewModel.uiState.value.habits.single()
        assertFalse(item.isCompletedToday)
        assertEquals(0, item.completedCount)
        assertEquals(0, repository.getHabitById(habitId)?.completedCount)
    }

    @Test
    fun markingHabitCompleted_exposesSupportiveCompletionMessage() {
        val repository = InMemoryHabitRepository()
        val viewModel = HabitViewModel(
            repository = repository,
            currentDateProvider = { LocalDate.of(2026, 6, 15) },
            currentTimeMillisProvider = { 1_000L },
        )

        viewModel.createHabit("Daily Walk")
        viewModel.createHabit("Meditate")
        val walkId = viewModel.uiState.value.habits.first { it.title == "Daily Walk" }.id
        val meditateId = viewModel.uiState.value.habits.first { it.title == "Meditate" }.id

        // Initially uncompleted -> empty message
        assertTrue(viewModel.uiState.value.habits.all { it.completionMessage.isEmpty() })

        // Mark Daily Walk completed -> shows supportive message only on completed habit
        viewModel.toggleHabitCompleted(walkId)
        val walkAfterComplete = viewModel.uiState.value.habits.first { it.id == walkId }
        val meditateBeforeComplete = viewModel.uiState.value.habits.first { it.id == meditateId }
        assertTrue(walkAfterComplete.isCompletedToday)
        assertEquals("Great job showing up today!", HabitViewModel.COMPLETION_MESSAGE)
        assertEquals(HabitViewModel.COMPLETION_MESSAGE, walkAfterComplete.completionMessage)
        assertEquals("", meditateBeforeComplete.completionMessage)

        // Mark Meditate completed -> shows supportive message on Meditate as well
        viewModel.toggleHabitCompleted(meditateId)
        val meditateAfterComplete = viewModel.uiState.value.habits.first { it.id == meditateId }
        assertTrue(meditateAfterComplete.isCompletedToday)
        assertEquals(HabitViewModel.COMPLETION_MESSAGE, meditateAfterComplete.completionMessage)
    }

    @Test
    fun uncheckingHabitOrAdvancingDay_clearsCompletionMessageWhilePreservingCompletedCount() {
        var currentDate = LocalDate.of(2026, 6, 15)
        val repository = InMemoryHabitRepository()
        val viewModel = HabitViewModel(
            repository = repository,
            currentDateProvider = { currentDate },
            currentTimeMillisProvider = { 1_000L },
        )

        viewModel.createHabit("Daily Walk")
        viewModel.createHabit("Read")
        val walkId = viewModel.uiState.value.habits.first { it.title == "Daily Walk" }.id
        val readId = viewModel.uiState.value.habits.first { it.title == "Read" }.id

        viewModel.toggleHabitCompleted(walkId)
        viewModel.toggleHabitCompleted(readId)
        assertTrue(viewModel.uiState.value.habits.all { it.completionMessage == HabitViewModel.COMPLETION_MESSAGE })

        // Unchecking Daily Walk on the same day clears its message and decrements its count
        viewModel.toggleHabitCompleted(walkId)
        val walkUnchecked = viewModel.uiState.value.habits.first { it.id == walkId }
        val readStillCompleted = viewModel.uiState.value.habits.first { it.id == readId }
        assertFalse(walkUnchecked.isCompletedToday)
        assertEquals("", walkUnchecked.completionMessage)
        assertEquals(0, walkUnchecked.completedCount)
        assertTrue(readStillCompleted.isCompletedToday)
        assertEquals(HabitViewModel.COMPLETION_MESSAGE, readStillCompleted.completionMessage)
        assertEquals(1, readStillCompleted.completedCount)

        // Advancing clock to next local calendar day resets daily completion and clears message while preserving completedCount
        currentDate = currentDate.plusDays(1)
        viewModel.refreshForCurrentDate()

        val readNextDay = viewModel.uiState.value.habits.first { it.id == readId }
        assertFalse(readNextDay.isCompletedToday)
        assertEquals("", readNextDay.completionMessage)
        assertEquals(1, readNextDay.completedCount)
    }
}
