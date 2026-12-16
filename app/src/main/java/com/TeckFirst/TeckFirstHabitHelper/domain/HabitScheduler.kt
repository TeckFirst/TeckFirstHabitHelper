package com.TeckFirst.TeckFirstHabitHelper.domain

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.hours
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * Pure Kotlin scheduling and due-status engine built on `kotlinx.datetime`.
 *
 * Centralizes all cycle rollover math, effective due-time resolution, user-facing badge
 * formatting, and deterministic list sorting so both ViewModels and unit tests evaluate
 * time consistently across time zones and daylight-saving transitions.
 */
@OptIn(ExperimentalTime::class)
object HabitScheduler {

    private const val MILLIS_PER_MINUTE = 60_000L
    private const val MILLIS_PER_HOUR = 3_600_000L

    /**
     * Converts UTC [timestampMillis] into the local calendar epoch day in [timeZone].
     */
    fun epochDayFor(timestampMillis: Long, timeZone: TimeZone): Long =
        Instant.fromEpochMilliseconds(timestampMillis)
            .toLocalDateTime(timeZone)
            .date
            .toEpochDays()

    /**
     * Computes the initial `nextDueTimestamp` when a habit is first created.
     *
     * Scheduled habits (`HOURS` and `DAYS`) start immediately due at [nowMillis];
     * [IntervalUnit.UNSCHEDULED] habits have no due timestamp (`null`).
     */
    fun calculateNextDueOnCreate(
        nowMillis: Long,
        intervalUnit: IntervalUnit,
    ): Long? = when (intervalUnit) {
        IntervalUnit.HOURS, IntervalUnit.DAYS -> nowMillis
        IntervalUnit.UNSCHEDULED -> null
    }

    /**
     * Calculates the next UTC due timestamp after completing a habit at [completedAtMillis].
     *
     * - [IntervalUnit.HOURS]: adds `max(1, intervalValue)` exact hours to the completion instant.
     * - [IntervalUnit.DAYS]: advances `max(1, intervalValue)` local calendar days and aligns to
     *   local start-of-day (midnight) in [timeZone], avoiding drift from late-day completions.
     * - [IntervalUnit.UNSCHEDULED]: returns `null`.
     */
    fun calculateNextDueAfterCompletion(
        completedAtMillis: Long,
        intervalValue: Int,
        intervalUnit: IntervalUnit,
        timeZone: TimeZone,
    ): Long? {
        // Guard against invalid non-positive intervals so a habit never loops with a 0 or negative cadence.
        val safeInterval = intervalValue.coerceAtLeast(1)
        val completedInstant = Instant.fromEpochMilliseconds(completedAtMillis)
        return when (intervalUnit) {
            IntervalUnit.HOURS -> {
                (completedInstant + safeInterval.hours).toEpochMilliseconds()
            }

            IntervalUnit.DAYS -> {
                // Anchor day-based intervals to local midnight so completing at 11 PM still resets at 12 AM.
                val completedDate = completedInstant.toLocalDateTime(timeZone).date
                val nextDueDate = completedDate.plus(safeInterval, DateTimeUnit.DAY)
                nextDueDate.atStartOfDayIn(timeZone).toEpochMilliseconds()
            }

            IntervalUnit.UNSCHEDULED -> null
        }
    }

    /**
     * Resolves the effective next-due timestamp for [habit] in [timeZone].
     *
     * Precedence:
     * 1. Returns `null` immediately for [IntervalUnit.UNSCHEDULED] habits.
     * 2. Uses persisted [Habit.nextDueTimestamp] when present.
     * 3. Recomputes from [Habit.lastCompletedTimestamp] if `nextDueTimestamp` is missing.
     * 4. Falls back to legacy V0.3 [Habit.lastCompletedEpochDay] for `DAYS` habits migrated
     *    before V0.4 timestamp columns existed.
     */
    fun resolveEffectiveNextDueTimestamp(
        habit: Habit,
        timeZone: TimeZone,
    ): Long? {
        if (habit.intervalUnit == IntervalUnit.UNSCHEDULED) return null
        if (habit.nextDueTimestamp != null) return habit.nextDueTimestamp

        if (habit.lastCompletedTimestamp != null) {
            return calculateNextDueAfterCompletion(
                completedAtMillis = habit.lastCompletedTimestamp,
                intervalValue = habit.intervalValue,
                intervalUnit = habit.intervalUnit,
                timeZone = timeZone,
            )
        }

        // Backwards compatibility for habits migrated from V0.3 (only lastCompletedEpochDay populated)
        val legacyEpochDay = habit.lastCompletedEpochDay
        if (legacyEpochDay != null && habit.intervalUnit == IntervalUnit.DAYS) {
            val completedDate = LocalDate.fromEpochDays(legacyEpochDay)
            val nextDueDate = completedDate.plus(habit.intervalValue.coerceAtLeast(1), DateTimeUnit.DAY)
            return nextDueDate.atStartOfDayIn(timeZone).toEpochMilliseconds()
        }

        return null
    }

