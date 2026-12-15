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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.util.UUID

class RoomHabitRepositoryTest {

    private class FakeHabitDao : HabitDao {
        private val entities = MutableStateFlow<Map<String, HabitEntity>>(emptyMap())

        override fun observePrimaryHabit(): Flow<HabitEntity?> =
            entities.map { map ->
                map.values
                    .filterNot { it.isDeleted }
                    .maxByOrNull { it.updatedAt }
            }

        override suspend fun getPrimaryHabit(): HabitEntity? =
            entities.value.values
                .filterNot { it.isDeleted }
                .maxByOrNull { it.updatedAt }

        override suspend fun getById(id: String): HabitEntity? = entities.value[id]

        override suspend fun upsert(habit: HabitEntity) {
            entities.value = entities.value + (habit.id to habit)
        }
    }

    @Test
    fun habitEntity_defaultsToUuidIdAndNotDeleted() {
        val entity = HabitEntity(
            title = "Daily Walk",
            updatedAt = 1_781_500_000_000L,
        )

        assertEquals(entity.id, UUID.fromString(entity.id).toString())
        assertEquals("Daily Walk", entity.title)
        assertNull(entity.lastCompletedEpochDay)
        assertEquals(0, entity.completedCount)
        assertFalse(entity.isDeleted)
    }

    @Test
    fun upsertAndRead_mapsAllFieldsBetweenEntityAndDomain() = runTest {
        val dao = FakeHabitDao()
        val repository = RoomHabitRepository(dao)
        val epochDay = LocalDate.of(2026, 6, 15).toEpochDay()
        val habit = Habit(
            id = UUID.randomUUID().toString(),
            title = "Read 15 Pages",
            lastCompletedEpochDay = epochDay,
            completedCount = 7,
            updatedAt = 1_781_500_000_000L,
            isDeleted = false,
        )

        repository.upsertHabit(habit)

        val fetched = repository.getPrimaryHabit()
        val observed = repository.observePrimaryHabit().first()
        assertEquals(habit, fetched)
        assertEquals(habit, observed)
        assertEquals(habit, habit.toEntity().toDomain())
    }

    @Test
    fun softDeletedHabit_isExcludedFromPrimaryQueries() = runTest {
        val dao = FakeHabitDao()
        val repository = RoomHabitRepository(dao)
        val deletedHabit = Habit(
            id = UUID.randomUUID().toString(),
            title = "Archived Habit",
            lastCompletedEpochDay = null,
            completedCount = 3,
            updatedAt = 1_781_500_000_000L,
            isDeleted = true,
        )

        repository.upsertHabit(deletedHabit)

        assertNull(repository.getPrimaryHabit())
        assertNull(repository.observePrimaryHabit().first())
        assertNotNull(dao.getById(deletedHabit.id))
    }
}
