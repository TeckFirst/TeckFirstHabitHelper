package com.TeckFirst.TeckFirstHabitHelper.domain

import kotlinx.coroutines.flow.Flow

interface HabitRepository {
    fun observePrimaryHabit(): Flow<Habit?>
    suspend fun getPrimaryHabit(): Habit?
    suspend fun upsertHabit(habit: Habit)
}
