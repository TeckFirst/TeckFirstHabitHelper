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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
    fun upsertAndQueryMultipleHabits_excludesSoftDeletedAndSupportsUndoRestore() = runTest {
        val todayEpochDay = LocalDate.of(2026, 6, 15).toEpochDay()
        val walk = HabitEntity(
            title = "Daily Walk",
            lastCompletedEpochDay = todayEpochDay,
            completedCount = 3,
            updatedAt = 1_000L,
        )
        val read = HabitEntity(
            title = "Read",
            lastCompletedEpochDay = null,
            completedCount = 1,
            updatedAt = 2_000L,
        )

        habitDao.upsert(walk)
        habitDao.upsert(read)

        assertEquals(listOf(read, walk), habitDao.getActiveHabits())
        assertEquals(listOf(read, walk), habitDao.observeActiveHabits().first())

        // Soft-delete walk
        val deletedWalk = walk.copy(isDeleted = true, updatedAt = 3_000L)
        habitDao.upsert(deletedWalk)

        assertEquals(listOf(read), habitDao.getActiveHabits())
        assertTrue(habitDao.getById(walk.id)!!.isDeleted)

        // Restore via Undo
        val restoredWalk = deletedWalk.copy(isDeleted = false, updatedAt = 4_000L)
        habitDao.upsert(restoredWalk)

        assertEquals(listOf(restoredWalk, read), habitDao.getActiveHabits())
        assertFalse(habitDao.getById(walk.id)!!.isDeleted)
    }
}
