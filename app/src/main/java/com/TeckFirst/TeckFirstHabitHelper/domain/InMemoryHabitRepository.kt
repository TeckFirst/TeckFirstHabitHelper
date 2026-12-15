package com.TeckFirst.TeckFirstHabitHelper.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class InMemoryHabitRepository(
    initialHabits: List<Habit> = emptyList(),
) : HabitRepository {

    private val habitsState = MutableStateFlow(initialHabits.associateBy { it.id })

    override fun observeActiveHabits(): Flow<List<Habit>> =
        habitsState.map { map ->
            map.values
                .filterNot { it.isDeleted }
                .sortedByDescending { it.updatedAt }
        }

    override suspend fun getActiveHabits(): List<Habit> =
        habitsState.value.values
            .filterNot { it.isDeleted }
            .sortedByDescending { it.updatedAt }

    override suspend fun getHabitById(id: String): Habit? = habitsState.value[id]

    override suspend fun upsertHabit(habit: Habit) {
        habitsState.value = habitsState.value + (habit.id to habit)
    }
}
