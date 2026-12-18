package com.TeckFirst.TeckFirstHabitHelper.domain

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * Outcome of importing a local JSON backup into [HabitRepository].
 */
sealed interface BackupImportResult {
    /**
     * Backup parsed, passed integrity validation, and atomically replaced local storage.
     *
     * @property importedHabitCount Total habits restored (including soft-deleted tombstones).
     * @property activeHabitCount Active (`isDeleted == false`) habits visible to the user.
     * @property importedLogCount Total completion history log entries restored.
     */
    data class Success(
        val importedHabitCount: Int,
        val activeHabitCount: Int,
        val importedLogCount: Int,
    ) : BackupImportResult

    /**
     * Backup could not be parsed or failed validation; existing local data was left untouched.
     *
     * @property reason Human-readable explanation suitable for surfacing in the Settings UI.
     */
    data class Failure(
        val reason: String,
    ) : BackupImportResult
}

/**
 * Platform-independent local JSON backup and restore service backed by `kotlinx.serialization`.
 *
 * Exports every persisted [Habit] (including soft-deleted tombstones so UUID history stays intact),
 * every [HabitCompletionLog], and the user's [ThemeMode] preference into a versioned JSON document,
 * and validates incoming JSON completely in memory before calling [HabitRepository.replaceAllData]
 * atomically. Legacy V0.9 backups without a `themeMode` field default safely to [ThemeMode.SYSTEM].
 */
