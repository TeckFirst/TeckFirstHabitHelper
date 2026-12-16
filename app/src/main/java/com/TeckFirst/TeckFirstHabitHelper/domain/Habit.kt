package com.TeckFirst.TeckFirstHabitHelper.domain

data class Habit(
    val id: String,
    val title: String = DEFAULT_TITLE,
    val intervalValue: Int = DEFAULT_INTERVAL_VALUE,
    val intervalUnit: IntervalUnit = DEFAULT_INTERVAL_UNIT,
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
    }
}
