package com.TeckFirst.TeckFirstHabitHelper.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * Lightweight in-memory [HabitRepository] backed by [MutableStateFlow].
 *
 * Mirrors [com.TeckFirst.TeckFirstHabitHelper.data.HabitDao] soft-delete filtering,
 * descending `updatedAt` ordering, and atomic backup replacement so unit tests and
 * Compose previews behave consistently with Room without requiring SQLite.
 */
class InMemoryHabitRepository(
    initialHabits: List<Habit> = emptyList(),
    initialLogs: List<HabitCompletionLog> = emptyList(),
) : HabitRepository {

    private val habitsState = MutableStateFlow(initialHabits.associateBy { it.id })
    private val logsState = MutableStateFlow(initialLogs)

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

    override suspend fun getAllHabitsIncludingDeleted(): List<Habit> =
        habitsState.value.values
            .sortedWith(compareByDescending<Habit> { it.updatedAt }.thenBy { it.id })

    // Intentionally returns soft-deleted entries as well to match HabitDao.getById for Undo/sync.
    override suspend fun getHabitById(id: String): Habit? = habitsState.value[id]

    override suspend fun upsertHabit(habit: Habit) {
        habitsState.value = habitsState.value + (habit.id to habit)
    }

    override fun observeCompletionLogs(habitId: String): Flow<List<HabitCompletionLog>> =
        logsState.map { list ->
            list.filter { it.habitId == habitId }
                .sortedWith(
                    compareByDescending<HabitCompletionLog> { it.actualActionTimestamp }
                        .thenByDescending { it.id },
                )
        }

    override suspend fun getCompletionLogs(habitId: String): List<HabitCompletionLog> =
        logsState.value
            .filter { it.habitId == habitId }
            .sortedWith(
                compareByDescending<HabitCompletionLog> { it.actualActionTimestamp }
                    .thenByDescending { it.id },
            )

    override suspend fun getAllCompletionLogs(): List<HabitCompletionLog> =
        logsState.value
            .sortedWith(
                compareByDescending<HabitCompletionLog> { it.actualActionTimestamp }
                    .thenByDescending { it.id },
            )

    override suspend fun insertCompletionLog(log: HabitCompletionLog) {
        logsState.value = logsState.value + log
    }

    override suspend fun deleteCompletionLog(logId: String) {
        logsState.value = logsState.value.filterNot { it.id == logId }
    }

    override suspend fun replaceAllData(habits: List<Habit>, logs: List<HabitCompletionLog>) {
        habitsState.value = habits.associateBy { it.id }
        logsState.value = logs.toList()
    }
}
