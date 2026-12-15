package com.TeckFirst.TeckFirstHabitHelper.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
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
)

fun HabitEntity.toDomain(): Habit = Habit(
    id = id,
    title = title,
    lastCompletedEpochDay = lastCompletedEpochDay,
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
)
