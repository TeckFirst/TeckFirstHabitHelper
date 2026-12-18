package com.TeckFirst.TeckFirstHabitHelper.domain

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.math.abs
import kotlin.time.Duration.Companion.hours
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * User-selectable recovery strategy when bouncing back from an overdue habit window.
 */
enum class BounceBackMode {
    /**
     * Guilt-free fresh start without completing right now:
     * - Records a single [CompletionStatus.MISSED] log for the overdue window (idempotent against duplicates).
     * - Preserves cumulative [Habit.completedCount] untouched (zero streak-punishment).
     * - Advances `nextDueTimestamp` cleanly forward from `now` so overdue alerts never stack.
     */
    RESET_FORWARD,

    /**
     * Immediate completion recovery:
     * - Records a [CompletionStatus.COMPLETED_LATE] log for the overdue window.
     * - Increments [Habit.completedCount] and updates completion timestamps.
     * - Advances `nextDueTimestamp` to the next future window from `now`.
     */
    COMPLETE_NOW,
}

/**
 * Pure domain evaluation describing whether a habit is currently overdue and providing
 * gentle, non-judgmental copy for UI recovery banners.
 */
data class OverdueAssessment(
    val isOverdue: Boolean,
    val missedWindowTimestamp: Long? = null,
    val overdueSummary: String = "",
    val encouragementMessage: String = "",
)

/**
 * Output of [HabitRecoveryEngine.performBounceBack] containing the updated [Habit],
 * an optional newly created [HabitCompletionLog] (`null` if a `MISSED` entry was already
 * logged for the same window), and a warm confirmation message for the user.
 */
data class BounceBackResult(
    val updatedHabit: Habit,
    val newLog: HabitCompletionLog?,
    val confirmationMessage: String,
)

/**
 * Pure Kotlin bounce-back recovery engine for detecting overdue intervals across daily,
 * multi-day, hourly, and prescheduled habits and executing guilt-free recovery transitions.
 *
 * Deliberately free of Android and Room dependencies so recovery rules remain deterministic
 * in JVM unit tests and ready for shared KMP extraction.
 */
@OptIn(ExperimentalTime::class)
object HabitRecoveryEngine {

    private const val MILLIS_PER_MINUTE = 60_000L
    private const val MILLIS_PER_HOUR = 3_600_000L
    private const val HOURS_PER_DAY = 24L

    /** Top-level encouragement message displayed when one or more habits are overdue. */
    const val OVERDUE_BANNER_MESSAGE: String =
        "Life happens — one step today puts you right back in rhythm."

