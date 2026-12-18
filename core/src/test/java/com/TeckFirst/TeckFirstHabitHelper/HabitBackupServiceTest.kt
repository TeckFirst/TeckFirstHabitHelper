package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.domain.BackupImportResult
import com.TeckFirst.TeckFirstHabitHelper.domain.CompletionStatus
import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitBackupService
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitCompletionLog
import com.TeckFirst.TeckFirstHabitHelper.domain.InMemoryHabitRepository
import com.TeckFirst.TeckFirstHabitHelper.domain.InMemoryThemePreferenceRepository
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import com.TeckFirst.TeckFirstHabitHelper.domain.ThemeMode
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure Kotlin unit tests for [HabitBackupService] JSON export and restore behavior.
 *
 * Written test-first to guarantee lossless round-trip serialization (including UUIDs,
 * schedules, `completedCount`, soft-deleted tombstones, and completion logs) and safe
 * rejection of malformed or inconsistent JSON payloads without corrupting existing data.
 */
class HabitBackupServiceTest {

    @Test
    fun exportAndImportRoundTrip_preservesUuidsSchedulesCountsSoftDeletesAndLogs() = runTest {
        val dailyHabit = Habit(
            id = "11111111-1111-4111-8111-111111111111",
            title = "Morning Walk",
            intervalValue = 2,
            intervalUnit = IntervalUnit.DAYS,
            lastCompletedEpochDay = 20_619L,
            lastCompletedTimestamp = 1_781_510_400_000L,
            nextDueTimestamp = 1_781_654_400_000L,
            completedCount = 19,
            updatedAt = 1_781_510_400_000L,
            isDeleted = false,
            isReminderEnabled = true,
            customReminderMessage = "Fresh air resets your focus!",
        )
        val hourlyHabit = Habit(
            id = "22222222-2222-4222-8222-222222222222",
            title = "Hydrate",
            intervalValue = 4,
            intervalUnit = IntervalUnit.HOURS,
            lastCompletedEpochDay = 20_619L,
            lastCompletedTimestamp = 1_781_520_000_000L,
            nextDueTimestamp = 1_781_534_400_000L,
            completedCount = 42,
            updatedAt = 1_781_520_000_000L,
            isDeleted = false,
            isReminderEnabled = false,
            customReminderMessage = null,
        )
        val prescheduledHabit = Habit(
            id = "33333333-3333-4333-8333-333333333333",
            title = "Take Vitamins",
            intervalValue = 1,
            intervalUnit = IntervalUnit.PRESCHEDULED,
            scheduledDays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
            scheduledTimes = listOf(LocalTime(8, 0), LocalTime(20, 30)),
            lastCompletedEpochDay = 20_617L,
            lastCompletedTimestamp = 1_781_337_600_000L,
            nextDueTimestamp = 1_781_510_400_000L,
            completedCount = 11,
            updatedAt = 1_781_337_600_000L,
            isDeleted = false,
            isReminderEnabled = true,
            customReminderMessage = "Quick vitamin check-in",
        )
        val softDeletedHabit = Habit(
            id = "44444444-4444-4444-8444-444444444444",
            title = "Archived Journal",
            intervalValue = 1,
            intervalUnit = IntervalUnit.UNSCHEDULED,
            lastCompletedEpochDay = 20_610L,
            lastCompletedTimestamp = 1_780_704_000_000L,
            nextDueTimestamp = null,
            completedCount = 7,
            updatedAt = 1_780_800_000_000L,
            isDeleted = true,
            isReminderEnabled = false,
            customReminderMessage = null,
        )

        val log1 = HabitCompletionLog(
            id = "aaaa1111-1111-4111-8111-111111111111",
            habitId = dailyHabit.id,
            scheduledDueTimestamp = 1_781_481_600_000L,
            actualActionTimestamp = 1_781_510_400_000L,
            status = CompletionStatus.COMPLETED_ON_TIME,
            sourceDevice = "android_local",
        )
        val log2 = HabitCompletionLog(
            id = "bbbb2222-2222-4222-8222-222222222222",
            habitId = prescheduledHabit.id,
            scheduledDueTimestamp = 1_781_337_600_000L,
            actualActionTimestamp = 1_781_344_800_000L,
            status = CompletionStatus.COMPLETED_LATE,
            sourceDevice = "android_local",
        )
        val log3 = HabitCompletionLog(
            id = "cccc3333-3333-4333-8333-333333333333",
            habitId = prescheduledHabit.id,
            scheduledDueTimestamp = 1_781_164_800_000L,
            actualActionTimestamp = 1_781_251_200_000L,
            status = CompletionStatus.MISSED,
            sourceDevice = "android_local",
        )
        val deletedHabitLog = HabitCompletionLog(
            id = "dddd4444-4444-4444-8444-444444444444",
            habitId = softDeletedHabit.id,
            scheduledDueTimestamp = null,
            actualActionTimestamp = 1_780_704_000_000L,
            status = CompletionStatus.COMPLETED_ON_TIME,
            sourceDevice = "android_local",
        )

        val sourceRepository = InMemoryHabitRepository(
            initialHabits = listOf(dailyHabit, hourlyHabit, prescheduledHabit, softDeletedHabit),
            initialLogs = listOf(log1, log2, log3, deletedHabitLog),
        )
        val sourceService = HabitBackupService(
            repository = sourceRepository,
            clockMillisProvider = { 1_781_600_000_000L },
        )

        val exportedJson = sourceService.exportBackupJson()
        assertTrue(exportedJson.contains(dailyHabit.id))
        assertTrue(exportedJson.contains(softDeletedHabit.id))
        assertTrue(exportedJson.contains("COMPLETED_LATE"))
        assertTrue(exportedJson.contains("MISSED"))

        // Import into a target repository that already contains unrelated data.
        val preexistingHabit = Habit(
            id = "99999999-9999-4999-8999-999999999999",
            title = "Temporary Habit To Replace",
            updatedAt = 500L,
        )
        val targetRepository = InMemoryHabitRepository(
            initialHabits = listOf(preexistingHabit),
        )
        val targetService = HabitBackupService(repository = targetRepository)

        val importResult = targetService.importBackupJson(exportedJson)
        assertEquals(
            BackupImportResult.Success(
                importedHabitCount = 4,
                activeHabitCount = 3,
                importedLogCount = 4,
            ),
            importResult,
        )

        val restoredAllHabits = targetRepository.getAllHabitsIncludingDeleted().associateBy { it.id }
        assertEquals(4, restoredAllHabits.size)
        assertEquals(dailyHabit, restoredAllHabits[dailyHabit.id])
        assertEquals(hourlyHabit, restoredAllHabits[hourlyHabit.id])
        assertEquals(prescheduledHabit, restoredAllHabits[prescheduledHabit.id])
        assertEquals(softDeletedHabit, restoredAllHabits[softDeletedHabit.id])
        assertEquals(3, targetRepository.getActiveHabits().size)

        val restoredLogs = targetRepository.getAllCompletionLogs().associateBy { it.id }
        assertEquals(4, restoredLogs.size)
        assertEquals(log1, restoredLogs[log1.id])
        assertEquals(log2, restoredLogs[log2.id])
        assertEquals(log3, restoredLogs[log3.id])
        assertEquals(deletedHabitLog, restoredLogs[deletedHabitLog.id])
    }

