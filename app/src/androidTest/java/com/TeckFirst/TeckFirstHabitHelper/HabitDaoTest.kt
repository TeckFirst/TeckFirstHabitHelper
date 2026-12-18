package com.TeckFirst.TeckFirstHabitHelper

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.TeckFirst.TeckFirstHabitHelper.data.HabitCompletionLogDao
import com.TeckFirst.TeckFirstHabitHelper.data.HabitCompletionLogEntity
import com.TeckFirst.TeckFirstHabitHelper.data.HabitDao
import com.TeckFirst.TeckFirstHabitHelper.data.HabitDatabase
import com.TeckFirst.TeckFirstHabitHelper.data.HabitEntity
import com.TeckFirst.TeckFirstHabitHelper.domain.CompletionStatus
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented Room 3 DAO tests verifying [HabitDao] and [HabitCompletionLogDao] against
 * an in-memory BundledSQLiteDriver database.
 */
@RunWith(AndroidJUnit4::class)
class HabitDaoTest {

    private lateinit var database: HabitDatabase
    private lateinit var habitDao: HabitDao
    private lateinit var completionLogDao: HabitCompletionLogDao

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder<HabitDatabase>(context = context)
            .setDriver(BundledSQLiteDriver())
            .build()
        habitDao = database.habitDao()
        completionLogDao = database.habitCompletionLogDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun upsertAndQueryMultipleHabits_persistsIntervalFieldsAndSupportsUndoRestore() = runTest {
        val todayEpochDay = LocalDate(2026, 6, 15).toEpochDays().toLong()
        val walk = HabitEntity(
            title = "Daily Walk",
            intervalValue = 3,
            intervalUnit = IntervalUnit.DAYS,
            lastCompletedEpochDay = todayEpochDay,
            lastCompletedTimestamp = 1_000L,
            nextDueTimestamp = 5_000L,
            completedCount = 3,
            updatedAt = 1_000L,
        )
        val hydrate = HabitEntity(
            title = "Hydrate",
            intervalValue = 7,
            intervalUnit = IntervalUnit.HOURS,
            lastCompletedEpochDay = null,
            lastCompletedTimestamp = null,
            nextDueTimestamp = 2_000L,
            completedCount = 1,
            updatedAt = 2_000L,
        )
        val prescheduled = HabitEntity(
            title = "Vitamins",
            intervalValue = 1,
            intervalUnit = IntervalUnit.PRESCHEDULED,
            scheduledDays = setOf(
                kotlinx.datetime.DayOfWeek.MONDAY,
                kotlinx.datetime.DayOfWeek.WEDNESDAY,
                kotlinx.datetime.DayOfWeek.FRIDAY,
            ),
            scheduledTimes = listOf(
                kotlinx.datetime.LocalTime(8, 0),
                kotlinx.datetime.LocalTime(18, 0),
            ),
            lastCompletedEpochDay = null,
            lastCompletedTimestamp = null,
            nextDueTimestamp = 3_000L,
            completedCount = 0,
            updatedAt = 2_500L,
        )

        habitDao.upsert(walk)
        habitDao.upsert(hydrate)
        habitDao.upsert(prescheduled)

        assertEquals(listOf(prescheduled, hydrate, walk), habitDao.getActiveHabits())
        assertEquals(listOf(prescheduled, hydrate, walk), habitDao.observeActiveHabits().first())

        val deletedWalk = walk.copy(isDeleted = true, updatedAt = 3_000L)
        habitDao.upsert(deletedWalk)

        assertEquals(listOf(prescheduled, hydrate), habitDao.getActiveHabits())
        assertTrue(habitDao.getById(walk.id)!!.isDeleted)

        val restoredWalk = deletedWalk.copy(isDeleted = false, updatedAt = 4_000L)
        habitDao.upsert(restoredWalk)

        assertEquals(listOf(restoredWalk, prescheduled, hydrate), habitDao.getActiveHabits())
        assertFalse(habitDao.getById(walk.id)!!.isDeleted)
    }

    @Test
    fun completionLogDao_insertsQueriesDescendingAndDeletesLatestEntry() = runTest {
        val habit = HabitEntity(title = "Daily Walk", updatedAt = 1_000L)
        habitDao.upsert(habit)

        val firstLog = HabitCompletionLogEntity(
            habitId = habit.id,
            scheduledDueTimestamp = 1_000L,
            actualActionTimestamp = 1_000L,
            status = CompletionStatus.COMPLETED_ON_TIME,
        )
        val secondLog = HabitCompletionLogEntity(
            habitId = habit.id,
            scheduledDueTimestamp = 2_000L,
            actualActionTimestamp = 2_500L,
            status = CompletionStatus.COMPLETED_LATE,
        )

        completionLogDao.insert(firstLog)
        completionLogDao.insert(secondLog)

        assertEquals(listOf(secondLog, firstLog), completionLogDao.getLogsForHabit(habit.id))
        assertEquals(listOf(secondLog, firstLog), completionLogDao.observeLogsForHabit(habit.id).first())
        assertEquals(secondLog, completionLogDao.getLatestLogForHabit(habit.id))

        completionLogDao.deleteLogById(secondLog.id)
        assertEquals(listOf(firstLog), completionLogDao.getLogsForHabit(habit.id))
    }
}
