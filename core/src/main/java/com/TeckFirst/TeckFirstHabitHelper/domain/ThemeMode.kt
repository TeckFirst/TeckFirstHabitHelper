package com.TeckFirst.TeckFirstHabitHelper.domain

/**
 * User-selectable appearance mode controlling how TeckFirst Habit Helper renders Light and Dark themes.
 *
 * Kept pure Kotlin inside `:core` so persistence keys, backup serialization, and dark-theme
 * resolution stay KMP-ready and unit-testable without Android dependencies.
 *
 * @property storageKey Stable lowercase identifier persisted in local preferences and JSON backups.
 * @property displayLabel User-visible title shown in the Settings Appearance selector.
 * @property description Concise supporting copy explaining how the mode behaves.
 */
enum class ThemeMode(
    val storageKey: String,
    val displayLabel: String,
    val description: String,
) {
    /** Mirrors the OS light/dark theme dynamically when system appearance changes. */
    SYSTEM(
        storageKey = "system",
        displayLabel = "System Default",
        description = "Matches your device's light or dark theme automatically.",
    ),

    /** Always renders the light forest-teal and mint color scheme. */
    LIGHT(
        storageKey = "light",
        displayLabel = "Light",
        description = "Always use the bright light appearance.",
    ),

    /** Always renders the dark forest-teal and mint color scheme. */
    DARK(
        storageKey = "dark",
        displayLabel = "Dark",
        description = "Always use the low-glare dark appearance.",
    );

    /**
     * Resolves whether the UI should render in dark mode given the current OS setting
     * [isSystemInDarkTheme].
     */
    fun resolveDarkTheme(isSystemInDarkTheme: Boolean): Boolean = when (this) {
        SYSTEM -> isSystemInDarkTheme
        LIGHT -> false
        DARK -> true
    }

    companion object {
        /**
         * Parses a persisted [storageKey] into a [ThemeMode], defaulting safely to [SYSTEM]
         * when `null`, blank, or unrecognized (e.g., first launch or legacy backups).
         */
        fun fromStorageKey(storageKey: String?): ThemeMode {
            val normalized = storageKey?.trim()?.lowercase()
            return entries.firstOrNull { it.storageKey == normalized } ?: SYSTEM
        }
    }
}
