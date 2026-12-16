package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.data.HabitDao
import com.TeckFirst.TeckFirstHabitHelper.data.HabitEntity
import com.TeckFirst.TeckFirstHabitHelper.data.RoomHabitRepository
import com.TeckFirst.TeckFirstHabitHelper.data.toDomain
import com.TeckFirst.TeckFirstHabitHelper.data.toEntity
import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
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
import java.util.UUID

/**
 * Unit tests for [RoomHabitRepository], [HabitEntity] defaults, and domain/entity mappers.
 *
 * Uses a lightweight [FakeHabitDao] in place of SQLite to verify active-habit filtering,
 * `updatedAt` ordering, soft-delete lookup via `getHabitById`, and lossless V0.4 field mapping.
 */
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

        override suspend fun getById(id: String): HabitEntity? = entities.value[id]

        override suspend fun upsert(habit: HabitEntity) {
            entities.value = entities.value + (habit.id to habit)
        }
    }

    @Test
    fun habitEntity_defaultsToUniqueUuidIds1DayIntervalAndNotDeleted() {
        val first = HabitEntity(title = "Daily Walk", updatedAt = 1_000L)
        val second = HabitEntity(title = "Meditate", updatedAt = 2_000L)

        assertNotEquals(first.id, second.id)
        assertEquals(first.id, UUID.fromString(first.id).toString())
        assertEquals(second.id, UUID.fromString(second.id).toString())
        assertEquals(1, first.intervalValue)
        assertEquals(IntervalUnit.DAYS, first.intervalUnit)
        assertNull(first.lastCompletedEpochDay)
        assertNull(first.lastCompletedTimestamp)
        assertNull(first.nextDueTimestamp)
        assertEquals(0, first.completedCount)
        assertFalse(first.isDeleted)
    }

    @Test
    fun upsertAndReadMultipleHabits_mapsAllV04FieldsAndExcludesSoftDeleted() = runTest {
        val dao = FakeHabitDao()
        val repository = RoomHabitRepository(dao)
        val epochDay = LocalDate(2026, 6, 15).toEpochDays().toLong()

        val walk = Habit(
            id = UUID.randomUUID().toString(),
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
            id = UUID.randomUUID().toString(),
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
            id = UUID.randomUUID().toString(),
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
}
