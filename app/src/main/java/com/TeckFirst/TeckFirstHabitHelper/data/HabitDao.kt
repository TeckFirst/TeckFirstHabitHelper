package com.TeckFirst.TeckFirstHabitHelper.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * Room Data Access Object for the `habits` table.
 *
 * Uses `Flow` and `suspend` signatures to remain idiomatic with coroutines and compatible
 * with Room's Kotlin Multiplatform driver model.
 */
@Dao
interface HabitDao {

    /** Continuously observes all active (non-deleted) habits, newest edits first. */
    @Query("SELECT * FROM habits WHERE isDeleted = 0 ORDER BY updatedAt DESC")
    fun observeActiveHabits(): Flow<List<HabitEntity>>

    /** Returns a one-shot list of all active (non-deleted) habits, newest edits first. */
    @Query("SELECT * FROM habits WHERE isDeleted = 0 ORDER BY updatedAt DESC")
    suspend fun getActiveHabits(): List<HabitEntity>

    /**
     * Looks up a single habit by [id] regardless of [HabitEntity.isDeleted].
     * Soft-deleted rows are intentionally included so Undo and future sync can retrieve tombstones.
     */
    @Query("SELECT * FROM habits WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): HabitEntity?

    /** Inserts a new row or updates an existing row with a matching primary key. */
    @Upsert
    suspend fun upsert(habit: HabitEntity)
}
