package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.data.HabitDao
import com.TeckFirst.TeckFirstHabitHelper.data.HabitEntity
import com.TeckFirst.TeckFirstHabitHelper.data.RoomHabitRepository
import com.TeckFirst.TeckFirstHabitHelper.data.toDomain
import com.TeckFirst.TeckFirstHabitHelper.data.toEntity
import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.UUID

class RoomHabitRepositoryTest {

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
    fun habitEntity_defaultsToUniqueUuidIdsAndNotDeleted() {
        val first = HabitEntity(title = "Daily Walk", updatedAt = 1_000L)
        val second = HabitEntity(title = "Meditate", updatedAt = 2_000L)

        assertNotEquals(first.id, second.id)
        assertEquals(first.id, UUID.fromString(first.id).toString())
        assertEquals(second.id, UUID.fromString(second.id).toString())
        assertNull(first.lastCompletedEpochDay)
        assertEquals(0, first.completedCount)
        assertFalse(first.isDeleted)
    }

    @Test
    fun upsertAndReadMultipleHabits_mapsAllFieldsAndExcludesSoftDeleted() = runTest {
        val dao = FakeHabitDao()
        val repository = RoomHabitRepository(dao)
        val epochDay = LocalDate.of(2026, 6, 15).toEpochDay()

        val walk = Habit(
            id = UUID.randomUUID().toString(),
            title = "Daily Walk",
            lastCompletedEpochDay = epochDay,
            completedCount = 7,
            updatedAt = 2_000L,
            isDeleted = false,
        )
        val read = Habit(
            id = UUID.randomUUID().toString(),
            title = "Read 15 Pages",
            lastCompletedEpochDay = null,
            completedCount = 2,
            updatedAt = 3_000L,
            isDeleted = false,
        )
        val deleted = Habit(
            id = UUID.randomUUID().toString(),
            title = "Archived Habit",
            lastCompletedEpochDay = null,
            completedCount = 5,
            updatedAt = 4_000L,
            isDeleted = true,
        )

        repository.upsertHabit(walk)
        repository.upsertHabit(read)
        repository.upsertHabit(deleted)

        val fetched = repository.getActiveHabits()
        val observed = repository.observeActiveHabits().first()
        assertEquals(listOf(read, walk), fetched)
        assertEquals(listOf(read, walk), observed)
        assertTrue(fetched.none { it.isDeleted })
        assertEquals(walk, walk.toEntity().toDomain())

        // Soft-deleted record remains retrievable by ID for Undo/sync
        val deletedById = repository.getHabitById(deleted.id)
        assertNotNull(deletedById)
        assertTrue(deletedById!!.isDeleted)
    }
}
