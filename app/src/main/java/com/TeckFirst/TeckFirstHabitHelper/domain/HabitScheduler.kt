package com.TeckFirst.TeckFirstHabitHelper.domain

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.hours
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

@OptIn(ExperimentalTime::class)
object HabitScheduler {

    private const val MILLIS_PER_MINUTE = 60_000L
    private const val MILLIS_PER_HOUR = 3_600_000L

    private val WEEKDAYS = setOf(
        DayOfWeek.MONDAY,
        DayOfWeek.TUESDAY,
        DayOfWeek.WEDNESDAY,
        DayOfWeek.THURSDAY,
        DayOfWeek.FRIDAY,
    )
    private val WEEKENDS = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

    fun epochDayFor(timestampMillis: Long, timeZone: TimeZone): Long =
        Instant.fromEpochMilliseconds(timestampMillis)
            .toLocalDateTime(timeZone)
            .date
            .toEpochDays()

    fun calculateNextDueOnCreate(
        nowMillis: Long,
        intervalUnit: IntervalUnit,
        scheduledDays: Set<DayOfWeek> = emptySet(),
        scheduledTimes: List<LocalTime> = emptyList(),
        timeZone: TimeZone = TimeZone.UTC,
    ): Long? = when (intervalUnit) {
        IntervalUnit.HOURS, IntervalUnit.DAYS -> nowMillis
        IntervalUnit.PRESCHEDULED -> findNextScheduledSlot(
            referenceMillis = nowMillis,
            includeExactMatch = true,
            scheduledDays = scheduledDays,
            scheduledTimes = scheduledTimes,
            timeZone = timeZone,
        )

        IntervalUnit.UNSCHEDULED -> null
    }

