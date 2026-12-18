package com.TeckFirst.TeckFirstHabitHelper.data

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitEndType
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Room 3 database entity persisted in the `habits` table (schema version 6).
 *
 * Kept separate from the domain [Habit] model so Room annotations do not leak into
 * platform-agnostic domain code. `@ColumnInfo(defaultValue = ...)` values must stay
 * aligned with [HabitDatabase] migrations so Room's post-migration schema validation succeeds.
 *
 * @property id KMP-compatible UUID string primary key instead of auto-increment integer to support future cross-device sync.
 * @property isDeleted Soft-delete flag (`0` = active, `1` = deleted) used for Undo and future tombstone sync.
 * @property scheduledDays Comma-delimited weekday names converted via [HabitTypeConverters] (empty for non-prescheduled rows).
 * @property scheduledTimes Comma-delimited `HH:mm` times converted via [HabitTypeConverters] (empty for non-prescheduled rows).
 * @property endType Duration mode (`ongoing`, `sessions`, or `date`) converted via [HabitTypeConverters].
 * @property targetSessions Optional session cap when [endType] is [HabitEndType.SESSIONS].
 * @property endDateEpochDay Optional inclusive local calendar end date (`LocalDate.toEpochDays()`) when [endType] is [HabitEndType.DATE].
 * @property makeUpPendingCount Count of missed temporary-habit sessions currently eligible for make-up completion.
 */
@OptIn(ExperimentalUuidApi::class)
@Entity(tableName = "habits")
data class HabitEntity(
    @PrimaryKey
    val id: String = Uuid.random().toString(),
    val title: String,
    val lastCompletedEpochDay: Long? = null,
    val completedCount: Int = 0,
    val updatedAt: Long,
    val isDeleted: Boolean = false,
    // Defaults match MIGRATION_1_2 so migrated V1 daily rows seamlessly become "Every 1 day".
    @ColumnInfo(defaultValue = "1")
    val intervalValue: Int = Habit.DEFAULT_INTERVAL_VALUE,
    @ColumnInfo(defaultValue = "DAYS")
    val intervalUnit: IntervalUnit = Habit.DEFAULT_INTERVAL_UNIT,
    val lastCompletedTimestamp: Long? = null,
    val nextDueTimestamp: Long? = null,
    // Empty-string defaults match MIGRATION_2_3 so pre-V0.5 interval rows deserialize to empty collections.
    @ColumnInfo(defaultValue = "")
    val scheduledDays: Set<DayOfWeek> = emptySet(),
    @ColumnInfo(defaultValue = "")
    val scheduledTimes: List<LocalTime> = emptyList(),
    // Defaults match MIGRATION_4_5 so pre-V0.7 habits start with reminders disabled.
    @ColumnInfo(defaultValue = "0")
    val isReminderEnabled: Boolean = false,
    val customReminderMessage: String? = null,
    // Defaults match MIGRATION_5_6 so pre-V98 habits remain ongoing with no pending make-ups.
    @ColumnInfo(defaultValue = "ongoing")
    val endType: HabitEndType = HabitEndType.ONGOING,
    val targetSessions: Int? = null,
    val endDateEpochDay: Long? = null,
    @ColumnInfo(defaultValue = "0")
    val makeUpPendingCount: Int = 0,
)

/** Maps this Room [HabitEntity] row into the pure domain [Habit] model. */
fun HabitEntity.toDomain(): Habit = Habit(
    id = id,
    title = title,
    intervalValue = intervalValue,
    intervalUnit = intervalUnit,
    scheduledDays = scheduledDays,
    scheduledTimes = scheduledTimes,
    lastCompletedEpochDay = lastCompletedEpochDay,
    lastCompletedTimestamp = lastCompletedTimestamp,
    nextDueTimestamp = nextDueTimestamp,
    completedCount = completedCount,
    updatedAt = updatedAt,
    isDeleted = isDeleted,
    isReminderEnabled = isReminderEnabled,
    customReminderMessage = customReminderMessage,
    endType = endType,
    targetSessions = targetSessions,
    endDateEpochDay = endDateEpochDay,
    makeUpPendingCount = makeUpPendingCount,
)

/** Maps a pure domain [Habit] model into a Room [HabitEntity] row for persistence. */
fun Habit.toEntity(): HabitEntity = HabitEntity(
    id = id,
    title = title,
    lastCompletedEpochDay = lastCompletedEpochDay,
    completedCount = completedCount,
    updatedAt = updatedAt,
    isDeleted = isDeleted,
    intervalValue = intervalValue,
    intervalUnit = intervalUnit,
    lastCompletedTimestamp = lastCompletedTimestamp,
    nextDueTimestamp = nextDueTimestamp,
    scheduledDays = scheduledDays,
    scheduledTimes = scheduledTimes,
    isReminderEnabled = isReminderEnabled,
    customReminderMessage = customReminderMessage,
    endType = endType,
    targetSessions = targetSessions,
    endDateEpochDay = endDateEpochDay,
    makeUpPendingCount = makeUpPendingCount,
)
