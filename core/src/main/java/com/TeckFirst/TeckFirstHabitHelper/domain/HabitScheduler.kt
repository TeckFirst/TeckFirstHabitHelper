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

/**
 * Pure Kotlin scheduling and due-status engine built on `kotlinx.datetime`.
 *
 * Centralizes repeating interval rollovers (`HOURS`, `DAYS`), prescheduled weekday/time-slot
 * resolution (`PRESCHEDULED`), legacy V0.3 epoch-day fallbacks, user-facing badge formatting,
 * and deterministic list sorting so ViewModels and unit tests evaluate time consistently across
 * time zones and midnight/weekend boundaries.
 */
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

    /**
     * Converts UTC [timestampMillis] into the local calendar epoch day in [timeZone].
     */
    fun epochDayFor(timestampMillis: Long, timeZone: TimeZone): Long =
        Instant.fromEpochMilliseconds(timestampMillis)
            .toLocalDateTime(timeZone)
            .date
            .toEpochDays()

    /**
     * Computes the initial `nextDueTimestamp` when a habit is created at [nowMillis].
     *
     * - [IntervalUnit.HOURS] / [IntervalUnit.DAYS]: immediately due at [nowMillis].
     * - [IntervalUnit.PRESCHEDULED]: earliest scheduled slot at or after [nowMillis] in [timeZone],
     *   or `null` if [scheduledDays] or [scheduledTimes] is empty.
     * - [IntervalUnit.UNSCHEDULED]: `null`.
     */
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

    /**
     * Calculates the next UTC due timestamp after completing a habit at [completedAtMillis].
     *
     * - [IntervalUnit.HOURS]: adds `max(1, intervalValue)` exact hours to [completedAtMillis].
     * - [IntervalUnit.DAYS]: advances `max(1, intervalValue)` local calendar days and aligns to
     *   local start-of-day (midnight) in [timeZone] so late-evening completions still reset at midnight.
     * - [IntervalUnit.PRESCHEDULED]: advances to the next slot strictly after
     *   `max(completedAtMillis, currentDueTimestamp)`, so completing early advances past the
     *   upcoming slot while completing late skips any elapsed past slots.
     * - [IntervalUnit.UNSCHEDULED]: returns `null`.
     */
    fun calculateNextDueAfterCompletion(
        completedAtMillis: Long,
        intervalValue: Int,
        intervalUnit: IntervalUnit,
        timeZone: TimeZone,
        scheduledDays: Set<DayOfWeek> = emptySet(),
        scheduledTimes: List<LocalTime> = emptyList(),
        currentDueTimestamp: Long? = null,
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

            IntervalUnit.PRESCHEDULED -> {
                // Taking maxOf avoids re-targeting the same slot on early completion and skips missed slots on late completion.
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

    /**
     * Finds the earliest UTC epoch-millisecond slot matching [scheduledDays] and [scheduledTimes]
     * in [timeZone] relative to [referenceMillis].
     *
     * @param referenceMillis Anchor instant in UTC epoch millis.
     * @param includeExactMatch If `true`, a slot equal to [referenceMillis] qualifies (`>=`);
     *   if `false`, only strictly future slots qualify (`>`).
     * @param scheduledDays Allowed weekdays; returns `null` if empty.
     * @param scheduledTimes Candidate local times of day; deduplicated and sorted chronologically.
     * @param timeZone Local timezone used to project dates and times onto UTC instants.
     * @return The next slot timestamp in UTC epoch millis, or `null` if no schedule is configured.
     */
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

        // Scan 0..7 (8 days inclusive) so a single-day weekly schedule wraps cleanly to the same weekday next week.
        for (dayOffset in 0..7) {
            val candidateDate = startDate.plus(dayOffset, DateTimeUnit.DAY)
            if (candidateDate.dayOfWeek !in scheduledDays) continue

            // Resolve and sort candidate instants chronologically for this date so DST spring-forward
            // gaps (where a nonexistent time like 02:30 shifts after 03:00) still pick the earliest instant.
            val earliestMatchingSlot = sortedTimes
                .map { time ->
                    LocalDateTime(candidateDate, time)
                        .toInstant(timeZone)
                        .toEpochMilliseconds()
                }
                .filter { slotMillis ->
                    if (includeExactMatch) slotMillis >= referenceMillis else slotMillis > referenceMillis
                }
                .minOrNull()

            if (earliestMatchingSlot != null) return earliestMatchingSlot
        }
        return null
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

    /**
     * Determines whether [habit] counts as completed for the active cycle at [nowMillis] in [timeZone].
     *
     * Unscheduled habits stay completed only for the current local calendar day. Scheduled and
     * prescheduled habits remain completed strictly while `nowMillis < effectiveNextDue`, flipping
     * back to due as soon as the clock reaches or passes the next-due boundary.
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
        if (nowMillis >= effectiveNextDue) return false

        // For HOURS/DAYS, ensure the last completion's own cycle has not already elapsed
        // (e.g., after a guilt-free bounce-back reset forward without completing).
        val lastCompleted = habit.lastCompletedTimestamp
        if (lastCompleted != null && (habit.intervalUnit == IntervalUnit.HOURS || habit.intervalUnit == IntervalUnit.DAYS)) {
            val expectedDueFromCompletion = calculateNextDueAfterCompletion(
                completedAtMillis = lastCompleted,
                intervalValue = habit.intervalValue,
                intervalUnit = habit.intervalUnit,
                timeZone = timeZone,
            )
            if (expectedDueFromCompletion != null && nowMillis >= expectedDueFromCompletion) {
                return false
            }
        }
        return true
    }

    /**
     * Returns `true` when [habit] is a temporary habit that has met its ending condition at
     * [nowMillis] in [timeZone]:
     * - [HabitEndType.ONGOING]: always `false`.
     * - [HabitEndType.SESSIONS]: `completedCount >= max(1, targetSessions)`.
     * - [HabitEndType.DATE]: strictly past `endDateEpochDay` (`todayEpochDay > endDateEpochDay`),
     *   so the habit remains active through the end date inclusively.
     */
    fun isTemporaryHabitFinished(
        habit: Habit,
        nowMillis: Long,
        timeZone: TimeZone,
    ): Boolean {
        if (habit.isDeleted) return false
        return when (habit.endType) {
            HabitEndType.ONGOING -> false
            HabitEndType.SESSIONS -> {
                val target = habit.targetSessions ?: return false
                habit.completedCount >= target.coerceAtLeast(1)
            }

            HabitEndType.DATE -> {
                val endEpochDay = habit.endDateEpochDay ?: return false
                epochDayFor(nowMillis, timeZone) > endEpochDay
            }
        }
    }

    /**
     * Formats clear progress or deadline text for temporary habits (e.g., `"3 of 7 sessions"`,
     * `"Ends Dec 31, 2026"`, `"Ends today (Dec 31, 2026)"`, or `"Ended Dec 31, 2026"`).
     * Returns `null` for ongoing habits.
     */
    fun formatTemporaryProgressLabel(
        habit: Habit,
        nowMillis: Long,
        timeZone: TimeZone,
    ): String? = when (habit.endType) {
        HabitEndType.ONGOING -> null
        HabitEndType.SESSIONS -> {
            val target = habit.targetSessions?.coerceAtLeast(1) ?: return null
            val noun = if (target == 1) "session" else "sessions"
            "${habit.completedCount} of $target $noun"
        }

        HabitEndType.DATE -> {
            val endEpochDay = habit.endDateEpochDay ?: return null
            val endDate = LocalDate.fromEpochDays(endEpochDay)
            val todayEpochDay = epochDayFor(nowMillis, timeZone)
            val formattedDate = formatLocalDate(endDate)
            when {
                todayEpochDay > endEpochDay -> "Ended $formattedDate"
                todayEpochDay == endEpochDay -> "Ends today ($formattedDate)"
                else -> "Ends $formattedDate"
            }
        }
    }

    /**
     * Advances [baseDate] forward by one schedule interval for [habit] when extending a temporary
     * habit's deadline:
     * - [IntervalUnit.DAYS]: `+ max(1, intervalValue)` days (e.g., +1 day for daily, +3 days for every 3 days).
     * - [IntervalUnit.HOURS]: `+ ceil(intervalValue / 24)` days (at least +1 day).
     * - [IntervalUnit.PRESCHEDULED]: next calendar date strictly after [baseDate] whose weekday is in
     *   [Habit.scheduledDays] (e.g., +1 week for a weekly Thursday habit, +1 day for an everyday schedule).
     * - [IntervalUnit.UNSCHEDULED]: `+ 1` day.
     */
    fun advanceDateByOneInterval(
        baseDate: LocalDate,
        habit: Habit,
    ): LocalDate = when (habit.intervalUnit) {
        IntervalUnit.DAYS -> baseDate.plus(habit.intervalValue.coerceAtLeast(1), DateTimeUnit.DAY)
        IntervalUnit.HOURS -> {
            val daysToAdd = ((habit.intervalValue.coerceAtLeast(1) + 23) / 24).coerceAtLeast(1)
            baseDate.plus(daysToAdd, DateTimeUnit.DAY)
        }

        IntervalUnit.PRESCHEDULED -> {
            if (habit.scheduledDays.isEmpty()) {
                baseDate.plus(1, DateTimeUnit.DAY)
            } else {
                var extended: LocalDate? = null
                for (dayOffset in 1..7) {
                    val candidate = baseDate.plus(dayOffset, DateTimeUnit.DAY)
                    if (candidate.dayOfWeek in habit.scheduledDays) {
                        extended = candidate
                        break
                    }
                }
                extended ?: baseDate.plus(7, DateTimeUnit.DAY)
            }
        }

        IntervalUnit.UNSCHEDULED -> baseDate.plus(1, DateTimeUnit.DAY)
    }

    /**
     * Formats a concise human-readable due-status badge for [habit] at [nowMillis] in [timeZone].
     *
     * - Finished temporary habits: `"Finished"`.
     * - [IntervalUnit.PRESCHEDULED]: `"Due now"`, `"Due at H:MM AM/PM"` (same local day),
     *   `"Next: Mon at H:MM AM/PM"` (subsequent local day), or `"Unscheduled"` if no slots exist.
     * - [IntervalUnit.HOURS] / [IntervalUnit.DAYS]: `"Due now"`, `"Due in N minutes/hours"`,
     *   `"Next due <Weekday>"` (1–6 days out), or `"Next due <Mon> <Day>"` (7+ days out).
     * - [IntervalUnit.UNSCHEDULED]: `"Completed today"` or `"Unscheduled"`.
     */
    fun formatDueStatusBadge(
        habit: Habit,
        nowMillis: Long,
        timeZone: TimeZone,
    ): String {
        if (isTemporaryHabitFinished(habit, nowMillis, timeZone)) {
            return "Finished"
        }
        if (habit.intervalUnit == IntervalUnit.UNSCHEDULED) {
            return if (isCompletedForCurrentCycle(habit, nowMillis, timeZone)) {
                "Completed today"
            } else {
                "Unscheduled"
            }
        }

        if (habit.intervalUnit == IntervalUnit.PRESCHEDULED) {
            // Fall back to computing the next slot from nowMillis if a prescheduled habit has no persisted nextDueTimestamp.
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
     * Formats a habit's cadence into a UI label (e.g., `"Daily"`, `"Every 3 days"`,
     * `"Every 7 hours"`, or `"Weekdays • 8:00 AM, 8:00 PM"`). Clamps non-positive [intervalValue] to `1`.
     */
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

    /**
     * Classifies a completion event as [CompletionStatus.COMPLETED_ON_TIME] or
     * [CompletionStatus.COMPLETED_LATE] relative to [scheduledDueTimestamp].
     *
     * - [IntervalUnit.HOURS] & [IntervalUnit.PRESCHEDULED]: on time if `actualActionTimestamp <= scheduledDueTimestamp`.
     * - [IntervalUnit.DAYS]: on time throughout the entire local due calendar day (`actualEpochDay <= dueEpochDay`);
     *   completing on a subsequent local day is classified as late.
     * - [IntervalUnit.UNSCHEDULED] or `null` [scheduledDueTimestamp]: always on time.
     */
    fun determineCompletionStatus(
        scheduledDueTimestamp: Long?,
        actualActionTimestamp: Long,
        intervalUnit: IntervalUnit,
        timeZone: TimeZone,
    ): CompletionStatus {
        if (scheduledDueTimestamp == null) {
            return CompletionStatus.COMPLETED_ON_TIME
        }
        return when (intervalUnit) {
            IntervalUnit.DAYS -> {
                // Day-based habits become available at local midnight and remain on time until the end of that local day.
                val dueEpochDay = epochDayFor(scheduledDueTimestamp, timeZone)
                val actualEpochDay = epochDayFor(actualActionTimestamp, timeZone)
                if (actualEpochDay <= dueEpochDay) {
                    CompletionStatus.COMPLETED_ON_TIME
                } else {
                    CompletionStatus.COMPLETED_LATE
                }
            }

            IntervalUnit.HOURS, IntervalUnit.PRESCHEDULED -> {
                if (actualActionTimestamp <= scheduledDueTimestamp) {
                    CompletionStatus.COMPLETED_ON_TIME
                } else {
                    CompletionStatus.COMPLETED_LATE
                }
            }

            IntervalUnit.UNSCHEDULED -> CompletionStatus.COMPLETED_ON_TIME
        }
    }

    /**
     * Formats a UTC [timestampMillis] as a local date and 12-hour time string for history rows
     * (e.g., `"Jun 15, 2026 • 6:05 PM"`).
     */
    fun formatLogTimestamp(timestampMillis: Long, timeZone: TimeZone): String {
        val dateTime = Instant.fromEpochMilliseconds(timestampMillis).toLocalDateTime(timeZone)
        return "${dateTime.month.shortName()} ${dateTime.day}, ${dateTime.year} • ${formatLocalTime(dateTime.time)}"
    }

    /** Formats a [LocalDate] into a compact calendar label (e.g., `"Jun 15, 2026"`). */
    fun formatLocalDate(date: LocalDate): String =
        "${date.month.shortName()} ${date.day}, ${date.year}"

    /** Maps a [CompletionStatus] enum to a concise user-facing badge label. */
    fun formatCompletionStatusLabel(status: CompletionStatus): String = when (status) {
        CompletionStatus.COMPLETED_ON_TIME -> "On time"
        CompletionStatus.COMPLETED_LATE -> "Late"
        CompletionStatus.MISSED -> "Missed"
    }

    /** Returns the three-letter English weekday abbreviation for [dayOfWeek] (e.g., `"Mon"`). */
    fun formatShortWeekday(dayOfWeek: DayOfWeek): String = dayOfWeek.shortName()

    /**
     * Formats a `kotlinx.datetime` [LocalTime] into a 12-hour AM/PM string (e.g., `"12:00 AM"`, `"8:05 PM"`).
     * Implemented manually without `java.time.format` to stay Kotlin Multiplatform-ready.
     */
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

    /**
     * Filters out soft-deleted habits and sorts remaining items deterministically for display:
     * active/due habits first, then completed habits, breaking ties alphabetically by lowercase title and then [Habit.id].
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
