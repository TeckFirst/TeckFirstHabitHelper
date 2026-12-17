package com.TeckFirst.TeckFirstHabitHelper.domain

/**
 * Immutable, append-only domain event capturing a single habit completion or miss.
 *
 * Storing individual events instead of only mutating a single counter preserves historical
 * accuracy for timelines, enables reversing an accidental check-off back to its prior
 * [scheduledDueTimestamp], and prevents overwrite conflicts during future multi-device sync.
 *
 * @property id Stable UUID string identifying this log event.
 * @property habitId Foreign key referencing [Habit.id].
 * @property scheduledDueTimestamp UTC epoch millis when the cycle was due (`null` if unscheduled or unknown).
 * @property actualActionTimestamp UTC epoch millis when the user performed (or retroactively logged) the action.
 * @property status Whether the event was [CompletionStatus.COMPLETED_ON_TIME], [CompletionStatus.COMPLETED_LATE], or [CompletionStatus.MISSED].
 * @property sourceDevice Originating device tag (defaults to [DEFAULT_SOURCE_DEVICE]) for future cloud sync auditing.
 */
data class HabitCompletionLog(
    val id: String,
    val habitId: String,
    val scheduledDueTimestamp: Long?,
    val actualActionTimestamp: Long,
    val status: CompletionStatus,
    val sourceDevice: String = DEFAULT_SOURCE_DEVICE,
) {
    companion object {
        const val DEFAULT_SOURCE_DEVICE = "android_local"
    }
}
