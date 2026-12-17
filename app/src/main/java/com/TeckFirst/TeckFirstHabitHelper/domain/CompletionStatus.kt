package com.TeckFirst.TeckFirstHabitHelper.domain

/**
 * Outcome classification recorded for each individual [HabitCompletionLog] event.
 *
 * Kept free of Room/Android annotations so history analytics and bounce-back recovery
 * logic can move into a shared Kotlin Multiplatform module in future milestones.
 */
enum class CompletionStatus {
    /** Completed at or before the scheduled due boundary for the habit's cadence. */
    COMPLETED_ON_TIME,

    /** Completed after the scheduled due boundary (or logged retroactively as late). */
    COMPLETED_LATE,

    /** Recorded when a scheduled cycle elapsed without completion. */
    MISSED,
}
