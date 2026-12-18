package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.data.HabitCompletionLogDao
import com.TeckFirst.TeckFirstHabitHelper.data.HabitCompletionLogEntity
import com.TeckFirst.TeckFirstHabitHelper.data.HabitDao
import com.TeckFirst.TeckFirstHabitHelper.data.HabitEntity
import com.TeckFirst.TeckFirstHabitHelper.data.RoomHabitRepository
import com.TeckFirst.TeckFirstHabitHelper.data.toDomain
import com.TeckFirst.TeckFirstHabitHelper.data.toEntity
import com.TeckFirst.TeckFirstHabitHelper.domain.CompletionStatus
import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitCompletionLog
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Unit tests for [RoomHabitRepository], [HabitEntity]/[HabitCompletionLogEntity] defaults,
 * and domain/entity mappers.
 *
 * Uses lightweight fake DAOs in place of SQLite to verify active-habit filtering,
 * `updatedAt` ordering, soft-delete lookup via `getHabitById`, append-only completion log
 * queries/deletions, and lossless field mapping.
 */
@OptIn(ExperimentalUuidApi::class)
class RoomHabitRepositoryTest {

    // Mirrors HabitDao's SQL clauses (WHERE isDeleted = 0 ORDER BY updatedAt DESC) in memory.
    private class FakeHabitDao : HabitDao {
        private val entities = MutableStateFlow<Map<String, HabitEntity>>(emptyMap())

        override fun observeActiveHabits(): Flow<List<HabitEntity>> =
            entities.map { map ->
                map.values
                    .filterNot { it.isDeleted }
                    .sortedByDescending { it.updatedAt }
            }

        override suspend fun getActiveHabits(): List<HabitEntity> =
            entities.value.values
                .filterNot { it.isDeleted }
                .sortedByDescending { it.updatedAt }

        override suspend fun getAllHabits(): List<HabitEntity> =
            entities.value.values
                .sortedWith(compareByDescending<HabitEntity> { it.updatedAt }.thenBy { it.id })

        override suspend fun getById(id: String): HabitEntity? = entities.value[id]

        override suspend fun upsert(habit: HabitEntity) {
            entities.value = entities.value + (habit.id to habit)
        }

        override suspend fun upsertAll(habits: List<HabitEntity>) {
            entities.value = entities.value + habits.associateBy { it.id }
        }

        override suspend fun deleteAllHabits() {
            entities.value = emptyMap()
        }
    }

    // Mirrors HabitCompletionLogDao's append-only insert and descending actualActionTimestamp queries.
    private class FakeHabitCompletionLogDao : HabitCompletionLogDao {
        private val logs = MutableStateFlow<List<HabitCompletionLogEntity>>(emptyList())

        override suspend fun insert(log: HabitCompletionLogEntity) {
            require(logs.value.none { it.id == log.id }) { "Duplicate log id: ${log.id}" }
            logs.value = logs.value + log
        }

        override suspend fun insertAll(logs: List<HabitCompletionLogEntity>) {
            logs.forEach { insert(it) }
        }

        override fun observeLogsForHabit(habitId: String): Flow<List<HabitCompletionLogEntity>> =
            logs.map { list ->
                list.filter { it.habitId == habitId }
                    .sortedWith(compareByDescending<HabitCompletionLogEntity> { it.actualActionTimestamp }.thenByDescending { it.id })
            }

        override suspend fun getLogsForHabit(habitId: String): List<HabitCompletionLogEntity> =
            logs.value
                .filter { it.habitId == habitId }
                .sortedWith(compareByDescending<HabitCompletionLogEntity> { it.actualActionTimestamp }.thenByDescending { it.id })

        override suspend fun getAllLogs(): List<HabitCompletionLogEntity> =
            logs.value
                .sortedWith(compareByDescending<HabitCompletionLogEntity> { it.actualActionTimestamp }.thenByDescending { it.id })

        override suspend fun getLatestLogForHabit(habitId: String): HabitCompletionLogEntity? =
            getLogsForHabit(habitId).firstOrNull()

        override suspend fun deleteLogById(logId: String) {
            logs.value = logs.value.filterNot { it.id == logId }
        }

        override suspend fun deleteAllLogs() {
            logs.value = emptyList()
        }
    }

    @Test
    fun habitEntity_defaultsToUniqueUuidIds1DayIntervalAndNotDeleted() {
        val first = HabitEntity(title = "Daily Walk", updatedAt = 1_000L)
        val second = HabitEntity(title = "Meditate", updatedAt = 2_000L)

        assertNotEquals(first.id, second.id)
        assertEquals(first.id, Uuid.parse(first.id).toString())
        assertEquals(second.id, Uuid.parse(second.id).toString())
        assertEquals(1, first.intervalValue)
        assertEquals(IntervalUnit.DAYS, first.intervalUnit)
        assertNull(first.lastCompletedEpochDay)
        assertNull(first.lastCompletedTimestamp)
        assertNull(first.nextDueTimestamp)
        assertEquals(0, first.completedCount)
        assertFalse(first.isDeleted)
    }

