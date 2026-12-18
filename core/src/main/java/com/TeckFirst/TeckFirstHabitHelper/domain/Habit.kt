package com.TeckFirst.TeckFirstHabitHelper.domain

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime

/**
 * Core, platform-independent domain representation of a tracked habit.
 *
 * Deliberately decoupled from Room annotations and Android APIs so domain logic remains
 * KMP-ready. Uses a UUID [id] and soft-delete [isDeleted] flag to support offline-first
 * Undo flows now and cross-device sync in later releases.
 *
 * @property id Stable unique identifier (UUID string) for the habit.
 * @property title User-visible habit name.
 * @property intervalValue Positive number of [intervalUnit] units between due cycles (used by `HOURS`/`DAYS`).
 * @property intervalUnit Cadence mode ([IntervalUnit.HOURS], [IntervalUnit.DAYS], [IntervalUnit.PRESCHEDULED], or [IntervalUnit.UNSCHEDULED]).
 * @property scheduledDays Active days of the week for [IntervalUnit.PRESCHEDULED] habits; empty for other modes.
 * @property scheduledTimes Local times of day for [IntervalUnit.PRESCHEDULED] habits; empty for other modes.
 * @property lastCompletedEpochDay Local calendar epoch day of the most recent completion; retained for
 *   unscheduled daily checks and backwards compatibility with pre-V0.4 rows.
 * @property lastCompletedTimestamp Exact UTC epoch millis when the habit was last completed, or `null` if never completed.
 * @property nextDueTimestamp Exact UTC epoch millis when the habit next becomes due, or `null` when unscheduled/unset.
 * @property completedCount Cumulative lifetime completion count preserved across cycle rollovers.
 * @property updatedAt Last modification timestamp in epoch millis, used for ordering and future sync conflict resolution.
 * @property isDeleted Soft-delete tombstone flag; deleted habits are hidden from active queries but kept for Undo/sync.
 * @property isReminderEnabled When `true`, local motivational reminders are scheduled for this habit's due cycles.
 * @property customReminderMessage Optional user-authored reminder text; falls back to encouraging default copy when null/blank.
 * @property endType Duration mode ([HabitEndType.ONGOING] by default, or temporary via [HabitEndType.SESSIONS] / [HabitEndType.DATE]).
 * @property targetSessions Target number of completions (`>= 1`) when [endType] is [HabitEndType.SESSIONS]; `null` otherwise.
 * @property endDateEpochDay Inclusive local calendar epoch day (`LocalDate.toEpochDays()`) when [endType] is [HabitEndType.DATE]; `null` otherwise.
 * @property makeUpPendingCount Number of missed temporary-habit occurrences the user opted to make up on another day before the habit ends.
 */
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
    val isReminderEnabled: Boolean = false,
    val customReminderMessage: String? = null,
    val endType: HabitEndType = HabitEndType.ONGOING,
    val targetSessions: Int? = null,
    val endDateEpochDay: Long? = null,
    val makeUpPendingCount: Int = 0,
) {
    /** `true` when this habit has a limited-time ending condition ([HabitEndType.SESSIONS] or [HabitEndType.DATE]). */
    val isTemporary: Boolean get() = endType != HabitEndType.ONGOING

    /**
     * Returns `true` if this habit's [lastCompletedEpochDay] matches [epochDay].
     * Primarily used for legacy daily-day checks; schedule-aware code should prefer [HabitScheduler.isCompletedForCurrentCycle].
     */
    fun isCompletedOn(epochDay: Long): Boolean = lastCompletedEpochDay == epochDay

    companion object {
        const val DEFAULT_TITLE = "Daily Walk"
        const val DEFAULT_INTERVAL_VALUE = 1
        const val DEFAULT_TARGET_SESSIONS = 7
        val DEFAULT_INTERVAL_UNIT = IntervalUnit.DAYS
        val DEFAULT_SCHEDULED_DAYS: Set<DayOfWeek> = DayOfWeek.entries.toSet()
        val DEFAULT_SCHEDULED_TIMES: List<LocalTime> = listOf(LocalTime(8, 0))
    }
}
