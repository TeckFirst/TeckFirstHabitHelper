package com.TeckFirst.TeckFirstHabitHelper.domain

import kotlinx.coroutines.flow.Flow

/**
 * Domain persistence contract for reading and mutating [Habit] records.
 *
 * Abstracts Room (and in-memory fakes for tests) behind pure Kotlin domain models.
 */
interface HabitRepository {
    /** Streams all non-deleted habits (`isDeleted == false`), ordered by most recently updated first. */
    fun observeActiveHabits(): Flow<List<Habit>>

    /** Returns a one-shot snapshot of all non-deleted habits (`isDeleted == false`). */
    suspend fun getActiveHabits(): List<Habit>

    /**
     * Fetches a single habit by [id], intentionally including soft-deleted records so
     * Undo restoration and future sync logic can look up tombstoned rows.
     */
    suspend fun getHabitById(id: String): Habit?

    /** Inserts a new [habit] or replaces an existing record with the same [Habit.id]. */
    suspend fun upsertHabit(habit: Habit)

    /** Streams completion history logs for [habitId], most recent action first. */
    fun observeCompletionLogs(habitId: String): Flow<List<HabitCompletionLog>>

    /** Returns a one-shot snapshot of completion history logs for [habitId], most recent action first. */
    suspend fun getCompletionLogs(habitId: String): List<HabitCompletionLog>

    /** Appends an immutable [HabitCompletionLog] event to the history log table. */
    suspend fun insertCompletionLog(log: HabitCompletionLog)

    /** Removes a single log entry by [logId] when undoing an accidental check-off. */
    suspend fun deleteCompletionLog(logId: String)
}
