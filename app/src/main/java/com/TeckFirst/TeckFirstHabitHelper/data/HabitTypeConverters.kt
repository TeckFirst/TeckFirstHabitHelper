package com.TeckFirst.TeckFirstHabitHelper.data

import androidx.room.TypeConverter
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime

class HabitTypeConverters {

    @TypeConverter
    fun fromIntervalUnit(unit: IntervalUnit): String = unit.name

    @TypeConverter
    fun toIntervalUnit(value: String): IntervalUnit =
        IntervalUnit.entries.firstOrNull { it.name == value } ?: IntervalUnit.DAYS

    @TypeConverter
    fun fromDayOfWeekSet(days: Set<DayOfWeek>): String {
        if (days.isEmpty()) return ""
        return DayOfWeek.entries
            .filter { it in days }
            .joinToString(separator = ",") { it.name }
    }

    @TypeConverter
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

    @TypeConverter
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

    @TypeConverter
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
