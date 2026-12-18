package com.TeckFirst.TeckFirstHabitHelper.domain

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Pure Kotlin contract for reading and persisting the user's selected [ThemeMode].
 *
 * Exposes a synchronous [StateFlow] seeded with the persisted preference (defaulting to
 * [ThemeMode.SYSTEM] on first launch) so the first Compose frame renders in the right theme
 * without flickering.
 */
interface ThemePreferenceRepository {
    /** Current persisted [ThemeMode], defaulting to [ThemeMode.SYSTEM] when unset. */
    val themeMode: StateFlow<ThemeMode>

    /** Persists [mode] locally and immediately updates [themeMode]. */
    fun setThemeMode(mode: ThemeMode)
}

/**
 * Lightweight in-memory [ThemePreferenceRepository] for unit tests and Compose previews.
 */
class InMemoryThemePreferenceRepository(
    initialMode: ThemeMode = ThemeMode.SYSTEM,
) : ThemePreferenceRepository {

    private val _themeMode = MutableStateFlow(initialMode)

    override val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    override fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
    }
}
