package com.TeckFirst.TeckFirstHabitHelper.data

import androidx.room.TypeConverter
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit

/**
 * Room type converters bridging domain enums to stable SQLite text values.
 */
class HabitTypeConverters {

    /** Serializes [IntervalUnit] using its enum name so stored values remain human-readable in SQLite. */
    @TypeConverter
    fun fromIntervalUnit(unit: IntervalUnit): String = unit.name

    /**
     * Deserializes a stored [IntervalUnit] name.
     * Falls back to [IntervalUnit.DAYS] if an unrecognized value is encountered (e.g., after a downgrade)
     * rather than crashing database reads.
     */
    @TypeConverter
    fun toIntervalUnit(value: String): IntervalUnit =
        IntervalUnit.entries.firstOrNull { it.name == value } ?: IntervalUnit.DAYS
}
