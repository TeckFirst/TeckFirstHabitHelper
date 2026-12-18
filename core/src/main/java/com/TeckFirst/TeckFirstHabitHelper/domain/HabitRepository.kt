package com.TeckFirst.TeckFirstHabitHelper.domain

import kotlinx.coroutines.flow.Flow

/**
 * Domain persistence contract for reading, mutating, and backing up [Habit] records.
 *
 * Abstracts Room (and in-memory fakes for tests) behind pure Kotlin domain models.
 */
interface HabitRepository {
    /** Streams all non-deleted habits (`isDeleted == false`), ordered by most recently updated first. */
    fun observeActiveHabits(): Flow<List<Habit>>

    /** Returns a one-shot snapshot of all non-deleted habits (`isDeleted == false`). */
    suspend fun getActiveHabits(): List<Habit>

    /**
     * Returns all persisted habits including soft-deleted tombstones (`isDeleted == true`),
     * used for lossless JSON backup export and future cross-device sync.
     */
    suspend fun getAllHabitsIncludingDeleted(): List<Habit>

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

    /** Returns every completion log across all habits (including soft-deleted habits) for backup export. */
    suspend fun getAllCompletionLogs(): List<HabitCompletionLog>

    /** Appends an immutable [HabitCompletionLog] event to the history log table. */
    suspend fun insertCompletionLog(log: HabitCompletionLog)

    /** Removes a single log entry by [logId] when undoing an accidental check-off. */
    suspend fun deleteCompletionLog(logId: String)

    /**
     * Atomically replaces all habits and completion logs in storage with [habits] and [logs].
     *
     * Used during validated local JSON backup restore so partial failures roll back cleanly
     * without leaving orphaned logs or corrupted state.
     */
    suspend fun replaceAllData(habits: List<Habit>, logs: List<HabitCompletionLog>)
}
