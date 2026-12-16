package com.TeckFirst.TeckFirstHabitHelper.data

import androidx.room.TypeConverter
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit

class HabitTypeConverters {

    @TypeConverter
    fun fromIntervalUnit(unit: IntervalUnit): String = unit.name

    @TypeConverter
    fun toIntervalUnit(value: String): IntervalUnit =
        IntervalUnit.entries.firstOrNull { it.name == value } ?: IntervalUnit.DAYS
}