    /**
     * Determines whether [habit] counts as completed for the active cycle at [nowMillis] in [timeZone].
     *
     * Unscheduled habits stay completed only for the current local calendar day. Scheduled habits
     * remain completed strictly while `nowMillis < effectiveNextDue`, flipping back to due as soon
     * as the clock reaches or passes the next-due boundary.
     */
    fun isCompletedForCurrentCycle(
        habit: Habit,
        nowMillis: Long,
        timeZone: TimeZone,
    ): Boolean {
        if (habit.intervalUnit == IntervalUnit.UNSCHEDULED) {
            val todayEpochDay = epochDayFor(nowMillis, timeZone)
            return habit.lastCompletedEpochDay == todayEpochDay
        }
        val hasBeenCompleted = habit.lastCompletedTimestamp != null || habit.lastCompletedEpochDay != null
        if (!hasBeenCompleted) return false

        val effectiveNextDue = resolveEffectiveNextDueTimestamp(habit, timeZone) ?: return false
        return nowMillis < effectiveNextDue
    }

    /**
     * Formats a concise human-readable status label for [habit] at [nowMillis] in [timeZone].
     *
     * Examples: `"Due now"`, `"Due in 45 minutes"`, `"Due in 7 hours"`,
     * `"Next due Thursday"`, `"Next due May 10"`, `"Completed today"`, or `"Unscheduled"`.
     */
    fun formatDueStatusBadge(
        habit: Habit,
        nowMillis: Long,
        timeZone: TimeZone,
    ): String {
        if (habit.intervalUnit == IntervalUnit.UNSCHEDULED) {
            return if (isCompletedForCurrentCycle(habit, nowMillis, timeZone)) {
                "Completed today"
            } else {
                "Unscheduled"
            }
        }

        if (!isCompletedForCurrentCycle(habit, nowMillis, timeZone)) {
            return "Due now"
        }

        val effectiveNextDue = resolveEffectiveNextDueTimestamp(habit, timeZone) ?: return "Due now"
        val remainingMillis = effectiveNextDue - nowMillis
        if (remainingMillis <= 0L) return "Due now"

        if (remainingMillis < MILLIS_PER_HOUR) {
            // Ceiling division avoids displaying "Due in 0 minutes" when seconds still remain.
            val remainingMinutes = ((remainingMillis + MILLIS_PER_MINUTE - 1L) / MILLIS_PER_MINUTE)
                .coerceAtLeast(1L)
            return if (remainingMinutes == 1L) {
                "Due in 1 minute"
            } else {
                "Due in $remainingMinutes minutes"
            }
        }

        // Ceiling division keeps countdowns conservative (e.g., 1h 15m displays as "Due in 2 hours").
        val remainingHours = (remainingMillis + MILLIS_PER_HOUR - 1L) / MILLIS_PER_HOUR
        if (remainingHours < 24L) {
            return if (remainingHours == 1L) {
                "Due in 1 hour"
            } else {
                "Due in $remainingHours hours"
            }
        }

        val nowDate = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(timeZone).date
        val dueDate = Instant.fromEpochMilliseconds(effectiveNextDue).toLocalDateTime(timeZone).date
        val daysUntilDue = nowDate.daysUntil(dueDate)

        // Show weekday names within the upcoming week; switch to month + day beyond 6 days to prevent ambiguity.
        return if (daysUntilDue in 1..6) {
            "Next due ${dueDate.dayOfWeek.displayName()}"
        } else {
            "Next due ${dueDate.month.shortName()} ${dueDate.day}"
        }
    }

    /**
     * Formats a habit's cadence into a UI label (e.g., `"Daily"`, `"Every 3 days"`, `"Every 7 hours"`).
     * Clamps non-positive [intervalValue] inputs to `1`.
     */
    fun formatIntervalLabel(intervalValue: Int, intervalUnit: IntervalUnit): String {
        val safeValue = intervalValue.coerceAtLeast(1)
        return when (intervalUnit) {
            IntervalUnit.DAYS -> if (safeValue == 1) "Daily" else "Every $safeValue days"
            IntervalUnit.HOURS -> if (safeValue == 1) "Every 1 hour" else "Every $safeValue hours"
            IntervalUnit.UNSCHEDULED -> "Unscheduled"
        }
    }

    /**
     * Filters out soft-deleted habits and sorts remaining items deterministically for display:
     * due habits first, then completed habits, breaking ties alphabetically by lowercase title and then [Habit.id].
     */
    fun sortedForTime(
        habits: List<Habit>,
        nowMillis: Long,
        timeZone: TimeZone,
    ): List<Habit> =
        habits
            .filterNot { it.isDeleted }
            .sortedWith(
                compareBy<Habit> { isCompletedForCurrentCycle(it, nowMillis, timeZone) }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.id },
            )

    private fun DayOfWeek.displayName(): String = when (this) {
        DayOfWeek.MONDAY -> "Monday"
        DayOfWeek.TUESDAY -> "Tuesday"
        DayOfWeek.WEDNESDAY -> "Wednesday"
        DayOfWeek.THURSDAY -> "Thursday"
        DayOfWeek.FRIDAY -> "Friday"
        DayOfWeek.SATURDAY -> "Saturday"
        DayOfWeek.SUNDAY -> "Sunday"
    }

    private fun Month.shortName(): String = when (this) {
        Month.JANUARY -> "Jan"
        Month.FEBRUARY -> "Feb"
        Month.MARCH -> "Mar"
        Month.APRIL -> "Apr"
        Month.MAY -> "May"
        Month.JUNE -> "Jun"
        Month.JULY -> "Jul"
        Month.AUGUST -> "Aug"
        Month.SEPTEMBER -> "Sep"
        Month.OCTOBER -> "Oct"
        Month.NOVEMBER -> "Nov"
        Month.DECEMBER -> "Dec"
    }
}
