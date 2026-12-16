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

@OptIn(ExperimentalTime::class)
object HabitScheduler {

    private const val MILLIS_PER_MINUTE = 60_000L
    private const val MILLIS_PER_HOUR = 3_600_000L

    fun epochDayFor(timestampMillis: Long, timeZone: TimeZone): Long =
        Instant.fromEpochMilliseconds(timestampMillis)
            .toLocalDateTime(timeZone)
            .date
            .toEpochDays()

    fun calculateNextDueOnCreate(
        nowMillis: Long,
        intervalUnit: IntervalUnit,
    ): Long? = when (intervalUnit) {
        IntervalUnit.HOURS, IntervalUnit.DAYS -> nowMillis
        IntervalUnit.UNSCHEDULED -> null
    }

    fun calculateNextDueAfterCompletion(
        completedAtMillis: Long,
        intervalValue: Int,
        intervalUnit: IntervalUnit,
        timeZone: TimeZone,
    ): Long? {
        val safeInterval = intervalValue.coerceAtLeast(1)
        val completedInstant = Instant.fromEpochMilliseconds(completedAtMillis)
        return when (intervalUnit) {
            IntervalUnit.HOURS -> {
                (completedInstant + safeInterval.hours).toEpochMilliseconds()
            }

            IntervalUnit.DAYS -> {
                val completedDate = completedInstant.toLocalDateTime(timeZone).date
                val nextDueDate = completedDate.plus(safeInterval, DateTimeUnit.DAY)
                nextDueDate.atStartOfDayIn(timeZone).toEpochMilliseconds()
            }

            IntervalUnit.UNSCHEDULED -> null
        }
    }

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
            val remainingMinutes = ((remainingMillis + MILLIS_PER_MINUTE - 1L) / MILLIS_PER_MINUTE)
                .coerceAtLeast(1L)
            return if (remainingMinutes == 1L) {
                "Due in 1 minute"
            } else {
                "Due in $remainingMinutes minutes"
            }
        }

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

        return if (daysUntilDue in 1..6) {
            "Next due ${dueDate.dayOfWeek.displayName()}"
        } else {
            "Next due ${dueDate.month.shortName()} ${dueDate.day}"
        }
    }

    fun formatIntervalLabel(intervalValue: Int, intervalUnit: IntervalUnit): String {
        val safeValue = intervalValue.coerceAtLeast(1)
        return when (intervalUnit) {
            IntervalUnit.DAYS -> if (safeValue == 1) "Daily" else "Every $safeValue days"
            IntervalUnit.HOURS -> if (safeValue == 1) "Every 1 hour" else "Every $safeValue hours"
            IntervalUnit.UNSCHEDULED -> "Unscheduled"
        }
    }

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
