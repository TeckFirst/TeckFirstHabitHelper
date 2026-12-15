package com.TeckFirst.TeckFirstHabitHelper.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class InMemoryHabitRepository(initialHabit: Habit? = null) : HabitRepository {

    private val habitState = MutableStateFlow(initialHabit)

    override fun observePrimaryHabit(): Flow<Habit?> =
        habitState.map { habit -> habit?.takeUnless { it.isDeleted } }

    override suspend fun getPrimaryHabit(): Habit? =
        habitState.value?.takeUnless { it.isDeleted }

    override suspend fun upsertHabit(habit: Habit) {
        habitState.value = habit
    }
}
