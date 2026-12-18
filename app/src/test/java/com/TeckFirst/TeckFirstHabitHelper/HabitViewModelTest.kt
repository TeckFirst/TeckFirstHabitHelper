package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.domain.CompletionStatus
import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitCompletionLog
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitEndType
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitReminderScheduler
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitScheduler
import com.TeckFirst.TeckFirstHabitHelper.domain.InMemoryHabitRepository
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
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

    // --- V0.6 Historical Completion Logs & Habit Detail Tests ---

    @Test
    fun completingOnTimeVsAfterScheduledDueTimestamp_recordsAccurateCompletionStatus() = runTest {
        var nowMillis = utcMillis(2026, 6, 15, 7, 30) // Monday 07:30 UTC
        val repository = InMemoryHabitRepository()
        val viewModel = HabitViewModel(
            repository = repository,
            currentTimeMillisProvider = { nowMillis },
            timeZoneProvider = { utc },
        )

        viewModel.createHabit(
            title = "Vitamins",
            intervalValue = 1,
            intervalUnit = IntervalUnit.PRESCHEDULED,
            scheduledDays = setOf(kotlinx.datetime.DayOfWeek.MONDAY, kotlinx.datetime.DayOfWeek.WEDNESDAY),
            scheduledTimes = listOf(kotlinx.datetime.LocalTime(8, 0), kotlinx.datetime.LocalTime(18, 0)),
        )
        val habitId = viewModel.uiState.value.habits.single().id
        val slot800 = utcMillis(2026, 6, 15, 8, 0)
        val slot1800 = utcMillis(2026, 6, 15, 18, 0)

        // Complete 8:00 AM slot right on time at 08:00 -> COMPLETED_ON_TIME
        nowMillis = slot800
        viewModel.toggleHabitCompleted(habitId)

        // Complete 6:00 PM slot 15 minutes late at 18:15 -> COMPLETED_LATE
        nowMillis = utcMillis(2026, 6, 15, 18, 15)
        viewModel.toggleHabitCompleted(habitId)

        val logs = repository.getCompletionLogs(habitId)
        assertEquals(2, logs.size)

        // Most recent log first (18:15 late)
        val lateLog = logs[0]
        assertEquals(habitId, lateLog.habitId)
        assertEquals(slot1800, lateLog.scheduledDueTimestamp)
        assertEquals(utcMillis(2026, 6, 15, 18, 15), lateLog.actualActionTimestamp)
        assertEquals(CompletionStatus.COMPLETED_LATE, lateLog.status)
        assertEquals(HabitCompletionLog.DEFAULT_SOURCE_DEVICE, lateLog.sourceDevice)

        // Earlier log (08:00 on time)
        val onTimeLog = logs[1]
        assertEquals(slot800, onTimeLog.scheduledDueTimestamp)
        assertEquals(slot800, onTimeLog.actualActionTimestamp)
        assertEquals(CompletionStatus.COMPLETED_ON_TIME, onTimeLog.status)
    }

    @Test
    fun undoingAccidentalCheckOff_removesLatestLogAndRestoresPriorCountAndNextDueTimestamp() = runTest {
        var nowMillis = utcMillis(2026, 6, 15, 8, 0) // Monday 08:00 UTC
        val repository = InMemoryHabitRepository()
        val viewModel = HabitViewModel(
            repository = repository,
            currentTimeMillisProvider = { nowMillis },
            timeZoneProvider = { utc },
        )

        viewModel.createHabit(
            title = "Hydrate",
            intervalValue = 6,
            intervalUnit = IntervalUnit.HOURS,
        )
        val habitId = viewModel.uiState.value.habits.single().id

        // First completion at 08:00 -> completedCount = 1, nextDue = 14:00
        viewModel.toggleHabitCompleted(habitId)
        val dueAt1400 = utcMillis(2026, 6, 15, 14, 0)
        assertEquals(1, repository.getHabitById(habitId)?.completedCount)
        assertEquals(dueAt1400, repository.getHabitById(habitId)?.nextDueTimestamp)
        assertEquals(1, repository.getCompletionLogs(habitId).size)

        // Accidental second check-off at 14:10 -> completedCount = 2, nextDue = 20:10
        nowMillis = utcMillis(2026, 6, 15, 14, 10)
        viewModel.toggleHabitCompleted(habitId)
        assertEquals(2, repository.getHabitById(habitId)?.completedCount)
        assertEquals(utcMillis(2026, 6, 15, 20, 10), repository.getHabitById(habitId)?.nextDueTimestamp)
        assertEquals(2, repository.getCompletionLogs(habitId).size)

        // Undo the accidental check-off at 14:11 -> deletes 14:10 log and restores count = 1, nextDue = 14:00
        nowMillis = utcMillis(2026, 6, 15, 14, 11)
        viewModel.undoLatestCompletion(habitId)

        val restoredHabit = repository.getHabitById(habitId)!!
        assertEquals(1, restoredHabit.completedCount)
        assertEquals(dueAt1400, restoredHabit.nextDueTimestamp)
        assertEquals(utcMillis(2026, 6, 15, 8, 0), restoredHabit.lastCompletedTimestamp)

        val remainingLogs = repository.getCompletionLogs(habitId)
        assertEquals(1, remainingLogs.size)
        assertEquals(utcMillis(2026, 6, 15, 8, 0), remainingLogs.single().actualActionTimestamp)

        // UI reflects due state again since 14:11 >= restored 14:00 nextDueTimestamp
        val uiItem = viewModel.uiState.value.habits.single()
        assertFalse(uiItem.isCompletedToday)
        assertEquals("Due now", uiItem.dueStatusBadge)
        assertEquals(1, uiItem.completedCount)
    }

    @Test
    fun retroactiveLogging_insertsHistoricalLogIncrementsCountAndPreservesNewerSchedule() = runTest {
        var nowMillis = utcMillis(2026, 6, 15, 9, 0) // Monday 09:00 UTC
        val repository = InMemoryHabitRepository()
        val viewModel = HabitViewModel(
            repository = repository,
            currentTimeMillisProvider = { nowMillis },
            timeZoneProvider = { utc },
        )

        viewModel.createHabit("Daily Walk")
        val habitId = viewModel.uiState.value.habits.single().id

        // Complete today (June 15 at 09:00) -> nextDue = June 16 00:00, count = 1
        viewModel.toggleHabitCompleted(habitId)
        val expectedTomorrowDue = LocalDate(2026, 6, 16).atStartOfDayIn(utc).toEpochMilliseconds()
        assertEquals(expectedTomorrowDue, repository.getHabitById(habitId)?.nextDueTimestamp)

        // Retroactively log a missed completion from 2 days ago (June 13 at 18:30)
        val twoDaysAgoMillis = utcMillis(2026, 6, 13, 18, 30)
        viewModel.logRetroactiveCompletion(
            habitId = habitId,
            actionTimestampMillis = twoDaysAgoMillis,
            status = CompletionStatus.COMPLETED_LATE,
        )

        val updatedHabit = repository.getHabitById(habitId)!!
        assertEquals(2, updatedHabit.completedCount)
        // Logging an older historical date must not regress today's lastCompletedTimestamp or nextDueTimestamp.
        assertEquals(nowMillis, updatedHabit.lastCompletedTimestamp)
        assertEquals(expectedTomorrowDue, updatedHabit.nextDueTimestamp)

        val logs = repository.getCompletionLogs(habitId)
        assertEquals(2, logs.size)
        assertEquals(nowMillis, logs[0].actualActionTimestamp)
        assertEquals(twoDaysAgoMillis, logs[1].actualActionTimestamp)
        assertEquals(CompletionStatus.COMPLETED_LATE, logs[1].status)
    }

    @Test
    fun habitDetailScreen_exposesHistoryLogsWeeklyCalendarAndRetroactiveDialogValidation() = runTest {
        val nowMillis = utcMillis(2026, 6, 15, 10, 0) // Monday 10:00 UTC
        val repository = InMemoryHabitRepository()
        val viewModel = HabitViewModel(
            repository = repository,
            currentTimeMillisProvider = { nowMillis },
            timeZoneProvider = { utc },
        )

        viewModel.createHabit("Daily Walk")
        val habitId = viewModel.uiState.value.habits.single().id
        viewModel.toggleHabitCompleted(habitId)

        viewModel.openHabitDetail(habitId)
        val detail = viewModel.uiState.value.selectedHabitDetail
        assertNotNull(detail)
        assertEquals("Daily Walk", detail!!.habit.title)
        assertEquals(1, detail.habit.completedCount)
        assertEquals(1, detail.recentLogs.size)
        assertEquals("On time", detail.recentLogs.single().statusLabel)
        assertEquals(7, detail.weeklyDays.size)
        assertTrue(detail.weeklyDays.last().isToday)
        assertEquals(CompletionStatus.COMPLETED_ON_TIME, detail.weeklyDays.last().status)
        assertTrue(detail.canUndoLatestCompletion)

        // Retroactive dialog rejects a future date/time, then succeeds with yesterday's date/time
        viewModel.openRetroactiveLogDialog()
        viewModel.onRetroactiveDateChange(LocalDate(2026, 6, 16))
        viewModel.onRetroactiveTimeChange(kotlinx.datetime.LocalTime(12, 0))
        viewModel.saveRetroactiveLogFromDialog()
        assertTrue(viewModel.uiState.value.selectedHabitDetail!!.retroactiveLogDialog!!.showFutureError)

        viewModel.onRetroactiveDateChange(LocalDate(2026, 6, 14))
        viewModel.onRetroactiveTimeChange(kotlinx.datetime.LocalTime(17, 0))
        viewModel.onRetroactiveStatusChange(CompletionStatus.COMPLETED_LATE)
        viewModel.saveRetroactiveLogFromDialog()

        val updatedDetail = viewModel.uiState.value.selectedHabitDetail!!
        assertNull(updatedDetail.retroactiveLogDialog)
        assertEquals(2, updatedDetail.habit.completedCount)
        assertEquals(2, updatedDetail.recentLogs.size)
        assertEquals("Late", updatedDetail.recentLogs[1].statusLabel)
        assertEquals(CompletionStatus.COMPLETED_LATE, updatedDetail.weeklyDays[5].status)

        viewModel.closeHabitDetail()
        assertNull(viewModel.uiState.value.selectedHabitDetail)
    }

    @Test
    fun reminderSettings_scheduleOnCreateUpdateCompleteAndCancelOnDisableOrDelete() = runTest {
        val nowMillis = utcMillis(2026, 6, 15, 7, 30)
        val repository = InMemoryHabitRepository()
        val scheduledIds = mutableListOf<String>()
        val cancelledIds = mutableListOf<String>()
        val fakeScheduler = object : com.TeckFirst.TeckFirstHabitHelper.domain.HabitReminderScheduler {
            override fun scheduleReminder(habit: Habit) {
                scheduledIds += "${habit.id}:${habit.isReminderEnabled}:${habit.customReminderMessage}"
            }

            override fun cancelReminder(habitId: String) {
                cancelledIds += habitId
            }

            override suspend fun rescheduleAllReminders(habits: List<Habit>) = Unit
        }
        val viewModel = HabitViewModel(
            repository = repository,
            currentTimeMillisProvider = { nowMillis },
            timeZoneProvider = { utc },
            reminderScheduler = fakeScheduler,
        )

        // Create a habit via the editor dialog with reminder enabled + custom message
        viewModel.openCreateHabitDialog()
        viewModel.onDialogTitleChange("Morning Walk")
        viewModel.onDialogReminderEnabledChange(true)
        viewModel.onDialogReminderMessageChange("Fresh air awaits!")
        viewModel.saveHabitFromDialog()

        val created = viewModel.uiState.value.habits.single()
        assertTrue(created.isReminderEnabled)
        assertEquals("Fresh air awaits!", created.customReminderMessage)
        assertEquals(listOf("${created.id}:true:Fresh air awaits!"), scheduledIds)

        // Completing the habit reschedules the reminder for the next cycle
        viewModel.toggleHabitCompleted(created.id)
        assertEquals(2, scheduledIds.size)

        // Disabling the reminder via edit cancels any pending reminder
        viewModel.openEditHabitDialog(created.id)
        viewModel.onDialogReminderEnabledChange(false)
        viewModel.saveHabitFromDialog()
        assertTrue(cancelledIds.contains(created.id))

        // Deleting the habit cancels any pending reminder
        viewModel.deleteHabit(created.id)
        assertEquals(2, cancelledIds.count { it == created.id })
    }

    @Test
    fun bounceBackRecovery_resetForwardAndCompleteNow_updateStateLogsAndRemindersViaViewModel() = runTest {
        // Daily habit missed Monday June 15; user opens app on Wednesday June 17 at 10:00 AM
        val nowMillis = utcMillis(2026, 6, 17, 10, 0)
        val missedDue = LocalDate(2026, 6, 15).atStartOfDayIn(utc).toEpochMilliseconds()
        val overdueWalk = Habit(
            id = "habit-walk",
            title = "Daily Walk",
            intervalValue = 1,
            intervalUnit = IntervalUnit.DAYS,
            lastCompletedEpochDay = LocalDate(2026, 6, 14).toEpochDays(),
            lastCompletedTimestamp = utcMillis(2026, 6, 14, 9, 0),
            nextDueTimestamp = missedDue,
            completedCount = 10,
            updatedAt = utcMillis(2026, 6, 14, 9, 0),
            isReminderEnabled = true,
        )
        val overdueVitamins = Habit(
            id = "habit-vitamins",
            title = "Morning Vitamins",
            intervalUnit = IntervalUnit.PRESCHEDULED,
            scheduledDays = setOf(
                kotlinx.datetime.DayOfWeek.MONDAY,
                kotlinx.datetime.DayOfWeek.WEDNESDAY,
                kotlinx.datetime.DayOfWeek.FRIDAY,
            ),
            scheduledTimes = listOf(kotlinx.datetime.LocalTime(8, 0), kotlinx.datetime.LocalTime(18, 0)),
            nextDueTimestamp = utcMillis(2026, 6, 17, 8, 0),
            completedCount = 6,
            updatedAt = utcMillis(2026, 6, 15, 18, 0),
            isReminderEnabled = true,
        )

        val repository = InMemoryHabitRepository(initialHabits = listOf(overdueWalk, overdueVitamins))
        val scheduledIds = mutableListOf<String>()
        val fakeScheduler = object : com.TeckFirst.TeckFirstHabitHelper.domain.HabitReminderScheduler {
            override fun scheduleReminder(habit: Habit) {
                scheduledIds += habit.id
            }

            override fun cancelReminder(habitId: String) = Unit
            override suspend fun rescheduleAllReminders(habits: List<Habit>) = Unit
        }
        val viewModel = HabitViewModel(
            repository = repository,
            currentTimeMillisProvider = { nowMillis },
            timeZoneProvider = { utc },
            reminderScheduler = fakeScheduler,
        )

        // Both habits are detected as overdue with zero loss to completedCount
        assertTrue(viewModel.uiState.value.hasOverdueHabits)
        val walkUiBefore = viewModel.uiState.value.habits.first { it.id == "habit-walk" }
        assertTrue(walkUiBefore.isOverdue)
        assertEquals(10, walkUiBefore.completedCount)
        assertTrue(walkUiBefore.recoveryMessage.isNotBlank())

        // 1. Open Bounce-Back dialog for Daily Walk and choose RESET_FORWARD (guilt-free fresh start)
        viewModel.openBounceBackDialog("habit-walk")
        assertNotNull(viewModel.uiState.value.bounceBackDialog)
        viewModel.recoverHabit("habit-walk", com.TeckFirst.TeckFirstHabitHelper.domain.BounceBackMode.RESET_FORWARD)

        assertNull(viewModel.uiState.value.bounceBackDialog)
        val walkUiAfter = viewModel.uiState.value.habits.first { it.id == "habit-walk" }
        assertFalse(walkUiAfter.isOverdue)
        assertFalse(walkUiAfter.isCompletedToday)
        assertEquals(10, walkUiAfter.completedCount)
        assertEquals(LocalDate(2026, 6, 18).atStartOfDayIn(utc).toEpochMilliseconds(), walkUiAfter.nextDueTimestamp)
        val walkLogs = repository.getCompletionLogs("habit-walk")
        assertEquals(1, walkLogs.size)
        assertEquals(CompletionStatus.MISSED, walkLogs.single().status)
        assertEquals(missedDue, walkLogs.single().scheduledDueTimestamp)
        assertTrue(scheduledIds.contains("habit-walk"))

        // 2. Recover Morning Vitamins via COMPLETE_NOW -> logs COMPLETED_LATE, increments count, advances to 6:00 PM
        viewModel.recoverHabit("habit-vitamins", com.TeckFirst.TeckFirstHabitHelper.domain.BounceBackMode.COMPLETE_NOW)

        val vitaminsUiAfter = viewModel.uiState.value.habits.first { it.id == "habit-vitamins" }
        assertFalse(vitaminsUiAfter.isOverdue)
        assertTrue(vitaminsUiAfter.isCompletedToday)
        assertEquals(7, vitaminsUiAfter.completedCount)
        assertEquals(utcMillis(2026, 6, 17, 18, 0), vitaminsUiAfter.nextDueTimestamp)
        val vitaminLogs = repository.getCompletionLogs("habit-vitamins")
        assertEquals(1, vitaminLogs.size)
        assertEquals(CompletionStatus.COMPLETED_LATE, vitaminLogs.single().status)
        assertFalse(viewModel.uiState.value.hasOverdueHabits)
        assertTrue(scheduledIds.contains("habit-vitamins"))
    }

    @Test
    fun settingsBackupExportAndImport_restoresDataReschedulesRemindersAndRejectsMalformedJson() = runTest {
        val nowMillis = utcMillis(2026, 6, 17, 10, 0)
        val walk = Habit(
            id = "habit-export-1",
            title = "Daily Walk",
            intervalValue = 1,
            intervalUnit = IntervalUnit.DAYS,
            completedCount = 14,
            updatedAt = nowMillis,
            isReminderEnabled = true,
        )
        val walkLog = HabitCompletionLog(
            id = "log-export-1",
            habitId = walk.id,
            scheduledDueTimestamp = utcMillis(2026, 6, 17, 0, 0),
            actualActionTimestamp = nowMillis,
            status = CompletionStatus.COMPLETED_ON_TIME,
        )
        val sourceRepo = InMemoryHabitRepository(
            initialHabits = listOf(walk),
            initialLogs = listOf(walkLog),
        )
        val sourceVm = HabitViewModel(
            repository = sourceRepo,
            currentTimeMillisProvider = { nowMillis },
            timeZoneProvider = { utc },
        )
        assertEquals("teckfirst-habits-backup-2026-06-17.json", sourceVm.suggestedBackupFileName())
        val exportedJson = sourceVm.createBackupJson()

        val staleHabit = Habit(
            id = "habit-stale",
            title = "Stale Habit",
            completedCount = 2,
            updatedAt = nowMillis,
            isReminderEnabled = true,
        )
        val targetRepo = InMemoryHabitRepository(initialHabits = listOf(staleHabit))
        val cancelledIds = mutableListOf<String>()
        val rescheduledBatches = mutableListOf<List<String>>()
        val fakeScheduler = object : com.TeckFirst.TeckFirstHabitHelper.domain.HabitReminderScheduler {
            override fun scheduleReminder(habit: Habit) = Unit
            override fun cancelReminder(habitId: String) {
                cancelledIds += habitId
            }

            override suspend fun rescheduleAllReminders(habits: List<Habit>) {
                rescheduledBatches += habits.map { it.id }
            }
        }
        val targetVm = HabitViewModel(
            repository = targetRepo,
            currentTimeMillisProvider = { nowMillis },
            timeZoneProvider = { utc },
            reminderScheduler = fakeScheduler,
        )

        targetVm.openSettings()
        assertTrue(targetVm.uiState.value.isSettingsOpen)

        // Malformed JSON fails gracefully and leaves existing habits untouched
        targetVm.importBackupJson("{ malformed")
        assertTrue(targetVm.uiState.value.backupStatusNotice?.isError == true)
        assertEquals(listOf("habit-stale"), targetVm.uiState.value.habits.map { it.id })

        // Valid JSON replaces data, cancels removed reminders, reschedules restored active habits
        targetVm.importBackupJson(exportedJson)
        assertFalse(targetVm.uiState.value.isBackupInProgress)
        assertEquals(false, targetVm.uiState.value.backupStatusNotice?.isError)
        assertEquals(listOf("habit-export-1"), targetVm.uiState.value.habits.map { it.id })
        assertEquals(14, targetVm.uiState.value.habits.single().completedCount)
        assertEquals(1, targetRepo.getCompletionLogs("habit-export-1").size)
        assertTrue("habit-stale" in cancelledIds)
        assertEquals(listOf("habit-export-1"), rescheduledBatches.last())

        targetVm.closeSettings()
        assertFalse(targetVm.uiState.value.isSettingsOpen)
        assertNull(targetVm.uiState.value.backupStatusNotice)
    }

    @Test
    fun themeModeSelection_defaultsToSystemPersistsAcrossRestartsAndUpdatesUiState() = runTest {
        val nowMillis = utcMillis(2026, 6, 17, 10, 0)
        val themeRepository = com.TeckFirst.TeckFirstHabitHelper.domain.InMemoryThemePreferenceRepository()
        val firstSessionVm = HabitViewModel(
            repository = InMemoryHabitRepository(),
            currentTimeMillisProvider = { nowMillis },
            timeZoneProvider = { utc },
            themePreferenceRepository = themeRepository,
        )

        // First-time launch defaults to System Default.
        assertEquals(
            com.TeckFirst.TeckFirstHabitHelper.domain.ThemeMode.SYSTEM,
            firstSessionVm.uiState.value.themeMode,
        )

        // Switching to Dark persists in repository and updates uiState.
        firstSessionVm.setThemeMode(com.TeckFirst.TeckFirstHabitHelper.domain.ThemeMode.DARK)
        assertEquals(
            com.TeckFirst.TeckFirstHabitHelper.domain.ThemeMode.DARK,
            firstSessionVm.uiState.value.themeMode,
        )
        assertEquals(
            com.TeckFirst.TeckFirstHabitHelper.domain.ThemeMode.DARK,
            themeRepository.themeMode.value,
        )

        // Recreating the ViewModel against the same persistence layer restores Dark mode.
        val restartedVm = HabitViewModel(
            repository = InMemoryHabitRepository(),
            currentTimeMillisProvider = { nowMillis },
            timeZoneProvider = { utc },
            themePreferenceRepository = themeRepository,
        )
        assertEquals(
            com.TeckFirst.TeckFirstHabitHelper.domain.ThemeMode.DARK,
            restartedVm.uiState.value.themeMode,
        )

        // Switching to Light and back to System Default updates both state and persistence.
        restartedVm.setThemeMode(com.TeckFirst.TeckFirstHabitHelper.domain.ThemeMode.LIGHT)
        assertEquals(
            com.TeckFirst.TeckFirstHabitHelper.domain.ThemeMode.LIGHT,
            restartedVm.uiState.value.themeMode,
        )
        restartedVm.setThemeMode(com.TeckFirst.TeckFirstHabitHelper.domain.ThemeMode.SYSTEM)
        assertEquals(
            com.TeckFirst.TeckFirstHabitHelper.domain.ThemeMode.SYSTEM,
            restartedVm.uiState.value.themeMode,
        )
    }

    @Test
    fun temporarySessionHabit_finishesAtTargetCancelsRemindersAndReopensWhenUnchecked() = runTest {
        var nowMillis = utcMillis(2026, 12, 10, 10, 0)
        val scheduledIds = mutableListOf<String>()
        val cancelledIds = mutableListOf<String>()
        val fakeScheduler = object : HabitReminderScheduler {
            override fun scheduleReminder(habit: Habit) {
                scheduledIds += habit.id
            }

            override fun cancelReminder(habitId: String) {
                cancelledIds += habitId
            }

            override suspend fun rescheduleAllReminders(habits: List<Habit>) = Unit
        }
        val repo = InMemoryHabitRepository()
        val vm = HabitViewModel(
            repository = repo,
            currentTimeMillisProvider = { nowMillis },
            timeZoneProvider = { utc },
            reminderScheduler = fakeScheduler,
        )

        // Dialog validation rejects < 1 target sessions
        vm.openCreateHabitDialog()
        vm.onDialogTitleChange("Physical Therapy")
        vm.onDialogEndTypeChange(HabitEndType.SESSIONS)
        vm.onDialogTargetSessionsChange("0")
        vm.onDialogReminderEnabledChange(true)
        vm.saveHabitFromDialog()
        assertTrue(vm.uiState.value.editorDialog?.showTargetSessionsError == true)
        assertTrue(vm.uiState.value.habits.isEmpty())

        // Valid 2-session temporary habit saves cleanly
        vm.onDialogTargetSessionsChange("2")
        vm.saveHabitFromDialog()
        assertNull(vm.uiState.value.editorDialog)

        val created = vm.uiState.value.remainingToday.single()
        assertEquals("0 of 2 sessions", created.temporaryProgressLabel)
        assertFalse(created.isTemporaryFinished)
        assertTrue(created.id in scheduledIds)

        // Complete session 1 on Dec 10
        vm.toggleHabitCompleted(created.id)
        assertEquals(1, vm.uiState.value.completedToday.single().completedCount)
        assertEquals("1 of 2 sessions", vm.uiState.value.completedToday.single().temporaryProgressLabel)
        assertTrue(vm.uiState.value.finishedTemporaryHabits.isEmpty())

        // Advance to Dec 11 and complete session 2 (final session)
        nowMillis = utcMillis(2026, 12, 11, 10, 0)
        vm.refreshForCurrentDate()
        assertEquals(1, vm.uiState.value.remainingToday.size)
        cancelledIds.clear()

        vm.toggleHabitCompleted(created.id)
        assertTrue(vm.uiState.value.remainingToday.isEmpty())
        assertTrue(vm.uiState.value.completedToday.isEmpty())
        val finished = vm.uiState.value.finishedTemporaryHabits.single()
        assertTrue(finished.isTemporaryFinished)
        assertEquals(2, finished.completedCount)
        assertEquals("2 of 2 sessions", finished.temporaryProgressLabel)
        assertEquals("Finished", finished.dueStatusBadge)
        assertTrue("Reminder must be canceled when finished", created.id in cancelledIds)

        // Unchecking the final completion (even on a later day) reopens the habit and reschedules reminders
        nowMillis = utcMillis(2026, 12, 12, 10, 0)
        scheduledIds.clear()
        vm.toggleHabitCompleted(created.id)
        assertTrue(vm.uiState.value.finishedTemporaryHabits.isEmpty())
        val reopened = vm.uiState.value.remainingToday.single()
        assertFalse(reopened.isTemporaryFinished)
        assertEquals(1, reopened.completedCount)
        assertEquals("1 of 2 sessions", reopened.temporaryProgressLabel)
        assertTrue("Reminder should reschedule when reopened", created.id in scheduledIds)
    }

    @Test
    fun temporaryDateHabit_expiresAfterEndDateAndSupportsMakeUpAndExtendDeadline() = runTest {
        val dec31 = LocalDate(2026, 12, 31) // Thursday
        // Missed Thursday Dec 10 at 18:00; current time is Friday Dec 11 at 10:00
        var nowMillis = utcMillis(2026, 12, 11, 10, 0)
        val initialHabit = Habit(
            id = "temp-thu-vm",
            title = "Thursday Guitar",
            intervalValue = 1,
            intervalUnit = IntervalUnit.PRESCHEDULED,
            scheduledDays = setOf(DayOfWeek.THURSDAY),
            scheduledTimes = listOf(LocalTime(18, 0)),
            nextDueTimestamp = utcMillis(2026, 12, 10, 18, 0),
            completedCount = 2,
            updatedAt = nowMillis,
            endType = HabitEndType.DATE,
            endDateEpochDay = dec31.toEpochDays(),
            isReminderEnabled = true,
        )
        val repo = InMemoryHabitRepository(initialHabits = listOf(initialHabit))
        val vm = HabitViewModel(
            repository = repo,
            currentTimeMillisProvider = { nowMillis },
            timeZoneProvider = { utc },
        )

        // Initially overdue on Friday Dec 11
        val overdueItem = vm.uiState.value.remainingToday.single()
        assertTrue(overdueItem.isOverdue)
        assertEquals("Ends Dec 31, 2026", overdueItem.temporaryProgressLabel)

        // 1) Choose "Make It Up": keeps Dec 31 end date, clears overdue, unlocks make-up slot
        vm.chooseTemporaryMakeUp(initialHabit.id)
        val afterMakeUpChoice = vm.uiState.value.remainingToday.single()
        assertFalse(afterMakeUpChoice.isOverdue)
        assertEquals(dec31.toEpochDays(), afterMakeUpChoice.endDateEpochDay)
        assertEquals(1, afterMakeUpChoice.makeUpPendingCount)
        assertTrue(afterMakeUpChoice.canLogMakeUp)
        assertEquals(utcMillis(2026, 12, 17, 18, 0), afterMakeUpChoice.nextDueTimestamp)

        // Log the make-up on Saturday Dec 12: increments count, clears make-up, preserves Thu Dec 17 slot
        nowMillis = utcMillis(2026, 12, 12, 14, 0)
        vm.completeMakeUpSession(initialHabit.id)
        val afterMakeUpLogged = vm.uiState.value.habits.single()
        assertEquals(3, afterMakeUpLogged.completedCount)
        assertEquals(0, afterMakeUpLogged.makeUpPendingCount)
        assertEquals(utcMillis(2026, 12, 17, 18, 0), afterMakeUpLogged.nextDueTimestamp)

        // 2) Miss Thursday Dec 17 -> on Friday Dec 18 choose "Extend Deadline" (+1 week to Jan 7, 2027)
        nowMillis = utcMillis(2026, 12, 18, 10, 0)
        vm.refreshForCurrentDate()
        assertTrue(vm.uiState.value.remainingToday.single().isOverdue)

        vm.extendTemporaryDeadline(initialHabit.id)
        val afterExtend = vm.uiState.value.remainingToday.single()
        assertFalse(afterExtend.isOverdue)
        assertEquals(LocalDate(2027, 1, 7).toEpochDays(), afterExtend.endDateEpochDay)
        assertEquals("Ends Jan 7, 2027", afterExtend.temporaryProgressLabel)

        // 3) Inclusive on Jan 7, 2027 -> active; Jan 8, 2027 -> moves to finishedTemporaryHabits
        nowMillis = utcMillis(2027, 1, 7, 23, 0)
        vm.refreshForCurrentDate()
        assertTrue(vm.uiState.value.finishedTemporaryHabits.isEmpty())

        nowMillis = utcMillis(2027, 1, 8, 0, 5)
        vm.refreshForCurrentDate()
        assertTrue(vm.uiState.value.remainingToday.isEmpty())
        assertEquals(1, vm.uiState.value.finishedTemporaryHabits.size)
        assertEquals("Ended Jan 7, 2027", vm.uiState.value.finishedTemporaryHabits.single().temporaryProgressLabel)
    }
}
