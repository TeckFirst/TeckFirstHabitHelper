package com.TeckFirst.TeckFirstHabitHelper.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.TeckFirst.TeckFirstHabitHelper.domain.ThemeMode
import com.TeckFirst.TeckFirstHabitHelper.domain.ThemePreferenceRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Android [SharedPreferences]-backed implementation of [ThemePreferenceRepository].
 *
 * Reads the persisted [ThemeMode] synchronously at construction time (defaulting to
 * [ThemeMode.SYSTEM] on fresh installs) so the initial Compose frame renders in the user's
 * saved theme without flashing.
 */
class SharedPreferencesThemePreferenceRepository(
    context: Context,
) : ThemePreferenceRepository {

    private val preferences: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE,
    )

    private val _themeMode = MutableStateFlow(
        ThemeMode.fromStorageKey(preferences.getString(KEY_THEME_MODE, null)),
    )

    override val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    override fun setThemeMode(mode: ThemeMode) {
        if (_themeMode.value == mode && preferences.contains(KEY_THEME_MODE)) return
        preferences.edit {
            putString(KEY_THEME_MODE, mode.storageKey)
        }
        _themeMode.value = mode
    }

    companion object {
        private const val PREFS_NAME = "teckfirst_habit_helper_prefs"
        private const val KEY_THEME_MODE = "theme_mode"
    }
}
