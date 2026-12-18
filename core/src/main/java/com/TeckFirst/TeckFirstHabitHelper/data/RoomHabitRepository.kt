package com.TeckFirst.TeckFirstHabitHelper.data

import androidx.room3.withWriteTransaction
import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitCompletionLog
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Room 3-backed implementation of [HabitRepository].
 *
 * Adapts [HabitDao] and [HabitCompletionLogDao] entity rows to and from pure domain models
 * so the ViewModel and UI layers remain decoupled from Room. Supports atomic transactional
 * replacement for local JSON backup restores via [transactionRunner].
 */
class RoomHabitRepository(
    private val habitDao: HabitDao,
    private val completionLogDao: HabitCompletionLogDao,
    private val transactionRunner: suspend (suspend () -> Unit) -> Unit = { block -> block() },
) : HabitRepository {

    /**
     * Convenience constructor wiring DAOs and Room 3's [withWriteTransaction] directly
     * from a [HabitDatabase] instance.
     */
    constructor(database: HabitDatabase) : this(
        habitDao = database.habitDao(),
        completionLogDao = database.habitCompletionLogDao(),
        transactionRunner = { block ->
            database.withWriteTransaction {
                block()
            }
        },
    )

    override fun observeActiveHabits(): Flow<List<Habit>> =
        habitDao.observeActiveHabits().map { entities ->
            entities.map { it.toDomain() }
        }

    override suspend fun getActiveHabits(): List<Habit> =
        habitDao.getActiveHabits().map { it.toDomain() }

    override suspend fun getAllHabitsIncludingDeleted(): List<Habit> =
        habitDao.getAllHabits().map { it.toDomain() }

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

    override suspend fun getAllCompletionLogs(): List<HabitCompletionLog> =
        completionLogDao.getAllLogs().map { it.toDomain() }

    override suspend fun insertCompletionLog(log: HabitCompletionLog) {
        completionLogDao.insert(log.toEntity())
    }

    override suspend fun deleteCompletionLog(logId: String) {
        completionLogDao.deleteLogById(logId)
    }

    override suspend fun replaceAllData(habits: List<Habit>, logs: List<HabitCompletionLog>) {
        transactionRunner {
            // Clear child logs before parent habits, then insert parent habits before child logs
            // so SQLite foreign-key constraints are satisfied throughout the transaction.
            completionLogDao.deleteAllLogs()
            habitDao.deleteAllHabits()
            if (habits.isNotEmpty()) {
                habitDao.upsertAll(habits.map { it.toEntity() })
            }
            if (logs.isNotEmpty()) {
                completionLogDao.insertAll(logs.map { it.toEntity() })
            }
        }
    }
}
