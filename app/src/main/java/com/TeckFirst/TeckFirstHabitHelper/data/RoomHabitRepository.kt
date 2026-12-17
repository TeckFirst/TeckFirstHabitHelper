package com.TeckFirst.TeckFirstHabitHelper.data

import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitCompletionLog
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Room-backed implementation of [HabitRepository].
 *
 * Adapts [HabitDao] and [HabitCompletionLogDao] entity rows to and from pure domain models
 * so the ViewModel and UI layers remain decoupled from Room.
 */
class RoomHabitRepository(
    private val habitDao: HabitDao,
    private val completionLogDao: HabitCompletionLogDao,
) : HabitRepository {

    override fun observeActiveHabits(): Flow<List<Habit>> =
        habitDao.observeActiveHabits().map { entities ->
            entities.map { it.toDomain() }
        }

    override suspend fun getActiveHabits(): List<Habit> =
        habitDao.getActiveHabits().map { it.toDomain() }

    override suspend fun getHabitById(id: String): Habit? =
        habitDao.getById(id)?.toDomain()

    override suspend fun upsertHabit(habit: Habit) {
        habitDao.upsert(habit.toEntity())
    }

    override fun observeCompletionLogs(habitId: String): Flow<List<HabitCompletionLog>> =
        completionLogDao.observeLogsForHabit(habitId).map { entities ->
            entities.map { it.toDomain() }
        }

    override suspend fun getCompletionLogs(habitId: String): List<HabitCompletionLog> =
        completionLogDao.getLogsForHabit(habitId).map { it.toDomain() }

    override suspend fun insertCompletionLog(log: HabitCompletionLog) {
        completionLogDao.insert(log.toEntity())
    }

    override suspend fun deleteCompletionLog(logId: String) {
        completionLogDao.deleteLogById(logId)
    }
}
