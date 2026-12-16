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
}
