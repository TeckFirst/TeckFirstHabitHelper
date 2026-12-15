package com.TeckFirst.TeckFirstHabitHelper.domain

data class Habit(
    val id: String,
    val title: String = DEFAULT_TITLE,
    val lastCompletedEpochDay: Long? = null,
    val completedCount: Int = 0,
    val updatedAt: Long = 0L,
    val isDeleted: Boolean = false,
) {
    fun isCompletedOn(epochDay: Long): Boolean = lastCompletedEpochDay == epochDay

    companion object {
        const val DEFAULT_TITLE = "Daily Walk"
    }
}

fun List<Habit>.sortedForDay(todayEpochDay: Long): List<Habit> =
    filterNot { it.isDeleted }
        .sortedWith(
            compareBy<Habit> { it.isCompletedOn(todayEpochDay) }
                .thenBy { it.title.lowercase() }
                .thenBy { it.id },
        )
