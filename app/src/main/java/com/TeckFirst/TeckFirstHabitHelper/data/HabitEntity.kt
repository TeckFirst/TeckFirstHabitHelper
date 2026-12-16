package com.TeckFirst.TeckFirstHabitHelper.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime
import java.util.UUID

@Entity(tableName = "habits")
data class HabitEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val lastCompletedEpochDay: Long? = null,
    val completedCount: Int = 0,
    val updatedAt: Long,
    val isDeleted: Boolean = false,
    @ColumnInfo(defaultValue = "1")
    val intervalValue: Int = Habit.DEFAULT_INTERVAL_VALUE,
    @ColumnInfo(defaultValue = "DAYS")
    val intervalUnit: IntervalUnit = Habit.DEFAULT_INTERVAL_UNIT,
    val lastCompletedTimestamp: Long? = null,
    val nextDueTimestamp: Long? = null,
    @ColumnInfo(defaultValue = "")
    val scheduledDays: Set<DayOfWeek> = emptySet(),
    @ColumnInfo(defaultValue = "")
    val scheduledTimes: List<LocalTime> = emptyList(),
)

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
)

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
)