    /**
     * Evaluates whether [habit] has missed a scheduled due window at [nowMillis] in [timeZone].
     *
     * Rules (zero streak-punishment — never mutates [Habit.completedCount]):
     * - Soft-deleted, finished temporary, unscheduled, or already-completed-for-cycle habits are never overdue.
     * - [IntervalUnit.DAYS]: on time throughout the entire local due day; overdue once the local
     *   calendar date is strictly past the due date (`todayEpochDay > dueEpochDay`).
     * - [IntervalUnit.HOURS] & [IntervalUnit.PRESCHEDULED]: overdue once `nowMillis > effectiveDue`.
     */
    fun assessOverdue(
        habit: Habit,
        nowMillis: Long,
        timeZone: TimeZone = TimeZone.currentSystemDefault(),
    ): OverdueAssessment {
        if (habit.isDeleted || HabitScheduler.isTemporaryHabitFinished(habit, nowMillis, timeZone)) {
            return OverdueAssessment(isOverdue = false)
        }
        if (HabitScheduler.isCompletedForCurrentCycle(habit, nowMillis, timeZone)) {
            return OverdueAssessment(isOverdue = false)
        }

        val dueTimestamp = HabitScheduler.resolveEffectiveNextDueTimestamp(habit, timeZone)
            ?: return OverdueAssessment(isOverdue = false)

        return when (habit.intervalUnit) {
            IntervalUnit.DAYS -> {
                val dueEpochDay = HabitScheduler.epochDayFor(dueTimestamp, timeZone)
                val todayEpochDay = HabitScheduler.epochDayFor(nowMillis, timeZone)
                val missedDays = todayEpochDay - dueEpochDay
                if (missedDays <= 0L) {
                    OverdueAssessment(isOverdue = false)
                } else {
                    OverdueAssessment(
                        isOverdue = true,
                        missedWindowTimestamp = dueTimestamp,
                        overdueSummary = if (missedDays == 1L) "1 day past due" else "$missedDays days past due",
                        encouragementMessage = resolveEncouragementMessage(habit),
                    )
                }
            }

            IntervalUnit.HOURS -> {
                val overdueMillis = nowMillis - dueTimestamp
                if (overdueMillis <= 0L) {
                    OverdueAssessment(isOverdue = false)
                } else {
                    OverdueAssessment(
                        isOverdue = true,
                        missedWindowTimestamp = dueTimestamp,
                        overdueSummary = formatHourlyOverdueSummary(overdueMillis),
                        encouragementMessage = resolveEncouragementMessage(habit),
                    )
                }
            }

            IntervalUnit.PRESCHEDULED -> {
                val overdueMillis = nowMillis - dueTimestamp
                if (overdueMillis <= 0L) {
                    OverdueAssessment(isOverdue = false)
                } else {
                    val nowDate = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(timeZone).date
                    val dueDateTime = Instant.fromEpochMilliseconds(dueTimestamp).toLocalDateTime(timeZone)
                    val formattedTime = HabitScheduler.formatLocalTime(dueDateTime.time)
                    val summary = if (dueDateTime.date == nowDate) {
                        "Missed $formattedTime"
                    } else {
                        "Missed ${HabitScheduler.formatShortWeekday(dueDateTime.date.dayOfWeek)} $formattedTime"
                    }
                    OverdueAssessment(
                        isOverdue = true,
                        missedWindowTimestamp = dueTimestamp,
                        overdueSummary = summary,
                        encouragementMessage = resolveEncouragementMessage(habit),
                    )
                }
            }

            IntervalUnit.UNSCHEDULED -> OverdueAssessment(isOverdue = false)
        }
    }

    /**
     * Executes a bounce-back recovery transition for [habit] under [mode]:
     * - [BounceBackMode.RESET_FORWARD]: records at most one [CompletionStatus.MISSED] log for the
     *   overdue window (skipping if [existingLogs] already contains a `MISSED` log for that exact
     *   `scheduledDueTimestamp`), preserves [Habit.completedCount] intact, and advances
     *   `nextDueTimestamp` cleanly from [nowMillis] so overdue reminders do not pile up.
     * - [BounceBackMode.COMPLETE_NOW]: records [CompletionStatus.COMPLETED_LATE], increments
     *   [Habit.completedCount], updates completion timestamps, and advances `nextDueTimestamp`
     *   to the next upcoming window.
     */
    fun performBounceBack(
        habit: Habit,
        mode: BounceBackMode,
        existingLogs: List<HabitCompletionLog>,
        nowMillis: Long,
        timeZone: TimeZone,
        logId: String,
    ): BounceBackResult {
        val missedWindow = HabitScheduler.resolveEffectiveNextDueTimestamp(habit, timeZone)

        return when (mode) {
            BounceBackMode.RESET_FORWARD -> {
                val alreadyLoggedMissed = missedWindow != null && existingLogs.any { log ->
                    log.status == CompletionStatus.MISSED && log.scheduledDueTimestamp == missedWindow
                }
                val missedLog = if (missedWindow != null && !alreadyLoggedMissed) {
                    HabitCompletionLog(
                        id = logId,
                        habitId = habit.id,
                        scheduledDueTimestamp = missedWindow,
                        actualActionTimestamp = nowMillis,
                        status = CompletionStatus.MISSED,
                    )
                } else {
                    null
                }

                val freshNextDue = calculateFreshForwardNextDue(habit, nowMillis, timeZone)
                val updatedHabit = habit.copy(
                    nextDueTimestamp = freshNextDue,
                    updatedAt = nowMillis,
                )
                BounceBackResult(
                    updatedHabit = updatedHabit,
                    newLog = missedLog,
                    confirmationMessage = "Fresh start set for \"${habit.title}\" — you're back in rhythm!",
                )
            }

            BounceBackMode.COMPLETE_NOW -> {
                val completionLog = HabitCompletionLog(
                    id = logId,
                    habitId = habit.id,
                    scheduledDueTimestamp = missedWindow,
                    actualActionTimestamp = nowMillis,
                    status = CompletionStatus.COMPLETED_LATE,
                )
                val nextDue = HabitScheduler.calculateNextDueAfterCompletion(
                    completedAtMillis = nowMillis,
                    intervalValue = habit.intervalValue,
                    intervalUnit = habit.intervalUnit,
                    timeZone = timeZone,
                    scheduledDays = habit.scheduledDays,
                    scheduledTimes = habit.scheduledTimes,
                    currentDueTimestamp = habit.nextDueTimestamp,
                )
                val updatedHabit = habit.copy(
                    lastCompletedEpochDay = HabitScheduler.epochDayFor(nowMillis, timeZone),
                    lastCompletedTimestamp = nowMillis,
                    nextDueTimestamp = nextDue,
                    completedCount = habit.completedCount + 1,
                    updatedAt = nowMillis,
                )
                BounceBackResult(
                    updatedHabit = updatedHabit,
                    newLog = completionLog,
                    confirmationMessage = "Welcome back! \"${habit.title}\" is complete and ready for next time.",
                )
            }
        }
    }