    @Test
    fun completionLogEntity_defaultsToUniqueUuidAndAndroidLocalSourceDevice() {
        val first = HabitCompletionLogEntity(
            habitId = "habit-1",
            scheduledDueTimestamp = 1_000L,
            actualActionTimestamp = 1_000L,
            status = CompletionStatus.COMPLETED_ON_TIME,
        )
        val second = HabitCompletionLogEntity(
            habitId = "habit-1",
            scheduledDueTimestamp = 1_000L,
            actualActionTimestamp = 2_000L,
            status = CompletionStatus.COMPLETED_LATE,
        )

        assertNotEquals(first.id, second.id)
        assertEquals(first.id, Uuid.parse(first.id).toString())
        assertEquals(HabitCompletionLog.DEFAULT_SOURCE_DEVICE, first.sourceDevice)
        assertEquals("android_local", first.sourceDevice)
    }

    @Test
    fun upsertAndReadMultipleHabits_mapsAllV04FieldsAndExcludesSoftDeleted() = runTest {
        val dao = FakeHabitDao()
        val logDao = FakeHabitCompletionLogDao()
        val repository = RoomHabitRepository(dao, logDao)
        val epochDay = LocalDate(2026, 6, 15).toEpochDays().toLong()

        val walk = Habit(
            id = Uuid.random().toString(),
            title = "Daily Walk",
            intervalValue = 1,
            intervalUnit = IntervalUnit.DAYS,
            lastCompletedEpochDay = epochDay,
            lastCompletedTimestamp = 1_781_500_000_000L,
            nextDueTimestamp = 1_781_568_000_000L,
            completedCount = 7,
            updatedAt = 2_000L,
            isDeleted = false,
        )
        val hydrate = Habit(
            id = Uuid.random().toString(),
            title = "Hydrate",
            intervalValue = 7,
            intervalUnit = IntervalUnit.HOURS,
            lastCompletedEpochDay = null,
            lastCompletedTimestamp = null,
            nextDueTimestamp = 1_781_500_000_000L,
            completedCount = 2,
            updatedAt = 3_000L,
            isDeleted = false,
        )
        val deleted = Habit(
            id = Uuid.random().toString(),
            title = "Archived Habit",
            intervalValue = 3,
            intervalUnit = IntervalUnit.DAYS,
            lastCompletedEpochDay = null,
            lastCompletedTimestamp = null,
            nextDueTimestamp = null,
            completedCount = 5,
            updatedAt = 4_000L,
            isDeleted = true,
        )

        repository.upsertHabit(walk)
        repository.upsertHabit(hydrate)
        repository.upsertHabit(deleted)

        val fetched = repository.getActiveHabits()
        val observed = repository.observeActiveHabits().first()
        assertEquals(listOf(hydrate, walk), fetched)
        assertEquals(listOf(hydrate, walk), observed)
        assertTrue(fetched.none { it.isDeleted })
        assertEquals(walk, walk.toEntity().toDomain())

        val deletedById = repository.getHabitById(deleted.id)
        assertNotNull(deletedById)
        assertTrue(deletedById!!.isDeleted)
    }

    @Test
    fun completionLogs_insertObserveDescendingAndDeleteById() = runTest {
        val repository = RoomHabitRepository(FakeHabitDao(), FakeHabitCompletionLogDao())
        val habitId = Uuid.random().toString()

        val olderLog = HabitCompletionLog(
            id = Uuid.random().toString(),
            habitId = habitId,
            scheduledDueTimestamp = 1_000L,
            actualActionTimestamp = 1_000L,
            status = CompletionStatus.COMPLETED_ON_TIME,
        )
        val newerLog = HabitCompletionLog(
            id = Uuid.random().toString(),
            habitId = habitId,
            scheduledDueTimestamp = 2_000L,
            actualActionTimestamp = 2_500L,
            status = CompletionStatus.COMPLETED_LATE,
        )

        repository.insertCompletionLog(olderLog)
        repository.insertCompletionLog(newerLog)

        assertEquals(listOf(newerLog, olderLog), repository.getCompletionLogs(habitId))
        assertEquals(listOf(newerLog, olderLog), repository.observeCompletionLogs(habitId).first())
        assertEquals(newerLog, newerLog.toEntity().toDomain())

        repository.deleteCompletionLog(newerLog.id)
        assertEquals(listOf(olderLog), repository.getCompletionLogs(habitId))
    }
}
