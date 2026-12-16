package com.TeckFirst.TeckFirstHabitHelper.domain

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime

data class Habit(
    val id: String,
    val title: String = DEFAULT_TITLE,
    val intervalValue: Int = DEFAULT_INTERVAL_VALUE,
    val intervalUnit: IntervalUnit = DEFAULT_INTERVAL_UNIT,
    val scheduledDays: Set<DayOfWeek> = emptySet(),
    val scheduledTimes: List<LocalTime> = emptyList(),
    val lastCompletedEpochDay: Long? = null,
    val lastCompletedTimestamp: Long? = null,
    val nextDueTimestamp: Long? = null,
    val completedCount: Int = 0,
    val updatedAt: Long = 0L,
    val isDeleted: Boolean = false,
) {
    fun isCompletedOn(epochDay: Long): Boolean = lastCompletedEpochDay == epochDay

    companion object {
        const val DEFAULT_TITLE = "Daily Walk"
        const val DEFAULT_INTERVAL_VALUE = 1
        val DEFAULT_INTERVAL_UNIT = IntervalUnit.DAYS
        val DEFAULT_SCHEDULED_DAYS: Set<DayOfWeek> = DayOfWeek.entries.toSet()
        val DEFAULT_SCHEDULED_TIMES: List<LocalTime> = listOf(LocalTime(8, 0))
    }
}
