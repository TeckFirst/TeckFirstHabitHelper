package com.TeckFirst.TeckFirstHabitHelper.data

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey
import com.TeckFirst.TeckFirstHabitHelper.domain.CompletionStatus
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitCompletionLog
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Append-only Room 3 entity persisted in the `habit_completion_logs` table (schema version 4+).
 *
 * Linked to [HabitEntity] via a cascading foreign key on [habitId] and indexed for fast
 * per-habit chronological queries. Kept separate from the domain [HabitCompletionLog] model
 * so Room annotations do not leak into KMP-ready domain logic.
 */
@OptIn(ExperimentalUuidApi::class)
@Entity(
    tableName = "habit_completion_logs",
    foreignKeys = [
        ForeignKey(
            entity = HabitEntity::class,
            parentColumns = ["id"],
            childColumns = ["habitId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(name = "index_habit_completion_logs_habitId", value = ["habitId"]),
        Index(
            name = "index_habit_completion_logs_habitId_actualActionTimestamp",
            value = ["habitId", "actualActionTimestamp"],
        ),
    ],
)
data class HabitCompletionLogEntity(
    @PrimaryKey
    val id: String = Uuid.random().toString(),
    val habitId: String,
    val scheduledDueTimestamp: Long? = null,
    val actualActionTimestamp: Long,
    val status: CompletionStatus,
    // Default matches MIGRATION_3_4 so future multi-device sync can identify locally recorded events.
    @ColumnInfo(defaultValue = "android_local")
    val sourceDevice: String = HabitCompletionLog.DEFAULT_SOURCE_DEVICE,
)

/** Maps this Room [HabitCompletionLogEntity] row into the pure domain [HabitCompletionLog] model. */
fun HabitCompletionLogEntity.toDomain(): HabitCompletionLog = HabitCompletionLog(
    id = id,
    habitId = habitId,
    scheduledDueTimestamp = scheduledDueTimestamp,
    actualActionTimestamp = actualActionTimestamp,
    status = status,
    sourceDevice = sourceDevice,
)

/** Maps a pure domain [HabitCompletionLog] event into a Room [HabitCompletionLogEntity] row. */
fun HabitCompletionLog.toEntity(): HabitCompletionLogEntity = HabitCompletionLogEntity(
    id = id,
    habitId = habitId,
    scheduledDueTimestamp = scheduledDueTimestamp,
    actualActionTimestamp = actualActionTimestamp,
    status = status,
    sourceDevice = sourceDevice,
)
