package com.TeckFirst.TeckFirstHabitHelper.domain

/**
 * Duration / termination mode for a [Habit].
 *
 * Existing and default habits remain [ONGOING] indefinitely. Users can optionally configure
 * a habit as temporary so it finishes cleanly after reaching a target session count ([SESSIONS])
 * or after an inclusive calendar end date ([DATE]).
 *
 * Kept free of Android/Room annotations so the domain layer stays KMP-ready.
 *
 * @property storageKey Stable lowercase identifier persisted in Room and JSON backups (`"ongoing"`, `"sessions"`, `"date"`).
 * @property displayLabel User-facing label shown in the Create/Edit Habit duration selector.
 */
enum class HabitEndType(
    val storageKey: String,
    val displayLabel: String,
) {
    /** Indefinite habit with no end date or session cap (default). */
    ONGOING(
        storageKey = "ongoing",
        displayLabel = "Ongoing",
    ),

    /** Temporary habit that finishes once `completedCount` reaches `targetSessions`. */
    SESSIONS(
        storageKey = "sessions",
        displayLabel = "End after sessions",
    ),

    /** Temporary habit that remains active through `endDateEpochDay` (inclusive) and finishes the next local day. */
    DATE(
        storageKey = "date",
        displayLabel = "End on date",
    ),
    ;

    companion object {
        /**
         * Parses a persisted [value] (matching either [storageKey] or enum [name], case-insensitively),
         * defaulting null, blank, or unknown values safely to [ONGOING].
         */
        fun fromStorageKey(value: String?): HabitEndType {
            if (value.isNullOrBlank()) return ONGOING
            val trimmed = value.trim()
            return entries.firstOrNull {
                it.storageKey.equals(trimmed, ignoreCase = true) ||
                    it.name.equals(trimmed, ignoreCase = true)
            } ?: ONGOING
        }

        /**
         * Strictly parses [value] for JSON backup validation, returning `null` if [value] does not
         * match a known [HabitEndType].
         */
        fun parseStrict(value: String): HabitEndType? {
            val trimmed = value.trim()
            return entries.firstOrNull {
                it.storageKey.equals(trimmed, ignoreCase = true) ||
                    it.name.equals(trimmed, ignoreCase = true)
            }
        }
    }
}