    @Test
    fun importMalformedJson_returnsFailureAndDoesNotCorruptExistingData() = runTest {
        val existingHabit = Habit(
            id = "existing-habit-1",
            title = "Keep Me Safe",
            completedCount = 9,
            updatedAt = 10_000L,
        )
        val existingLog = HabitCompletionLog(
            id = "existing-log-1",
            habitId = existingHabit.id,
            scheduledDueTimestamp = 9_000L,
            actualActionTimestamp = 10_000L,
            status = CompletionStatus.COMPLETED_ON_TIME,
        )
        val repository = InMemoryHabitRepository(
            initialHabits = listOf(existingHabit),
            initialLogs = listOf(existingLog),
        )
        val service = HabitBackupService(repository = repository)

        val malformedPayloads = listOf(
            "",
            "   ",
            "{ not valid json",
            "[]",
            """{"schemaVersion": 999, "exportedAt": 1000, "habits": [], "completionLogs": []}""",
            """{"schemaVersion": 0, "exportedAt": 1000, "habits": [], "completionLogs": []}""",
        )

        for (payload in malformedPayloads) {
            val result = service.importBackupJson(payload)
            assertTrue("Expected failure for payload: $payload", result is BackupImportResult.Failure)
            assertEquals(listOf(existingHabit), repository.getAllHabitsIncludingDeleted())
            assertEquals(listOf(existingLog), repository.getAllCompletionLogs())
        }
    }

