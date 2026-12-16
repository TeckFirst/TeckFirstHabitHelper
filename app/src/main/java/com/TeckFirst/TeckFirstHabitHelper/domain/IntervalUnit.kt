package com.TeckFirst.TeckFirstHabitHelper.domain

/**
 * Scheduling cadence mode for a [Habit].
 *
 * Kept free of Android/Room annotations so the domain layer can be extracted cleanly
 * into a shared Kotlin Multiplatform module in future milestones.
 */
enum class IntervalUnit {
    /** Repeats a fixed number of hours after the most recent completion. */
    HOURS,

    /** Repeats on a local-calendar day cadence (aligned to local midnight). */
    DAYS,

    /** Repeats on explicit weekday and local time-of-day slots (V0.5). */
    PRESCHEDULED,

    /** Placeholder mode for habits without a fixed repeating schedule. */
    UNSCHEDULED,
}
