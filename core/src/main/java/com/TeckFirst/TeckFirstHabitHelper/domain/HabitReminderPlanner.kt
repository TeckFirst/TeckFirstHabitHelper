package com.TeckFirst.TeckFirstHabitHelper.domain

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.math.abs
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * Computed schedule parameters for a single local habit reminder notification.
 *
 * @property triggerAtMillis Exact UTC epoch millis when the reminder should fire.
 * @property delayMillis Non-negative delay from the planning timestamp until [triggerAtMillis].
 * @property useExactAlarm `true` for time-sensitive `HOURS` and `PRESCHEDULED` habits; `false` for `DAYS`.
 * @property title Notification title (typically the habit's title).
 * @property message Resolved custom or default encouraging notification body copy.
 */
data class ReminderPlan(
    val triggerAtMillis: Long,
    val delayMillis: Long,
    val useExactAlarm: Boolean,
    val title: String,
    val message: String,
)

/**
 * Pure Kotlin reminder planning engine calculating next reminder trigger timestamps, delays,
 * exact-alarm eligibility, and warm motivational copy across all [IntervalUnit] modes.
 *
 * Kept free of Android framework dependencies so reminder timing is deterministic in JVM
 * unit tests and ready for shared KMP extraction.
 */
@OptIn(ExperimentalTime::class)
object HabitReminderPlanner {

    /**
     * Default local reminder time (`9:00 AM`) used for `DAYS` / multi-day habits whose
     * due cycle rolls over at local midnight, avoiding disruptive midnight alerts.
     */
    val DEFAULT_DAILY_REMINDER_TIME: LocalTime = LocalTime(9, 0)

    private const val MILLIS_PER_HOUR: Long = 3_600_000L

    private val DEFAULT_ENCOURAGING_TEMPLATES: List<(String) -> String> = listOf(
        { title -> "A small step forward still counts. Ready for \"$title\"?" },
        { title -> "Gentle nudge: it's a great time for \"$title\"." },
        { title -> "Showing up builds momentum — take a moment for \"$title\"." },
        { title -> "You've got this! Whenever you're ready for \"$title\"." },
    )

    /**
     * Resolves the notification message for [habit], preferring a non-blank trimmed
     * [Habit.customReminderMessage] and otherwise selecting a warm, encouraging default message.
     */
    fun resolveReminderMessage(habit: Habit): String {
        val custom = habit.customReminderMessage?.trim()
        if (!custom.isNullOrEmpty()) return custom

        // Deterministically rotate encouraging templates as the user accumulates completions.
        val index = abs(habit.id.hashCode() + habit.completedCount) % DEFAULT_ENCOURAGING_TEMPLATES.size
        return DEFAULT_ENCOURAGING_TEMPLATES[index](habit.title)
    }

    /**
     * Computes the next [ReminderPlan] for [habit] relative to [nowMillis] in [timeZone],
     * or returns `null` if reminders are disabled, the habit is soft-deleted, it is unscheduled,
     * or it is a temporary habit that has already finished (or whose next trigger would fall past its end date).
     */
    fun calculateNextReminderPlan(
        habit: Habit,
        nowMillis: Long,
        timeZone: TimeZone = TimeZone.currentSystemDefault(),
    ): ReminderPlan? {
        if (!habit.isReminderEnabled || habit.isDeleted) return null
        if (habit.intervalUnit == IntervalUnit.UNSCHEDULED) return null
        if (HabitScheduler.isTemporaryHabitFinished(habit, nowMillis, timeZone)) return null

        val dueTimestamp = HabitScheduler.resolveEffectiveNextDueTimestamp(habit, timeZone)
        val triggerAtMillis: Long = when (habit.intervalUnit) {
            IntervalUnit.DAYS -> calculateDailyTriggerMillis(dueTimestamp, nowMillis, timeZone)
            IntervalUnit.HOURS -> calculateHourlyTriggerMillis(habit, dueTimestamp, nowMillis)
            IntervalUnit.PRESCHEDULED -> calculatePrescheduledTriggerMillis(habit, dueTimestamp, nowMillis, timeZone)
                ?: return null
            IntervalUnit.UNSCHEDULED -> return null
        }

        // Never schedule a reminder past a date-based temporary habit's inclusive end date.
        if (habit.endType == HabitEndType.DATE) {
            val endEpochDay = habit.endDateEpochDay
            if (endEpochDay != null && HabitScheduler.epochDayFor(triggerAtMillis, timeZone) > endEpochDay) {
                return null
            }
        }

        val useExactAlarm = habit.intervalUnit == IntervalUnit.HOURS ||
            habit.intervalUnit == IntervalUnit.PRESCHEDULED

        return ReminderPlan(
            triggerAtMillis = triggerAtMillis,
            delayMillis = (triggerAtMillis - nowMillis).coerceAtLeast(0L),
            useExactAlarm = useExactAlarm,
            title = habit.title,
            message = resolveReminderMessage(habit),
        )
    }

    private fun calculateDailyTriggerMillis(
        dueTimestamp: Long?,
        nowMillis: Long,
        timeZone: TimeZone,
    ): Long {
        val today = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(timeZone).date
        val targetDate = if (dueTimestamp != null && dueTimestamp > nowMillis) {
            Instant.fromEpochMilliseconds(dueTimestamp).toLocalDateTime(timeZone).date
        } else {
            today
        }
        val candidateMillis = LocalDateTime(targetDate, DEFAULT_DAILY_REMINDER_TIME)
            .toInstant(timeZone)
            .toEpochMilliseconds()

        // If today's default 9:00 AM window already passed, schedule for tomorrow morning to avoid immediate spam loops.
        return if (candidateMillis > nowMillis) {
            candidateMillis
        } else {
            val nextMorning = targetDate.plus(1, DateTimeUnit.DAY)
            LocalDateTime(nextMorning, DEFAULT_DAILY_REMINDER_TIME)
                .toInstant(timeZone)
                .toEpochMilliseconds()
        }
    }

    private fun calculateHourlyTriggerMillis(
        habit: Habit,
        dueTimestamp: Long?,
        nowMillis: Long,
    ): Long {
        if (dueTimestamp != null && dueTimestamp > nowMillis) {
            return dueTimestamp
        }
        val safeHours = habit.intervalValue.coerceAtLeast(1)
        return nowMillis + safeHours * MILLIS_PER_HOUR
    }

    private fun calculatePrescheduledTriggerMillis(
        habit: Habit,
        dueTimestamp: Long?,
        nowMillis: Long,
        timeZone: TimeZone,
    ): Long? {
        if (dueTimestamp != null && dueTimestamp > nowMillis) {
            return dueTimestamp
        }
        return HabitScheduler.findNextScheduledSlot(
            referenceMillis = nowMillis,
            includeExactMatch = false,
            scheduledDays = habit.scheduledDays,
            scheduledTimes = habit.scheduledTimes,
            timeZone = timeZone,
        )
    }
}