    fun calculateNextDueAfterCompletion(
        completedAtMillis: Long,
        intervalValue: Int,
        intervalUnit: IntervalUnit,
        timeZone: TimeZone,
        scheduledDays: Set<DayOfWeek> = emptySet(),
        scheduledTimes: List<LocalTime> = emptyList(),
        currentDueTimestamp: Long? = null,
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

            IntervalUnit.PRESCHEDULED -> {
                val anchorMillis = maxOf(completedAtMillis, currentDueTimestamp ?: completedAtMillis)
                findNextScheduledSlot(
                    referenceMillis = anchorMillis,
                    includeExactMatch = false,
                    scheduledDays = scheduledDays,
                    scheduledTimes = scheduledTimes,
                    timeZone = timeZone,
                )
            }

            IntervalUnit.UNSCHEDULED -> null
        }
    }

    fun findNextScheduledSlot(
        referenceMillis: Long,
        includeExactMatch: Boolean,
        scheduledDays: Set<DayOfWeek>,
        scheduledTimes: List<LocalTime>,
        timeZone: TimeZone,
    ): Long? {
        if (scheduledDays.isEmpty() || scheduledTimes.isEmpty()) return null
        val sortedTimes = scheduledTimes.distinct().sorted()
        val startDate = Instant.fromEpochMilliseconds(referenceMillis).toLocalDateTime(timeZone).date

        for (dayOffset in 0..7) {
            val candidateDate = startDate.plus(dayOffset, DateTimeUnit.DAY)
            if (candidateDate.dayOfWeek !in scheduledDays) continue

            for (time in sortedTimes) {
                val slotMillis = LocalDateTime(candidateDate, time)
                    .toInstant(timeZone)
                    .toEpochMilliseconds()
                val matches = if (includeExactMatch) {
                    slotMillis >= referenceMillis
                } else {
                    slotMillis > referenceMillis
                }
                if (matches) return slotMillis
            }
        }
        return null
    }

    fun resolveEffectiveNextDueTimestamp(
        habit: Habit,
        timeZone: TimeZone,
    ): Long? {
        if (habit.intervalUnit == IntervalUnit.UNSCHEDULED) return null
        habit.nextDueTimestamp?.let { return it }

        if (habit.lastCompletedTimestamp != null) {
            return calculateNextDueAfterCompletion(
                completedAtMillis = habit.lastCompletedTimestamp,
                intervalValue = habit.intervalValue,
                intervalUnit = habit.intervalUnit,
                timeZone = timeZone,
                scheduledDays = habit.scheduledDays,
                scheduledTimes = habit.scheduledTimes,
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

        if (habit.intervalUnit == IntervalUnit.PRESCHEDULED) {
            val effectiveNextDue = resolveEffectiveNextDueTimestamp(habit, timeZone)
                ?: findNextScheduledSlot(
                    referenceMillis = nowMillis,
                    includeExactMatch = true,
                    scheduledDays = habit.scheduledDays,
                    scheduledTimes = habit.scheduledTimes,
                    timeZone = timeZone,
                )
                ?: return "Unscheduled"

            if (nowMillis >= effectiveNextDue) return "Due now"

            val nowDate = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(timeZone).date
            val dueDateTime = Instant.fromEpochMilliseconds(effectiveNextDue).toLocalDateTime(timeZone)
            val formattedTime = formatLocalTime(dueDateTime.time)

            return if (dueDateTime.date == nowDate) {
                "Due at $formattedTime"
            } else {
                "Next: ${dueDateTime.date.dayOfWeek.shortName()} at $formattedTime"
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

    fun formatIntervalLabel(
        intervalValue: Int,
        intervalUnit: IntervalUnit,
        scheduledDays: Set<DayOfWeek> = emptySet(),
        scheduledTimes: List<LocalTime> = emptyList(),
    ): String {
        val safeValue = intervalValue.coerceAtLeast(1)
        return when (intervalUnit) {
            IntervalUnit.DAYS -> if (safeValue == 1) "Daily" else "Every $safeValue days"
            IntervalUnit.HOURS -> if (safeValue == 1) "Every 1 hour" else "Every $safeValue hours"
            IntervalUnit.PRESCHEDULED -> formatPrescheduledLabel(scheduledDays, scheduledTimes)
            IntervalUnit.UNSCHEDULED -> "Unscheduled"
        }
    }

    fun formatLocalTime(time: LocalTime): String {
        val hour12 = when {
            time.hour == 0 -> 12
            time.hour > 12 -> time.hour - 12
            else -> time.hour
        }
        val minutePadded = time.minute.toString().padStart(2, '0')
        val period = if (time.hour < 12) "AM" else "PM"
        return "$hour12:$minutePadded $period"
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

    private fun formatPrescheduledLabel(
        scheduledDays: Set<DayOfWeek>,
        scheduledTimes: List<LocalTime>,
    ): String {
        val daysSummary = when {
            scheduledDays.size == DayOfWeek.entries.size -> "Daily"
            scheduledDays == WEEKDAYS -> "Weekdays"
            scheduledDays == WEEKENDS -> "Weekends"
            scheduledDays.isEmpty() -> "No days"
            else -> DayOfWeek.entries
                .filter { it in scheduledDays }
                .joinToString(", ") { it.shortName() }
        }
        val timesSummary = scheduledTimes
            .distinct()
            .sorted()
            .joinToString(", ") { formatLocalTime(it) }

        return if (timesSummary.isEmpty()) {
            daysSummary
        } else {
            "$daysSummary • $timesSummary"
        }
    }

    private fun DayOfWeek.displayName(): String = when (this) {
        DayOfWeek.MONDAY -> "Monday"
        DayOfWeek.TUESDAY -> "Tuesday"
        DayOfWeek.WEDNESDAY -> "Wednesday"
        DayOfWeek.THURSDAY -> "Thursday"
        DayOfWeek.FRIDAY -> "Friday"
        DayOfWeek.SATURDAY -> "Saturday"
        DayOfWeek.SUNDAY -> "Sunday"
    }

    private fun DayOfWeek.shortName(): String = when (this) {
        DayOfWeek.MONDAY -> "Mon"
        DayOfWeek.TUESDAY -> "Tue"
        DayOfWeek.WEDNESDAY -> "Wed"
        DayOfWeek.THURSDAY -> "Thu"
        DayOfWeek.FRIDAY -> "Fri"
        DayOfWeek.SATURDAY -> "Sat"
        DayOfWeek.SUNDAY -> "Sun"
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