    /**
     * Zero-guilt missed-session choice **"Make It Up"** for a temporary habit:
     * - Keeps the original [Habit.targetSessions] and [Habit.endDateEpochDay] completely unchanged.
     * - Marks the habit as eligible for an extra make-up check-off by incrementing [Habit.makeUpPendingCount].
     * - Records at most one [CompletionStatus.MISSED] log for the overdue window (idempotent).
     * - Advances [Habit.nextDueTimestamp] cleanly forward so overdue prompts clear without penalizing [Habit.completedCount].
     */
    fun chooseTemporaryMakeUp(
        habit: Habit,
        existingLogs: List<HabitCompletionLog>,
        nowMillis: Long,
        timeZone: TimeZone,
        logId: String,
    ): BounceBackResult {
        val missedWindow = HabitScheduler.resolveEffectiveNextDueTimestamp(habit, timeZone)
        val alreadyLoggedMissed = missedWindow != null && existingLogs.any { log ->
            log.status == CompletionStatus.MISSED && log.scheduledDueTimestamp == missedWindow
        }
        val missedLog = if (missedWindow != null && !alreadyLoggedMissed) {
            HabitCompletionLog(
                id = logId,
                habitId = habit.id,
                scheduledDueTimestamp = missedWindow,
                actualActionTimestamp = nowMillis,
                status = CompletionStatus.MISSED,
            )
        } else {
            null
        }

        val freshNextDue = calculateFreshForwardNextDue(habit, nowMillis, timeZone)
        val updatedHabit = habit.copy(
            nextDueTimestamp = freshNextDue,
            makeUpPendingCount = habit.makeUpPendingCount + 1,
            updatedAt = nowMillis,
        )
        return BounceBackResult(
            updatedHabit = updatedHabit,
            newLog = missedLog,
            confirmationMessage = "Make-up session unlocked for \"${habit.title}\" — log it any day before your habit ends!",
        )
    }

