package com.TeckFirst.TeckFirstHabitHelper.data

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * Room 3 Data Access Object for the `habits` table.
 *
 * Uses `Flow` and `suspend` signatures to remain idiomatic with coroutines and compatible
 * with Room 3's Kotlin Multiplatform driver model.
 */
@Dao
interface HabitDao {

    /** Continuously observes all active (non-deleted) habits, newest edits first. */
    @Query("SELECT * FROM habits WHERE isDeleted = 0 ORDER BY updatedAt DESC")
    fun observeActiveHabits(): Flow<List<HabitEntity>>

    /** Returns a one-shot list of all active (non-deleted) habits, newest edits first. */
    @Query("SELECT * FROM habits WHERE isDeleted = 0 ORDER BY updatedAt DESC")
    suspend fun getActiveHabits(): List<HabitEntity>

    /** Returns every habit row including soft-deleted tombstones for full JSON backup export. */
    @Query("SELECT * FROM habits ORDER BY updatedAt DESC, id ASC")
    suspend fun getAllHabits(): List<HabitEntity>

    /**
     * Looks up a single habit by [id] regardless of [HabitEntity.isDeleted].
     * Soft-deleted rows are intentionally included so Undo and future sync can retrieve tombstones.
     */
    @Query("SELECT * FROM habits WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): HabitEntity?

    /** Inserts a new row or updates an existing row with a matching primary key. */
    @Upsert
    suspend fun upsert(habit: HabitEntity)

    /** Batch-inserts or updates [habits] during atomic JSON backup restore. */
    @Upsert
    suspend fun upsertAll(habits: List<HabitEntity>)

    /** Clears the `habits` table inside an atomic backup restore transaction. */
    @Query("DELETE FROM habits")
    suspend fun deleteAllHabits()
}
