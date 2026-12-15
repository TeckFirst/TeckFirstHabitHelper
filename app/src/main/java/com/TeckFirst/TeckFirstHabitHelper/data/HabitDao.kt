package com.TeckFirst.TeckFirstHabitHelper.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface HabitDao {

    @Query("SELECT * FROM habits WHERE isDeleted = 0 ORDER BY updatedAt DESC LIMIT 1")
    fun observePrimaryHabit(): Flow<HabitEntity?>

    @Query("SELECT * FROM habits WHERE isDeleted = 0 ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getPrimaryHabit(): HabitEntity?

    @Query("SELECT * FROM habits WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): HabitEntity?

    @Upsert
    suspend fun upsert(habit: HabitEntity)
}
