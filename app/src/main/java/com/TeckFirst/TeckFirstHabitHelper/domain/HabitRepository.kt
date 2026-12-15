package com.TeckFirst.TeckFirstHabitHelper.domain

import kotlinx.coroutines.flow.Flow

interface HabitRepository {
    fun observeActiveHabits(): Flow<List<Habit>>
    suspend fun getActiveHabits(): List<Habit>
    suspend fun getHabitById(id: String): Habit?
    suspend fun upsertHabit(habit: Habit)
}