    /**
     * Zero-guilt missed-session choice **"Extend Deadline"** for a temporary habit:
     * - For [HabitEndType.DATE]: pushes [Habit.endDateEpochDay] forward by one schedule interval via
     *   [HabitScheduler.advanceDateByOneInterval] (e.g., +1 week for a weekly Thursday habit, +1 day for a daily habit).
     * - For [HabitEndType.SESSIONS]: preserves [Habit.targetSessions] and shifts the schedule cleanly forward
     *   by one interval so the user finishes all sessions without cramming.
     * - Records at most one [CompletionStatus.MISSED] log if the habit was actively overdue, preserves
     *   [Habit.completedCount], and does not add a make-up obligation.
     */
    fun extendTemporaryDeadline(
        habit: Habit,
        existingLogs: List<HabitCompletionLog>,
        nowMillis: Long,
        timeZone: TimeZone,
        logId: String,
    ): BounceBackResult {
        val wasFinished = HabitScheduler.isTemporaryHabitFinished(habit, nowMillis, timeZone)
        val missedWindow = if (wasFinished) null else HabitScheduler.resolveEffectiveNextDueTimestamp(habit, timeZone)
        val alreadyLoggedMissed = missedWindow != null && existingLogs.any { log ->
            log.status == CompletionStatus.MISSED && log.scheduledDueTimestamp == missedWindow
        }
        val missedLog = if (missedWindow != null && !alreadyLoggedMissed) {
            HabitCompletionLog(
                id = logId,
                habitId = habit.id,
                scheduledDueTimestamp = missedWindow,
                actualActionTimestamp = nowMillis,
                status = CompletionStatus.MISSED,
            )
        } else {
            null
        }

        val today = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(timeZone).date
        val newEndDate = if (habit.endType == HabitEndType.DATE && habit.endDateEpochDay != null) {
            val currentEnd = LocalDate.fromEpochDays(habit.endDateEpochDay)
            val baseDate = if (currentEnd < today) today else currentEnd
            HabitScheduler.advanceDateByOneInterval(baseDate, habit)
        } else {
            null
        }

        val freshNextDue = if (wasFinished) {
            HabitScheduler.calculateNextDueOnCreate(
                nowMillis = nowMillis,
                intervalUnit = habit.intervalUnit,
                scheduledDays = habit.scheduledDays,
                scheduledTimes = habit.scheduledTimes,
                timeZone = timeZone,
            )
        } else {
            calculateFreshForwardNextDue(habit, nowMillis, timeZone)
        }

        val updatedHabit = habit.copy(
            endDateEpochDay = newEndDate?.toEpochDays() ?: habit.endDateEpochDay,
            nextDueTimestamp = freshNextDue,
            updatedAt = nowMillis,
        )
        val message = if (newEndDate != null) {
            "Deadline extended to ${HabitScheduler.formatLocalDate(newEndDate)} for \"${habit.title}\"."
        } else {
            "Schedule shifted forward for \"${habit.title}\" — finish at your pace without cramming."
        }
        return BounceBackResult(
            updatedHabit = updatedHabit,
            newLog = missedLog,
            confirmationMessage = message,
        )
    }

    /**
     * Returns a warm, non-judgmental encouragement message tailored to [habit] without
     * guilt-tripping or streak-loss framing.
     */
    fun resolveEncouragementMessage(habit: Habit): String {
        val templates = listOf(
            OVERDUE_BANNER_MESSAGE,
            if (habit.completedCount > 0) {
                "Your ${habit.completedCount} past completions still count — ready for a fresh start?"
            } else {
                "Every fresh start builds momentum — jump back in whenever you're ready."
            },
            "No pressure and no lost progress — pick up right where you left off.",
            "Missing a beat is part of the journey. Ease back into \"${habit.title}\" at your pace.",
        )
        val index = abs(habit.id.hashCode() + habit.completedCount) % templates.size
        return templates[index]
    }

    private fun calculateFreshForwardNextDue(
        habit: Habit,
        nowMillis: Long,
        timeZone: TimeZone,
    ): Long? {
        val safeInterval = habit.intervalValue.coerceAtLeast(1)
        val nowInstant = Instant.fromEpochMilliseconds(nowMillis)
        return when (habit.intervalUnit) {
            IntervalUnit.HOURS -> (nowInstant + safeInterval.hours).toEpochMilliseconds()
            IntervalUnit.DAYS -> {
                val today = nowInstant.toLocalDateTime(timeZone).date
                today.plus(safeInterval, DateTimeUnit.DAY)
                    .atStartOfDayIn(timeZone)
                    .toEpochMilliseconds()
            }

            IntervalUnit.PRESCHEDULED -> HabitScheduler.findNextScheduledSlot(
                referenceMillis = nowMillis,
                includeExactMatch = false,
                scheduledDays = habit.scheduledDays,
                scheduledTimes = habit.scheduledTimes,
                timeZone = timeZone,
            )

            IntervalUnit.UNSCHEDULED -> null
        }
    }

    private fun formatHourlyOverdueSummary(overdueMillis: Long): String {
        val totalMinutes = (overdueMillis / MILLIS_PER_MINUTE).coerceAtLeast(1L)
        if (totalMinutes < 60L) {
            return if (totalMinutes == 1L) "1 minute past due" else "$totalMinutes minutes past due"
        }
        val totalHours = overdueMillis / MILLIS_PER_HOUR
        if (totalHours < HOURS_PER_DAY) {
            return if (totalHours == 1L) "1 hour past due" else "$totalHours hours past due"
        }
        val totalDays = totalHours / HOURS_PER_DAY
        return if (totalDays == 1L) "1 day past due" else "$totalDays days past due"
    }
}
