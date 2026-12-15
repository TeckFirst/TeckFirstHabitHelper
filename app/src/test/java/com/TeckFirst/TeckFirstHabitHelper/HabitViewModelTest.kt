package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.InMemoryHabitRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.util.UUID

class HabitViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var viewModel: HabitViewModel

    @Before
    fun setUp() {
        viewModel = HabitViewModel()
    }

    // --- V0.1 Baseline Tests ---

    @Test
    fun initialState_hasDefaultHabitTitleUncompletedAndEmptyStatusMessage() {
        val state = viewModel.uiState.value

        assertEquals("Daily Walk", state.habitTitle)
        assertFalse(state.isCompletedToday)
        assertEquals(0, state.completedCount)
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
        assertEquals(1, state.completedCount)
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
        assertEquals(1, state.completedCount)
        assertEquals(messageBeforeEdit, state.completionMessage)
    }

    // --- V0.2 Persistence, Counter & Day Rollover Tests ---

    @Test
    fun completingHabit_incrementsCompletedCountAndStoresLastCompletedEpochDay() = runTest {
        val repository = InMemoryHabitRepository()
        val dayOne = LocalDate.of(2026, 6, 15)
        var currentTimeMillis = 1_781_500_000_000L

        val vm = HabitViewModel(
            repository = repository,
            currentDateProvider = { dayOne },
            currentTimeMillisProvider = { currentTimeMillis },
        )

        currentTimeMillis += 5_000L
        vm.toggleCompletedToday()

        val uiState = vm.uiState.value
        assertTrue(uiState.isCompletedToday)
        assertEquals(1, uiState.completedCount)

        val persisted = repository.getPrimaryHabit()
        assertNotNull(persisted)
        assertEquals(1, persisted!!.completedCount)
        assertEquals(dayOne.toEpochDay(), persisted.lastCompletedEpochDay)
        assertEquals(currentTimeMillis, persisted.updatedAt)
        assertFalse(persisted.isDeleted)
        // Ensure a valid UUID string was generated for the habit id
        assertEquals(persisted.id, UUID.fromString(persisted.id).toString())
    }

    @Test
    fun advancingClockToNextLocalDay_resetsIsCompletedTodayWhilePreservingCompletedCount() = runTest {
        val repository = InMemoryHabitRepository()
        var currentDate = LocalDate.of(2026, 6, 15)

        val vm = HabitViewModel(
            repository = repository,
            currentDateProvider = { currentDate },
            currentTimeMillisProvider = { 1_781_500_000_000L },
        )

        vm.toggleCompletedToday()
        assertTrue(vm.uiState.value.isCompletedToday)
        assertEquals(1, vm.uiState.value.completedCount)

        // Advance injected clock to the next local calendar day
        currentDate = currentDate.plusDays(1)
        vm.refreshForCurrentDate()

        val nextDayState = vm.uiState.value
        assertFalse(nextDayState.isCompletedToday)
        assertEquals("", nextDayState.completionMessage)
        assertEquals(1, nextDayState.completedCount)

        // Completing again on the new day increments cumulative count to 2
        vm.toggleCompletedToday()
        assertTrue(vm.uiState.value.isCompletedToday)
        assertEquals(2, vm.uiState.value.completedCount)
        assertEquals(currentDate.toEpochDay(), repository.getPrimaryHabit()?.lastCompletedEpochDay)
    }

    @Test
    fun togglingOffOnSameDay_decrementsCompletedCountAndNeverDropsBelowZero() = runTest {
        val today = LocalDate.of(2026, 6, 15)
        val repository = InMemoryHabitRepository()

        val vm = HabitViewModel(
            repository = repository,
            currentDateProvider = { today },
            currentTimeMillisProvider = { 1_781_500_000_000L },
        )

        // Toggle on -> 1, toggle off -> 0
        vm.toggleCompletedToday()
        assertEquals(1, vm.uiState.value.completedCount)

        vm.toggleCompletedToday()
        assertFalse(vm.uiState.value.isCompletedToday)
        assertEquals(0, vm.uiState.value.completedCount)
        assertNull(repository.getPrimaryHabit()?.lastCompletedEpochDay)

        // Edge case: even if persisted data has completedCount == 0 with today's epochDay,
        // toggling off must never drop completedCount below 0.
        val edgeRepo = InMemoryHabitRepository(
            initialHabit = Habit(
                id = UUID.randomUUID().toString(),
                title = "Daily Walk",
                lastCompletedEpochDay = today.toEpochDay(),
                completedCount = 0,
                updatedAt = 1_781_500_000_000L,
            ),
        )
        val edgeVm = HabitViewModel(
            repository = edgeRepo,
            currentDateProvider = { today },
            currentTimeMillisProvider = { 1_781_500_010_000L },
        )

        assertTrue(edgeVm.uiState.value.isCompletedToday)
        edgeVm.toggleCompletedToday()

        assertFalse(edgeVm.uiState.value.isCompletedToday)
        assertEquals(0, edgeVm.uiState.value.completedCount)
        assertEquals(0, edgeRepo.getPrimaryHabit()?.completedCount)
        assertNull(edgeRepo.getPrimaryHabit()?.lastCompletedEpochDay)
    }

    @Test
    fun togglingOffOnSameDay_preservesPreviousDaysCompletions() = runTest {
        val yesterday = LocalDate.of(2026, 6, 14)
        val today = LocalDate.of(2026, 6, 15)
        val repository = InMemoryHabitRepository(
            initialHabit = Habit(
                id = UUID.randomUUID().toString(),
                title = "Daily Walk",
                lastCompletedEpochDay = yesterday.toEpochDay(),
                completedCount = 5,
                updatedAt = 1_781_400_000_000L,
            ),
        )

        val vm = HabitViewModel(
            repository = repository,
            currentDateProvider = { today },
            currentTimeMillisProvider = { 1_781_500_000_000L },
        )

        assertFalse(vm.uiState.value.isCompletedToday)
        assertEquals(5, vm.uiState.value.completedCount)

        vm.toggleCompletedToday()
        assertTrue(vm.uiState.value.isCompletedToday)
        assertEquals(6, vm.uiState.value.completedCount)

        vm.toggleCompletedToday()
        assertFalse(vm.uiState.value.isCompletedToday)
        assertEquals(5, vm.uiState.value.completedCount)
    }

    @Test
    fun persistedState_survivesViewModelRecreationAndRespectsDayRollover() = runTest {
        val repository = InMemoryHabitRepository()
        var currentDate = LocalDate.of(2026, 6, 15)

        val firstSession = HabitViewModel(
            repository = repository,
            currentDateProvider = { currentDate },
            currentTimeMillisProvider = { 1_781_500_000_000L },
        )

        firstSession.startEditingTitle()
        firstSession.onDraftTitleChange("Morning Meditation")
        firstSession.saveHabitTitle()
        firstSession.toggleCompletedToday()

        // Same-day restart: restored as completed with count = 1 and custom title
        val sameDayRestart = HabitViewModel(
            repository = repository,
            currentDateProvider = { currentDate },
            currentTimeMillisProvider = { 1_781_500_050_000L },
        )
        assertEquals("Morning Meditation", sameDayRestart.uiState.value.habitTitle)
        assertTrue(sameDayRestart.uiState.value.isCompletedToday)
        assertEquals(1, sameDayRestart.uiState.value.completedCount)
        assertEquals("Great job showing up today!", sameDayRestart.uiState.value.completionMessage)

        // Next-day restart: restored as uncompleted with count = 1 preserved
        currentDate = currentDate.plusDays(1)
        val nextDayRestart = HabitViewModel(
            repository = repository,
            currentDateProvider = { currentDate },
            currentTimeMillisProvider = { 1_781_586_400_000L },
        )
        assertEquals("Morning Meditation", nextDayRestart.uiState.value.habitTitle)
        assertFalse(nextDayRestart.uiState.value.isCompletedToday)
        assertEquals(1, nextDayRestart.uiState.value.completedCount)
        assertEquals("", nextDayRestart.uiState.value.completionMessage)
    }
}
