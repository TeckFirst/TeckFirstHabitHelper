package com.TeckFirst.TeckFirstHabitHelper.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Room Data Access Object for the append-only `habit_completion_logs` event table.
 *
 * Intentionally omits `@Update` and `@Upsert` operations so historical events are never
 * overwritten in place (preventing future cloud-sync conflicts). Only single-row deletion
 * by `logId` is exposed to reverse an accidental check-off.
 */
@Dao
interface HabitCompletionLogDao {

    /** Appends a new completion log event; aborts on duplicate primary keys to enforce append-only semantics. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(log: HabitCompletionLogEntity)

    /** Continuously observes all completion logs for [habitId], newest action timestamp first. */
    @Query(
        "SELECT * FROM habit_completion_logs WHERE habitId = :habitId " +
            "ORDER BY actualActionTimestamp DESC, id DESC",
    )
    fun observeLogsForHabit(habitId: String): Flow<List<HabitCompletionLogEntity>>

    /** Returns a one-shot list of all completion logs for [habitId], newest action timestamp first. */
    @Query(
        "SELECT * FROM habit_completion_logs WHERE habitId = :habitId " +
            "ORDER BY actualActionTimestamp DESC, id DESC",
    )
    suspend fun getLogsForHabit(habitId: String): List<HabitCompletionLogEntity>

    /** Returns the most recent completion log for [habitId], or `null` if no history exists. */
    @Query(
        "SELECT * FROM habit_completion_logs WHERE habitId = :habitId " +
            "ORDER BY actualActionTimestamp DESC, id DESC LIMIT 1",
    )
    suspend fun getLatestLogForHabit(habitId: String): HabitCompletionLogEntity?

    /** Deletes a single log entry by [logId] when undoing an accidental check-off. */
    @Query("DELETE FROM habit_completion_logs WHERE id = :logId")
    suspend fun deleteLogById(logId: String)
}
