package com.TeckFirst.TeckFirstHabitHelper.data

import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomHabitRepository(
    private val habitDao: HabitDao,
) : HabitRepository {

    override fun observePrimaryHabit(): Flow<Habit?> =
        habitDao.observePrimaryHabit().map { entity -> entity?.toDomain() }

    override suspend fun getPrimaryHabit(): Habit? =
        habitDao.getPrimaryHabit()?.toDomain()

    override suspend fun upsertHabit(habit: Habit) {
        habitDao.upsert(habit.toEntity())
    }
}
