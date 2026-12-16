package com.TeckFirst.TeckFirstHabitHelper.domain

/**
 * Core, platform-independent domain representation of a tracked habit.
 *
 * Deliberately decoupled from Room annotations and Android APIs so domain logic
 * remains KMP-ready. Uses a UUID [id] and soft-delete [isDeleted] flag to support
 * offline-first Undo flows now and cross-device sync in later releases.
 *
 * @property id Stable unique identifier (UUID string) for the habit.
 * @property title User-visible habit name.
 * @property intervalValue Positive number of [intervalUnit] units between due cycles.
 * @property intervalUnit Cadence unit ([IntervalUnit.HOURS], [IntervalUnit.DAYS], or [IntervalUnit.UNSCHEDULED]).
 * @property lastCompletedEpochDay Local calendar epoch day of the most recent completion; retained for
 *   unscheduled daily checks and backwards compatibility with pre-V0.4 rows.
 * @property lastCompletedTimestamp Exact UTC epoch millis when the habit was last completed, or `null` if never completed.
 * @property nextDueTimestamp Exact UTC epoch millis when the habit next becomes due, or `null` when unscheduled/unset.
 * @property completedCount Cumulative lifetime completion count preserved across cycle rollovers.
 * @property updatedAt Last modification timestamp in epoch millis, used for ordering and future sync conflict resolution.
 * @property isDeleted Soft-delete tombstone flag; deleted habits are hidden from active queries but kept for Undo/sync.
 */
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
    /**
     * Returns `true` if this habit's [lastCompletedEpochDay] matches [epochDay].
     * Primarily used for legacy daily-day checks; interval-aware code should prefer [HabitScheduler.isCompletedForCurrentCycle].
     */
    fun isCompletedOn(epochDay: Long): Boolean = lastCompletedEpochDay == epochDay

    companion object {
        const val DEFAULT_TITLE = "Daily Walk"
        const val DEFAULT_INTERVAL_VALUE = 1
        val DEFAULT_INTERVAL_UNIT = IntervalUnit.DAYS
    }
}
