package com.TeckFirst.TeckFirstHabitHelper

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.TeckFirst.TeckFirstHabitHelper.data.HabitDao
import com.TeckFirst.TeckFirstHabitHelper.data.HabitDatabase
import com.TeckFirst.TeckFirstHabitHelper.data.HabitEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class HabitDaoTest {

    private lateinit var database: HabitDatabase
    private lateinit var habitDao: HabitDao

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder(context, HabitDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        habitDao = database.habitDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun upsertAndQueryPrimaryHabit_persistsCompletionAndCount() = runTest {
        val todayEpochDay = LocalDate.of(2026, 6, 15).toEpochDay()
        val initial = HabitEntity(
            title = "Daily Walk",
            lastCompletedEpochDay = null,
            completedCount = 0,
            updatedAt = 1_000L,
        )

        habitDao.upsert(initial)
        assertEquals(initial, habitDao.getPrimaryHabit())

        val completed = initial.copy(
            lastCompletedEpochDay = todayEpochDay,
            completedCount = 1,
            updatedAt = 2_000L,
        )
        habitDao.upsert(completed)

        val fetched = habitDao.getPrimaryHabit()
        assertEquals(completed, fetched)
        assertEquals(completed, habitDao.observePrimaryHabit().first())
    }

    @Test
    fun softDeletedHabit_isNotReturnedByPrimaryQuery() = runTest {
        val deleted = HabitEntity(
            title = "Old Habit",
            lastCompletedEpochDay = null,
            completedCount = 2,
            updatedAt = 1_000L,
            isDeleted = true,
        )

        habitDao.upsert(deleted)

        assertNull(habitDao.getPrimaryHabit())
        assertEquals(deleted, habitDao.getById(deleted.id))
    }
}