    @Test
    fun importSemanticallyInvalidPayload_rejectsOrphanLogsAndInvalidFieldsWithoutCorruptingData() = runTest {
        val existingHabit = Habit(
            id = "existing-habit-2",
            title = "Unchanged Habit",
            completedCount = 4,
            updatedAt = 20_000L,
        )
        val repository = InMemoryHabitRepository(initialHabits = listOf(existingHabit))
        val service = HabitBackupService(repository = repository)

        // Log references a habitId that does not exist in `habits` -> would violate FK / integrity.
        val orphanLogPayload = """
            {
              "schemaVersion": 1,
              "exportedAt": 1781600000000,
              "habits": [
                {
                  "id": "h-1",
                  "title": "Walk",
                  "intervalValue": 1,
                  "intervalUnit": "DAYS",
                  "scheduledDays": [],
                  "scheduledTimes": [],
                  "completedCount": 1,
                  "updatedAt": 1000,
                  "isDeleted": false,
                  "isReminderEnabled": false
                }
              ],
              "completionLogs": [
                {
                  "id": "log-orphan",
                  "habitId": "missing-habit-id",
                  "actualActionTimestamp": 1000,
                  "status": "COMPLETED_ON_TIME",
                  "sourceDevice": "android_local"
                }
              ]
            }
        """.trimIndent()

        val invalidIntervalPayload = """
            {
              "schemaVersion": 1,
              "exportedAt": 1781600000000,
              "habits": [
                {
                  "id": "h-bad",
                  "title": "Walk",
                  "intervalValue": 0,
                  "intervalUnit": "DAYS",
                  "scheduledDays": [],
                  "scheduledTimes": [],
                  "completedCount": 0,
                  "updatedAt": 1000,
                  "isDeleted": false,
                  "isReminderEnabled": false
                }
              ],
              "completionLogs": []
            }
        """.trimIndent()

        val duplicateHabitIdPayload = """
            {
              "schemaVersion": 1,
              "exportedAt": 1781600000000,
              "habits": [
                {
                  "id": "dup-id",
                  "title": "Walk",
                  "intervalValue": 1,
                  "intervalUnit": "DAYS",
                  "scheduledDays": [],
                  "scheduledTimes": [],
                  "completedCount": 0,
                  "updatedAt": 1000,
                  "isDeleted": false,
                  "isReminderEnabled": false
                },
                {
                  "id": "dup-id",
                  "title": "Read",
                  "intervalValue": 1,
                  "intervalUnit": "DAYS",
                  "scheduledDays": [],
                  "scheduledTimes": [],
                  "completedCount": 0,
                  "updatedAt": 2000,
                  "isDeleted": false,
                  "isReminderEnabled": false
                }
              ],
              "completionLogs": []
            }
        """.trimIndent()

        assertTrue(service.importBackupJson(orphanLogPayload) is BackupImportResult.Failure)
        assertTrue(service.importBackupJson(invalidIntervalPayload) is BackupImportResult.Failure)
        assertTrue(service.importBackupJson(duplicateHabitIdPayload) is BackupImportResult.Failure)

        // Existing data must remain completely intact after all rejected imports.
        assertEquals(listOf(existingHabit), repository.getAllHabitsIncludingDeleted())
        assertTrue(repository.getAllCompletionLogs().isEmpty())
    }

    @Test
    fun exportAndImportThemeMode_roundTripsSelectionAndDefaultsLegacyV09BackupsToSystem() = runTest {
        val habit = Habit(
            id = "theme-backup-habit-1",
            title = "Evening Reading",
            completedCount = 5,
            updatedAt = 50_000L,
        )
        val sourceRepo = InMemoryHabitRepository(initialHabits = listOf(habit))
        val sourceThemeRepo = InMemoryThemePreferenceRepository(initialMode = ThemeMode.DARK)
        val sourceService = HabitBackupService(
            repository = sourceRepo,
            clockMillisProvider = { 60_000L },
            themePreferenceRepository = sourceThemeRepo,
        )

        val exportedJson = sourceService.exportBackupJson()
        assertTrue(exportedJson.contains("\"themeMode\": \"dark\""))

        // Importing on a fresh device restores ThemeMode.DARK alongside habits.
        val targetRepo = InMemoryHabitRepository()
        val targetThemeRepo = InMemoryThemePreferenceRepository(initialMode = ThemeMode.SYSTEM)
        val targetService = HabitBackupService(
            repository = targetRepo,
            themePreferenceRepository = targetThemeRepo,
        )

        val result = targetService.importBackupJson(exportedJson)
        assertTrue(result is BackupImportResult.Success)
        assertEquals(ThemeMode.DARK, targetThemeRepo.themeMode.value)

        // Malformed JSON must not change the already-saved theme preference.
        val malformedResult = targetService.importBackupJson("{ not valid json")
        assertTrue(malformedResult is BackupImportResult.Failure)
        assertEquals(ThemeMode.DARK, targetThemeRepo.themeMode.value)

        // Importing a legacy V0.9 backup JSON with no `themeMode` field succeeds and defaults to SYSTEM.
        val legacyV09Json = """
            {
              "schemaVersion": 1,
              "exportedAt": 55000,
              "habits": [
                {
                  "id": "legacy-v09-habit",
                  "title": "Morning Stretch",
                  "intervalValue": 1,
                  "intervalUnit": "DAYS",
                  "scheduledDays": [],
                  "scheduledTimes": [],
                  "completedCount": 3,
                  "updatedAt": 55000,
                  "isDeleted": false,
                  "isReminderEnabled": false
                }
              ],
              "completionLogs": []
            }
        """.trimIndent()
        val legacyResult = targetService.importBackupJson(legacyV09Json)
        assertTrue(legacyResult is BackupImportResult.Success)
        assertEquals(ThemeMode.SYSTEM, targetThemeRepo.themeMode.value)
    }