@OptIn(ExperimentalTime::class)
class HabitBackupService(
    private val repository: HabitRepository,
    private val clockMillisProvider: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val themePreferenceRepository: ThemePreferenceRepository? = null,
) {

    /**
     * Serializes all habits (active and soft-deleted), completion logs, and appearance preference
     * into formatted JSON.
     */
    suspend fun exportBackupJson(): String {
        val habits = repository.getAllHabitsIncludingDeleted()
        val logs = repository.getAllCompletionLogs()
        val payload = HabitBackupPayload(
            schemaVersion = CURRENT_SCHEMA_VERSION,
            exportedAt = clockMillisProvider(),
            themeMode = (themePreferenceRepository?.themeMode?.value ?: ThemeMode.SYSTEM).storageKey,
            habits = habits.map { it.toBackupDto() },
            completionLogs = logs.map { it.toBackupDto() },
        )
        return backupJson.encodeToString(payload)
    }

    /**
     * Parses, validates, and atomically restores [rawJson] into [repository].
     *
     * Any syntax error, unsupported schema version, invalid enum/time value, duplicate ID,
     * or orphaned completion log causes an immediate [BackupImportResult.Failure] without
     * mutating existing stored habits or logs.
     */
    suspend fun importBackupJson(rawJson: String): BackupImportResult {
        if (rawJson.isBlank()) {
            return BackupImportResult.Failure("Backup file is empty.")
        }

        val payload = runCatching {
            backupJson.decodeFromString<HabitBackupPayload>(rawJson)
        }.getOrElse { error ->
            return BackupImportResult.Failure(
                "Invalid backup JSON format: ${error.message ?: "unable to parse file."}",
            )
        }

        if (payload.schemaVersion !in 1..CURRENT_SCHEMA_VERSION) {
            return BackupImportResult.Failure(
                "Unsupported backup version (${payload.schemaVersion}).",
            )
        }

        val validatedHabits = mutableListOf<Habit>()
        val seenHabitIds = HashSet<String>(payload.habits.size)
        for (dto in payload.habits) {
            if (dto.id.isBlank()) {
                return BackupImportResult.Failure("Backup contains a habit with a blank ID.")
            }
            if (!seenHabitIds.add(dto.id)) {
                return BackupImportResult.Failure("Backup contains duplicate habit ID '${dto.id}'.")
            }
            if (dto.title.isBlank()) {
                return BackupImportResult.Failure("Backup contains a habit with a blank title.")
            }
            if (dto.intervalValue < 1) {
                return BackupImportResult.Failure(
                    "Habit '${dto.title}' has an invalid interval (${dto.intervalValue}).",
                )
            }
            if (dto.completedCount < 0) {
                return BackupImportResult.Failure(
                    "Habit '${dto.title}' has a negative completion count.",
                )
            }

            val intervalUnit = IntervalUnit.entries.firstOrNull { it.name == dto.intervalUnit }
                ?: return BackupImportResult.Failure(
                    "Habit '${dto.title}' has unknown cadence '${dto.intervalUnit}'.",
                )

            val scheduledDays = LinkedHashSet<DayOfWeek>(dto.scheduledDays.size)
            for (dayName in dto.scheduledDays) {
                val parsedDay = DayOfWeek.entries.firstOrNull { it.name == dayName }
                    ?: return BackupImportResult.Failure(
                        "Habit '${dto.title}' has invalid scheduled day '$dayName'.",
                    )
                scheduledDays.add(parsedDay)
            }

            val scheduledTimes = mutableListOf<LocalTime>()
            for (timeToken in dto.scheduledTimes) {
                val parsedTime = runCatching { LocalTime.parse(timeToken) }.getOrNull()
                    ?: return BackupImportResult.Failure(
                        "Habit '${dto.title}' has invalid scheduled time '$timeToken'.",
                    )
                scheduledTimes.add(parsedTime)
            }

            val endType = HabitEndType.parseStrict(dto.endType)
                ?: return BackupImportResult.Failure(
                    "Habit '${dto.title}' has unknown duration type '${dto.endType}'.",
                )
            if (endType == HabitEndType.SESSIONS && (dto.targetSessions == null || dto.targetSessions < 1)) {
                return BackupImportResult.Failure(
                    "Temporary habit '${dto.title}' requires a target session count of at least 1.",
                )
            }
            if (endType == HabitEndType.DATE && dto.endDateEpochDay == null) {
                return BackupImportResult.Failure(
                    "Temporary habit '${dto.title}' is missing its end date.",
                )
            }
            if (dto.makeUpPendingCount < 0) {
                return BackupImportResult.Failure(
                    "Habit '${dto.title}' has a negative make-up session count.",
                )
            }

            validatedHabits.add(
                Habit(
                    id = dto.id,
                    title = dto.title,
                    intervalValue = dto.intervalValue,
                    intervalUnit = intervalUnit,
                    scheduledDays = scheduledDays,
                    scheduledTimes = scheduledTimes.distinct().sorted(),
                    lastCompletedEpochDay = dto.lastCompletedEpochDay,
                    lastCompletedTimestamp = dto.lastCompletedTimestamp,
                    nextDueTimestamp = dto.nextDueTimestamp,
                    completedCount = dto.completedCount,
                    updatedAt = dto.updatedAt,
                    isDeleted = dto.isDeleted,
                    isReminderEnabled = dto.isReminderEnabled,
                    customReminderMessage = dto.customReminderMessage,
                    endType = endType,
                    targetSessions = if (endType == HabitEndType.SESSIONS) dto.targetSessions else null,
                    endDateEpochDay = if (endType == HabitEndType.DATE) dto.endDateEpochDay else null,
                    makeUpPendingCount = if (endType == HabitEndType.ONGOING) 0 else dto.makeUpPendingCount,
                ),
            )
        }

        val validatedLogs = mutableListOf<HabitCompletionLog>()
        val seenLogIds = HashSet<String>(payload.completionLogs.size)
        for (dto in payload.completionLogs) {
            if (dto.id.isBlank()) {
                return BackupImportResult.Failure("Backup contains a completion log with a blank ID.")
            }
            if (!seenLogIds.add(dto.id)) {
                return BackupImportResult.Failure("Backup contains duplicate log ID '${dto.id}'.")
            }
            if (dto.habitId.isBlank() || dto.habitId !in seenHabitIds) {
                return BackupImportResult.Failure(
                    "Completion log '${dto.id}' references missing habit '${dto.habitId}'.",
                )
            }
            val status = CompletionStatus.entries.firstOrNull { it.name == dto.status }
                ?: return BackupImportResult.Failure(
                    "Completion log '${dto.id}' has unknown status '${dto.status}'.",
                )
            val sourceDevice = dto.sourceDevice.ifBlank { HabitCompletionLog.DEFAULT_SOURCE_DEVICE }

            validatedLogs.add(
                HabitCompletionLog(
                    id = dto.id,
                    habitId = dto.habitId,
                    scheduledDueTimestamp = dto.scheduledDueTimestamp,
                    actualActionTimestamp = dto.actualActionTimestamp,
                    status = status,
                    sourceDevice = sourceDevice,
                ),
            )
        }

        // Missing `themeMode` in legacy V0.9 backups defaults safely to ThemeMode.SYSTEM.
        val restoredThemeMode = ThemeMode.fromStorageKey(payload.themeMode)

        return runCatching {
            repository.replaceAllData(validatedHabits, validatedLogs)
            themePreferenceRepository?.setThemeMode(restoredThemeMode)
            BackupImportResult.Success(
                importedHabitCount = validatedHabits.size,
                activeHabitCount = validatedHabits.count { !it.isDeleted },
                importedLogCount = validatedLogs.size,
            )
        }.getOrElse { error ->
            BackupImportResult.Failure(
                "Could not restore backup: ${error.message ?: "storage error."}",
            )
        }
    }

    private fun Habit.toBackupDto(): HabitBackupDto = HabitBackupDto(
        id = id,
        title = title,
        intervalValue = intervalValue,
        intervalUnit = intervalUnit.name,
        scheduledDays = DayOfWeek.entries.filter { it in scheduledDays }.map { it.name },
        scheduledTimes = scheduledTimes.distinct().sorted().map { time ->
            "${time.hour.toString().padStart(2, '0')}:${time.minute.toString().padStart(2, '0')}"
        },
        lastCompletedEpochDay = lastCompletedEpochDay,
        lastCompletedTimestamp = lastCompletedTimestamp,
        nextDueTimestamp = nextDueTimestamp,
        completedCount = completedCount,
        updatedAt = updatedAt,
        isDeleted = isDeleted,
        isReminderEnabled = isReminderEnabled,
        customReminderMessage = customReminderMessage,
        endType = endType.storageKey,
        targetSessions = targetSessions,
        endDateEpochDay = endDateEpochDay,
        makeUpPendingCount = makeUpPendingCount,
    )

    private fun HabitCompletionLog.toBackupDto(): HabitCompletionLogBackupDto =
        HabitCompletionLogBackupDto(
            id = id,
            habitId = habitId,
            scheduledDueTimestamp = scheduledDueTimestamp,
            actualActionTimestamp = actualActionTimestamp,
            status = status.name,
            sourceDevice = sourceDevice,
        )

    companion object {
        /** Current local JSON backup schema version. */
        const val CURRENT_SCHEMA_VERSION: Int = 1

        private val backupJson = Json {
            prettyPrint = true
            encodeDefaults = true
            ignoreUnknownKeys = true
            isLenient = false
        }
    }
}

