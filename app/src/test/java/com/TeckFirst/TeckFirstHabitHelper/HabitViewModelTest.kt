package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitScheduler
import com.TeckFirst.TeckFirstHabitHelper.domain.InMemoryHabitRepository
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.UUID
import kotlin.time.ExperimentalTime

/**
 * Unit tests for [HabitViewModel] state transitions, CRUD workflows, dialog validation,
 * soft-delete/Undo recovery, due-vs-completed sorting, interval and prescheduled rollovers,
 * and supportive completion messaging.
 *
 * Injects a mutable fake clock and UTC timezone so every rollover boundary is deterministic.
 */
@OptIn(ExperimentalTime::class)
class HabitViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val utc = TimeZone.UTC

    /** Builds a UTC epoch-millisecond timestamp for readable fake-clock setup in tests. */
    private fun utcMillis(
        year: Int,
        month: Int,
        day: Int,
        hour: Int = 9,
        minute: Int = 0,
    ): Long = LocalDateTime(year, month, day, hour, minute).toInstant(utc).toEpochMilliseconds()

    @Test
    fun initialState_whenNoHabitsExist_isEmpty() {
        val viewModel = HabitViewModel(
            repository = InMemoryHabitRepository(),
            currentTimeMillisProvider = { utcMillis(2026, 6, 15, 9, 0) },
            timeZoneProvider = { utc },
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
    fun creatingMultipleHabits_assignsUniqueUuidsNextDueAndExcludesDeletedRecords() = runTest {
        val deletedHabit = Habit(
            id = UUID.randomUUID().toString(),
            title = "Archived Habit",
            completedCount = 4,
            updatedAt = 500L,
            isDeleted = true,
        )
        val repository = InMemoryHabitRepository(initialHabits = listOf(deletedHabit))
        var nowMillis = utcMillis(2026, 6, 15, 9, 0)

        val viewModel = HabitViewModel(
            repository = repository,
            currentTimeMillisProvider = { nowMillis },
            timeZoneProvider = { utc },
        )

        nowMillis = utcMillis(2026, 6, 15, 9, 1)
        viewModel.createHabit("  Daily Walk  ")
        nowMillis = utcMillis(2026, 6, 15, 9, 2)
        viewModel.createHabit("Hydrate", intervalValue = 7, intervalUnit = IntervalUnit.HOURS)
        nowMillis = utcMillis(2026, 6, 15, 9, 3)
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

        val hydrate = activeHabits.first { it.title == "Hydrate" }
        assertEquals(7, hydrate.intervalValue)
        assertEquals(IntervalUnit.HOURS, hydrate.intervalUnit)
        assertEquals(utcMillis(2026, 6, 15, 9, 2), hydrate.nextDueTimestamp)

        val uiItems = viewModel.uiState.value.habits
        assertEquals(listOf("Daily Walk", "Hydrate"), uiItems.map { it.title })
        assertTrue(uiItems.all { it.dueStatusBadge == "Due now" })
        assertFalse(viewModel.uiState.value.isEmpty)
    }

    @Test
    fun editingHabitTitleAndInterval_advancesUpdatedAtWithoutResettingCompletedCount() = runTest {
        var nowMillis = utcMillis(2026, 6, 15, 10, 0) // Monday 10:00
        val repository = InMemoryHabitRepository()

        val viewModel = HabitViewModel(
            repository = repository,
            currentTimeMillisProvider = { nowMillis },
            timeZoneProvider = { utc },
        )

        viewModel.createHabit("Daily Walk")
        val habitId = viewModel.uiState.value.habits.single().id

        nowMillis = utcMillis(2026, 6, 15, 11, 0) // Monday 11:00
        viewModel.toggleHabitCompleted(habitId)
        val beforeEdit = repository.getHabitById(habitId)!!
        assertEquals(1, beforeEdit.completedCount)
        assertEquals(nowMillis, beforeEdit.lastCompletedTimestamp)
        assertEquals(nowMillis, beforeEdit.updatedAt)

        // Edit via dialog workflow: change title and interval to every 3 days
        nowMillis = utcMillis(2026, 6, 15, 12, 0)
        viewModel.openEditHabitDialog(habitId)
        assertTrue(viewModel.uiState.value.editorDialog?.isEditing == true)
        assertEquals("Daily Walk", viewModel.uiState.value.editorDialog?.draftTitle)
        assertEquals("1", viewModel.uiState.value.editorDialog?.intervalValueInput)
        assertEquals(IntervalUnit.DAYS, viewModel.uiState.value.editorDialog?.intervalUnit)

        viewModel.onDialogTitleChange("  Strength Session  ")
        viewModel.onDialogIntervalValueChange("3")
        viewModel.onDialogIntervalUnitChange(IntervalUnit.DAYS)
        viewModel.saveHabitFromDialog()

        assertNull(viewModel.uiState.value.editorDialog)

        val afterEdit = repository.getHabitById(habitId)!!
        val expectedThursdayDue = LocalDate(2026, 6, 18).atStartOfDayIn(utc).toEpochMilliseconds()
        assertEquals("Strength Session", afterEdit.title)
        assertEquals(3, afterEdit.intervalValue)
        assertEquals(IntervalUnit.DAYS, afterEdit.intervalUnit)
        assertEquals(1, afterEdit.completedCount)
        assertEquals(expectedThursdayDue, afterEdit.nextDueTimestamp)
        assertTrue(afterEdit.updatedAt > beforeEdit.updatedAt)

        val uiItem = viewModel.uiState.value.habits.single()
        assertEquals("Strength Session", uiItem.title)
        assertEquals("Every 3 days", uiItem.intervalLabel)
        assertEquals("Next due Thursday", uiItem.dueStatusBadge)
        assertTrue(uiItem.isCompletedToday)
        assertEquals(1, uiItem.completedCount)
    }

    @Test
    fun savingInvalidTitleOrIntervalInDialog_showsValidationErrorAndPreservesState() {
        val repository = InMemoryHabitRepository()
        val viewModel = HabitViewModel(
            repository = repository,
            currentTimeMillisProvider = { utcMillis(2026, 6, 15, 9, 0) },
            timeZoneProvider = { utc },
        )

        viewModel.openCreateHabitDialog()
        viewModel.onDialogTitleChange("   ")
        viewModel.saveHabitFromDialog()
        assertTrue(viewModel.uiState.value.editorDialog!!.showTitleError)

        viewModel.onDialogTitleChange("Drink Water")
        viewModel.onDialogIntervalValueChange("0")
        viewModel.saveHabitFromDialog()
        assertFalse(viewModel.uiState.value.editorDialog!!.showTitleError)
        assertTrue(viewModel.uiState.value.editorDialog!!.showIntervalError)
        assertTrue(viewModel.uiState.value.habits.isEmpty())

        viewModel.onDialogIntervalValueChange("4")
        viewModel.onDialogIntervalUnitChange(IntervalUnit.HOURS)
        viewModel.saveHabitFromDialog()

        assertNull(viewModel.uiState.value.editorDialog)
        val created = viewModel.uiState.value.habits.single()
        assertEquals("Drink Water", created.title)
        assertEquals("Every 4 hours", created.intervalLabel)
    }

    @Test
    fun softDeletingHabit_setsIsDeletedAndUpdatedAt_andUndoRestoresHabit() = runTest {
        var nowMillis = utcMillis(2026, 6, 15, 9, 0)
        val repository = InMemoryHabitRepository()

        val viewModel = HabitViewModel(
            repository = repository,
            currentTimeMillisProvider = { nowMillis },
            timeZoneProvider = { utc },
        )

        viewModel.createHabit("Daily Walk")
        val habitId = viewModel.uiState.value.habits.single().id

        nowMillis = utcMillis(2026, 6, 15, 10, 0)
        viewModel.toggleHabitCompleted(habitId)

        // Soft-delete
        nowMillis = utcMillis(2026, 6, 15, 11, 0)
        viewModel.deleteHabit(habitId)

        assertTrue(viewModel.uiState.value.habits.isEmpty())
        assertTrue(viewModel.uiState.value.isEmpty)
        assertEquals(habitId, viewModel.uiState.value.pendingUndoDelete?.habitId)
        assertEquals("Daily Walk", viewModel.uiState.value.pendingUndoDelete?.title)

        val deletedRecord = repository.getHabitById(habitId)!!
        assertTrue(deletedRecord.isDeleted)
        assertEquals(nowMillis, deletedRecord.updatedAt)
        assertTrue(repository.getActiveHabits().isEmpty())

        // Snackbar Undo restores isDeleted = false and advances updatedAt
        nowMillis = utcMillis(2026, 6, 15, 11, 1)
        viewModel.undoDeleteHabit()

        assertNull(viewModel.uiState.value.pendingUndoDelete)
        assertEquals(1, viewModel.uiState.value.habits.size)

        val restoredRecord = repository.getHabitById(habitId)!!
        assertFalse(restoredRecord.isDeleted)
        assertEquals(nowMillis, restoredRecord.updatedAt)
        assertEquals(1, restoredRecord.completedCount)

        val restoredUi = viewModel.uiState.value.habits.single()
        assertEquals("Daily Walk", restoredUi.title)
        assertTrue(restoredUi.isCompletedToday)
        assertEquals(1, restoredUi.completedCount)
    }

    @Test
    fun sortingLogic_placesAllDueHabitsAboveCompletedHabits() {
        val nowMillis = utcMillis(2026, 6, 15, 12, 0)
        val todayEpochDay = LocalDate(2026, 6, 15).toEpochDays().toLong()
        val tomorrowStart = LocalDate(2026, 6, 16).atStartOfDayIn(utc).toEpochMilliseconds()
        val yesterdayEpochDay = LocalDate(2026, 6, 14).toEpochDays().toLong()

        val habits = listOf(
            Habit(
                id = "1",
                title = "Alpha Done",
                lastCompletedEpochDay = todayEpochDay,
                lastCompletedTimestamp = utcMillis(2026, 6, 15, 8, 0),
                nextDueTimestamp = tomorrowStart,
                completedCount = 3,
                updatedAt = 100L,
            ),
            Habit(
                id = "2",
                title = "Zeta Remaining",
                lastCompletedEpochDay = yesterdayEpochDay,
                completedCount = 2,
                updatedAt = 200L,
            ),
            Habit(
                id = "3",
                title = "Beta Done",
                lastCompletedEpochDay = todayEpochDay,
                lastCompletedTimestamp = utcMillis(2026, 6, 15, 9, 0),
                nextDueTimestamp = tomorrowStart,
                completedCount = 1,
                updatedAt = 300L,
            ),
            Habit(
                id = "4",
                title = "Mid Remaining",
                lastCompletedEpochDay = null,
                completedCount = 0,
                updatedAt = 400L,
            ),
            Habit(
                id = "5",
                title = "Deleted Remaining",
                lastCompletedEpochDay = null,
                completedCount = 0,
                updatedAt = 500L,
                isDeleted = true,
            ),
        )

        val sorted = HabitScheduler.sortedForTime(habits, nowMillis, utc)
        assertEquals(
            listOf("Mid Remaining", "Zeta Remaining", "Alpha Done", "Beta Done"),
            sorted.map { it.title },
        )

        val repository = InMemoryHabitRepository(initialHabits = habits)
        val viewModel = HabitViewModel(
            repository = repository,
            currentTimeMillisProvider = { nowMillis },
            timeZoneProvider = { utc },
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
    fun hourlyAndMultiDayRollovers_updateStatusBadgesAndCompletionMessages() = runTest {
        var nowMillis = utcMillis(2026, 6, 15, 20, 0) // Monday 20:00
        val repository = InMemoryHabitRepository()

        val viewModel = HabitViewModel(
            repository = repository,
            currentTimeMillisProvider = { nowMillis },
            timeZoneProvider = { utc },
        )

        viewModel.createHabit("Hydrate", intervalValue = 7, intervalUnit = IntervalUnit.HOURS)
        viewModel.createHabit("Workout", intervalValue = 3, intervalUnit = IntervalUnit.DAYS)
        val hydrateId = viewModel.uiState.value.habits.first { it.title == "Hydrate" }.id
        val workoutId = viewModel.uiState.value.habits.first { it.title == "Workout" }.id

        // Complete both on Monday 20:00
        viewModel.toggleHabitCompleted(hydrateId)
        viewModel.toggleHabitCompleted(workoutId)

        val hydrateCompleted = viewModel.uiState.value.habits.first { it.id == hydrateId }
        val workoutCompleted = viewModel.uiState.value.habits.first { it.id == workoutId }
        assertTrue(hydrateCompleted.isCompletedToday)
        assertEquals("Due in 7 hours", hydrateCompleted.dueStatusBadge)
        assertEquals(HabitViewModel.COMPLETION_MESSAGE, hydrateCompleted.completionMessage)
        assertTrue(workoutCompleted.isCompletedToday)
        assertEquals("Next due Thursday", workoutCompleted.dueStatusBadge)
        assertEquals(HabitViewModel.COMPLETION_MESSAGE, workoutCompleted.completionMessage)

        // Advance to Tuesday 03:00 -> Hydrate (7h) becomes Due now, Workout (3d) stays completed until Thursday
        nowMillis = utcMillis(2026, 6, 16, 3, 0)
        viewModel.refreshForCurrentDate()

        val hydrateAt3am = viewModel.uiState.value.habits.first { it.id == hydrateId }
        val workoutAt3am = viewModel.uiState.value.habits.first { it.id == workoutId }
        assertFalse(hydrateAt3am.isCompletedToday)
        assertEquals("Due now", hydrateAt3am.dueStatusBadge)
        assertEquals("", hydrateAt3am.completionMessage)
        assertEquals(1, hydrateAt3am.completedCount)

        assertTrue(workoutAt3am.isCompletedToday)
        assertEquals("Next due Thursday", workoutAt3am.dueStatusBadge)
        assertEquals(HabitViewModel.COMPLETION_MESSAGE, workoutAt3am.completionMessage)

        // Advance to Thursday 00:00 -> Workout becomes Due now while preserving completedCount
        nowMillis = utcMillis(2026, 6, 18, 0, 0)
        viewModel.refreshForCurrentDate()

        val workoutOnThursday = viewModel.uiState.value.habits.first { it.id == workoutId }
        assertFalse(workoutOnThursday.isCompletedToday)
        assertEquals("Due now", workoutOnThursday.dueStatusBadge)
        assertEquals("", workoutOnThursday.completionMessage)
        assertEquals(1, workoutOnThursday.completedCount)
    }

    @Test
    fun togglingOffWhenPersistedCountIsZero_neverDropsBelowZeroAndClearsMessage() = runTest {
        // Seed an edge-case completed habit whose persisted completedCount is already 0 to verify non-negative clamping.
        val nowMillis = utcMillis(2026, 6, 15, 12, 0)
        val habitId = UUID.randomUUID().toString()
        val repository = InMemoryHabitRepository(
            initialHabits = listOf(
                Habit(
                    id = habitId,
                    title = "Daily Walk",
                    lastCompletedEpochDay = LocalDate(2026, 6, 15).toEpochDays().toLong(),
                    lastCompletedTimestamp = utcMillis(2026, 6, 15, 8, 0),
                    nextDueTimestamp = LocalDate(2026, 6, 16).atStartOfDayIn(utc).toEpochMilliseconds(),
                    completedCount = 0,
                    updatedAt = 1_000L,
                ),
            ),
        )

        val viewModel = HabitViewModel(
            repository = repository,
            currentTimeMillisProvider = { nowMillis },
            timeZoneProvider = { utc },
        )

        assertEquals(HabitViewModel.COMPLETION_MESSAGE, viewModel.uiState.value.habits.single().completionMessage)
        viewModel.toggleHabitCompleted(habitId)

        val item = viewModel.uiState.value.habits.single()
        assertFalse(item.isCompletedToday)
        assertEquals(0, item.completedCount)
        assertEquals("", item.completionMessage)
        assertEquals("Due now", item.dueStatusBadge)
        assertEquals(0, repository.getHabitById(habitId)?.completedCount)
    }

    @Test
    fun prescheduledHabit_createCompleteSameDayAndRollOverWeekViaViewModel() = runTest {
        // Start on Monday, June 15, 2026 at 08:00 UTC
        var nowMillis = utcMillis(2026, 6, 15, 8, 0)
        val repository = InMemoryHabitRepository()
        val viewModel = HabitViewModel(
            repository = repository,
            currentTimeMillisProvider = { nowMillis },
            timeZoneProvider = { utc },
        )

        // Create via dialog: Mon/Wed/Fri at 8:00 AM and 6:00 PM
        viewModel.openCreateHabitDialog()
        viewModel.onDialogTitleChange("Vitamins")
        viewModel.onDialogIntervalUnitChange(IntervalUnit.PRESCHEDULED)
        viewModel.onDialogScheduledDaysChange(
            setOf(
                kotlinx.datetime.DayOfWeek.MONDAY,
                kotlinx.datetime.DayOfWeek.WEDNESDAY,
                kotlinx.datetime.DayOfWeek.FRIDAY,
            ),
        )
        viewModel.onDialogScheduledTimesChange(
            listOf(
                kotlinx.datetime.LocalTime(8, 0),
                kotlinx.datetime.LocalTime(18, 0),
            ),
        )
        viewModel.saveHabitFromDialog()

        assertNull(viewModel.uiState.value.editorDialog)
        val created = viewModel.uiState.value.habits.single()
        assertEquals("Vitamins", created.title)
        assertEquals(IntervalUnit.PRESCHEDULED, created.intervalUnit)
        assertEquals("Due now", created.dueStatusBadge)
        assertFalse(created.isCompletedToday)

        // Complete 8:00 AM slot at 08:05 -> advances to 6:00 PM same day
        nowMillis = utcMillis(2026, 6, 15, 8, 5)
        viewModel.toggleHabitCompleted(created.id)
        val afterMorning = viewModel.uiState.value.habits.single()
        assertTrue(afterMorning.isCompletedToday)
        assertEquals(1, afterMorning.completedCount)
        assertEquals("Due at 6:00 PM", afterMorning.dueStatusBadge)
        assertEquals(HabitViewModel.COMPLETION_MESSAGE, afterMorning.completionMessage)
        assertEquals(utcMillis(2026, 6, 15, 18, 0), repository.getHabitById(created.id)?.nextDueTimestamp)

        // Advance to Monday 18:00 -> becomes due again
        nowMillis = utcMillis(2026, 6, 15, 18, 0)
        viewModel.refreshForCurrentDate()
        val atEvening = viewModel.uiState.value.habits.single()
        assertFalse(atEvening.isCompletedToday)
        assertEquals("Due now", atEvening.dueStatusBadge)
        assertEquals("", atEvening.completionMessage)

        // Complete 6:00 PM slot -> advances to Wednesday 8:00 AM
        nowMillis = utcMillis(2026, 6, 15, 18, 5)
        viewModel.toggleHabitCompleted(created.id)
        val afterEvening = viewModel.uiState.value.habits.single()
        assertTrue(afterEvening.isCompletedToday)
        assertEquals(2, afterEvening.completedCount)
        assertEquals("Next: Wed at 8:00 AM", afterEvening.dueStatusBadge)
        assertEquals(utcMillis(2026, 6, 17, 8, 0), repository.getHabitById(created.id)?.nextDueTimestamp)
    }

    @Test
    fun prescheduledDialogValidation_requiresAtLeastOneDayAndOneTime() {
        val viewModel = HabitViewModel(
            repository = InMemoryHabitRepository(),
            currentTimeMillisProvider = { utcMillis(2026, 6, 15, 9, 0) },
            timeZoneProvider = { utc },
        )

        viewModel.openCreateHabitDialog()
        viewModel.onDialogTitleChange("Stretch")
        viewModel.onDialogIntervalUnitChange(IntervalUnit.PRESCHEDULED)
        viewModel.onDialogScheduledDaysChange(emptySet())
        viewModel.saveHabitFromDialog()
        assertTrue(viewModel.uiState.value.editorDialog!!.showScheduleError)
        assertTrue(viewModel.uiState.value.habits.isEmpty())

        viewModel.onDialogScheduledDaysChange(setOf(kotlinx.datetime.DayOfWeek.MONDAY))
        viewModel.onDialogScheduledTimesChange(emptyList())
        viewModel.saveHabitFromDialog()
        assertTrue(viewModel.uiState.value.editorDialog!!.showScheduleError)
        assertTrue(viewModel.uiState.value.habits.isEmpty())

        viewModel.onDialogAddScheduledTime(kotlinx.datetime.LocalTime(9, 0))
        viewModel.saveHabitFromDialog()
        assertNull(viewModel.uiState.value.editorDialog)
        assertEquals(1, viewModel.uiState.value.habits.size)
    }
}