    @Test
    fun exportAndImportTemporaryHabits_roundTripsFieldsAndDefaultsLegacyBackupsToOngoing() = runTest {
        val dec31EpochDay = kotlinx.datetime.LocalDate(2026, 12, 31).toEpochDays()
        val sessionHabit = Habit(
            id = "temp-sessions-backup",
            title = "7-Week Therapy",
            intervalValue = 1,
            intervalUnit = IntervalUnit.PRESCHEDULED,
            scheduledDays = setOf(DayOfWeek.THURSDAY),
            scheduledTimes = listOf(LocalTime(18, 0)),
            completedCount = 3,
            updatedAt = 70_000L,
            endType = com.TeckFirst.TeckFirstHabitHelper.domain.HabitEndType.SESSIONS,
            targetSessions = 7,
            makeUpPendingCount = 1,
        )
        val dateHabit = Habit(
            id = "temp-date-backup",
            title = "December Mobility",
            intervalValue = 1,
            intervalUnit = IntervalUnit.DAYS,
            completedCount = 5,
            updatedAt = 71_000L,
            endType = com.TeckFirst.TeckFirstHabitHelper.domain.HabitEndType.DATE,
            endDateEpochDay = dec31EpochDay,
        )
        val sourceRepo = InMemoryHabitRepository(initialHabits = listOf(sessionHabit, dateHabit))
        val sourceService = HabitBackupService(
            repository = sourceRepo,
            clockMillisProvider = { 80_000L },
        )

        val exportedJson = sourceService.exportBackupJson()
        assertTrue(exportedJson.contains("\"endType\": \"sessions\""))
        assertTrue(exportedJson.contains("\"targetSessions\": 7"))
        assertTrue(exportedJson.contains("\"makeUpPendingCount\": 1"))
        assertTrue(exportedJson.contains("\"endType\": \"date\""))
        assertTrue(exportedJson.contains("\"endDateEpochDay\": $dec31EpochDay"))

        // Round-trip import preserves all temporary habit metadata losslessly
        val targetRepo = InMemoryHabitRepository()
        val targetService = HabitBackupService(repository = targetRepo)
        val importResult = targetService.importBackupJson(exportedJson)
        assertTrue(importResult is BackupImportResult.Success)

        val restoredById = targetRepo.getAllHabitsIncludingDeleted().associateBy { it.id }
        assertEquals(sessionHabit, restoredById["temp-sessions-backup"])
        assertEquals(dateHabit, restoredById["temp-date-backup"])

        // Legacy V0.9.1 backup with no temporary habit fields defaults cleanly to ONGOING
        val legacyJson = """
            {
              "schemaVersion": 1,
              "exportedAt": 55000,
              "themeMode": "dark",
              "habits": [
                {
                  "id": "legacy-ongoing-1",
                  "title": "Daily Walk",
                  "intervalValue": 1,
                  "intervalUnit": "DAYS",
                  "scheduledDays": [],
                  "scheduledTimes": [],
                  "completedCount": 10,
                  "updatedAt": 55000,
                  "isDeleted": false,
                  "isReminderEnabled": false
                }
              ],
              "completionLogs": []
            }
        """.trimIndent()
        val legacyImport = targetService.importBackupJson(legacyJson)
        assertTrue(legacyImport is BackupImportResult.Success)
        val legacyHabit = targetRepo.getAllHabitsIncludingDeleted().single()
        assertEquals(com.TeckFirst.TeckFirstHabitHelper.domain.HabitEndType.ONGOING, legacyHabit.endType)
        assertNull(legacyHabit.targetSessions)
        assertNull(legacyHabit.endDateEpochDay)
        assertEquals(0, legacyHabit.makeUpPendingCount)
    }
}