@Serializable
private data class HabitBackupPayload(
    val schemaVersion: Int,
    val exportedAt: Long,
    val themeMode: String? = null,
    val habits: List<HabitBackupDto>,
    val completionLogs: List<HabitCompletionLogBackupDto>,
)

@Serializable
private data class HabitBackupDto(
    val id: String,
    val title: String,
    val intervalValue: Int = Habit.DEFAULT_INTERVAL_VALUE,
    val intervalUnit: String = Habit.DEFAULT_INTERVAL_UNIT.name,
    val scheduledDays: List<String> = emptyList(),
    val scheduledTimes: List<String> = emptyList(),
    val lastCompletedEpochDay: Long? = null,
    val lastCompletedTimestamp: Long? = null,
    val nextDueTimestamp: Long? = null,
    val completedCount: Int = 0,
    val updatedAt: Long = 0L,
    val isDeleted: Boolean = false,
    val isReminderEnabled: Boolean = false,
    val customReminderMessage: String? = null,
    val endType: String = HabitEndType.ONGOING.storageKey,
    val targetSessions: Int? = null,
    val endDateEpochDay: Long? = null,
    val makeUpPendingCount: Int = 0,
)

@Serializable
private data class HabitCompletionLogBackupDto(
    val id: String,
    val habitId: String,
    val scheduledDueTimestamp: Long? = null,
    val actualActionTimestamp: Long,
    val status: String,
    val sourceDevice: String = HabitCompletionLog.DEFAULT_SOURCE_DEVICE,
)
