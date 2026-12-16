package com.TeckFirst.TeckFirstHabitHelper.data

import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Room-backed implementation of [HabitRepository].
 *
 * Adapts [HabitDao] entity rows to and from pure domain [Habit] models so the ViewModel
 * and UI layers remain decoupled from Room.
 */
class RoomHabitRepository(
    private val habitDao: HabitDao,
) : HabitRepository {

    override fun observeActiveHabits(): Flow<List<Habit>> =
        habitDao.observeActiveHabits().map { entities ->
            entities.map { it.toDomain() }
        }

    override suspend fun getActiveHabits(): List<Habit> =
        habitDao.getActiveHabits().map { it.toDomain() }

    override suspend fun getHabitById(id: String): Habit? =
        habitDao.getById(id)?.toDomain()

    override suspend fun upsertHabit(habit: Habit) {
        habitDao.upsert(habit.toEntity())
    }
}
