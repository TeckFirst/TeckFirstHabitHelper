package com.TeckFirst.TeckFirstHabitHelper.data

import androidx.room3.ColumnTypeConverter
import com.TeckFirst.TeckFirstHabitHelper.domain.CompletionStatus
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitEndType
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime

/**
 * Room 3 column type converters bridging domain enums and `kotlinx.datetime` schedule collections
 * to deterministic, human-readable SQLite `TEXT` columns.
 */
class HabitTypeConverters {

    /** Serializes [IntervalUnit] using its enum name for stable SQLite storage. */
    @ColumnTypeConverter
    fun fromIntervalUnit(unit: IntervalUnit): String = unit.name

    /**
     * Deserializes a stored [IntervalUnit] name, falling back to [IntervalUnit.DAYS] if an
     * unrecognized value is encountered (e.g., after a downgrade) rather than crashing reads.
     */
    @ColumnTypeConverter
    fun toIntervalUnit(value: String): IntervalUnit =
        IntervalUnit.entries.firstOrNull { it.name == value } ?: IntervalUnit.DAYS

    /** Serializes [CompletionStatus] using its enum name for stable SQLite storage. */
    @ColumnTypeConverter
    fun fromCompletionStatus(status: CompletionStatus): String = status.name

    /**
     * Deserializes a stored [CompletionStatus] name, falling back to [CompletionStatus.COMPLETED_ON_TIME]
     * if an unrecognized value is encountered.
     */
    @ColumnTypeConverter
    fun toCompletionStatus(value: String): CompletionStatus =
        CompletionStatus.entries.firstOrNull { it.name == value } ?: CompletionStatus.COMPLETED_ON_TIME

    /** Serializes [HabitEndType] using its lowercase [HabitEndType.storageKey] (`"ongoing"`, `"sessions"`, `"date"`). */
    @ColumnTypeConverter
    fun fromHabitEndType(endType: HabitEndType): String = endType.storageKey

    /** Deserializes a stored [HabitEndType] value, defaulting safely to [HabitEndType.ONGOING]. */
    @ColumnTypeConverter
    fun toHabitEndType(value: String): HabitEndType = HabitEndType.fromStorageKey(value)

    /**
     * Serializes a set of [DayOfWeek] values in canonical Monday..Sunday order (e.g., `"MONDAY,WEDNESDAY,FRIDAY"`).
     * Returns `""` when empty to align with `MIGRATION_2_3`'s default value.
     */
    @ColumnTypeConverter
    fun fromDayOfWeekSet(days: Set<DayOfWeek>): String {
        if (days.isEmpty()) return ""
        return DayOfWeek.entries
            .filter { it in days }
            .joinToString(separator = ",") { it.name }
    }

    /**
     * Parses a comma-separated list of [DayOfWeek] names into a [LinkedHashSet], silently skipping
     * blank or unknown tokens for forward compatibility.
     */
    @ColumnTypeConverter
    fun toDayOfWeekSet(value: String): Set<DayOfWeek> {
        if (value.isBlank()) return emptySet()
        return value
            .split(",")
            .mapNotNull { token ->
                val trimmed = token.trim()
                DayOfWeek.entries.firstOrNull { it.name == trimmed }
            }
            .toCollection(LinkedHashSet())
    }

    /**
     * Serializes [LocalTime] entries as deduplicated, chronologically sorted 24-hour `HH:mm` CSV
     * (e.g., `"08:00,20:30"`). Returns `""` when empty to match `MIGRATION_2_3`.
     */
    @ColumnTypeConverter
    fun fromLocalTimeList(times: List<LocalTime>): String {
        if (times.isEmpty()) return ""
        return times
            .distinct()
            .sorted()
            .joinToString(separator = ",") { time ->
                val hour = time.hour.toString().padStart(2, '0')
                val minute = time.minute.toString().padStart(2, '0')
                "$hour:$minute"
            }
    }

    /**
     * Parses a comma-separated list of ISO `LocalTime` tokens (`HH:mm`), ignoring malformed entries
     * and returning a deduplicated, chronologically sorted list.
     */
    @ColumnTypeConverter
    fun toLocalTimeList(value: String): List<LocalTime> {
        if (value.isBlank()) return emptyList()
        return value
            .split(",")
            .mapNotNull { token ->
                val trimmed = token.trim()
                if (trimmed.isEmpty()) null else runCatching { LocalTime.parse(trimmed) }.getOrNull()
            }
            .distinct()
            .sorted()
    }
}
