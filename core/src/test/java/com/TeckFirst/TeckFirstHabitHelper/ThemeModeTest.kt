package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.domain.InMemoryThemePreferenceRepository
import com.TeckFirst.TeckFirstHabitHelper.domain.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure Kotlin unit tests for [ThemeMode] serialization/resolution and
 * [InMemoryThemePreferenceRepository] defaults (zero `android.*` imports).
 */
class ThemeModeTest {

    @Test
    fun fromStorageKey_parsesValidValuesAndDefaultsSafelyToSystem() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStorageKey("system"))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromStorageKey("light"))
        assertEquals(ThemeMode.DARK, ThemeMode.fromStorageKey("dark"))
        assertEquals(ThemeMode.DARK, ThemeMode.fromStorageKey("  DARK  "))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromStorageKey("Light"))

        // Missing, blank, or unknown keys always fall back to System Default.
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStorageKey(null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStorageKey(""))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStorageKey("   "))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStorageKey("amoled_future"))
    }

    @Test
    fun resolveDarkTheme_handlesSystemLightAndDarkOverridesCorrectly() {
        // System Default mirrors OS setting dynamically.
        assertFalse(ThemeMode.SYSTEM.resolveDarkTheme(isSystemInDarkTheme = false))
        assertTrue(ThemeMode.SYSTEM.resolveDarkTheme(isSystemInDarkTheme = true))

        // Forced Light always resolves to light regardless of OS setting.
        assertFalse(ThemeMode.LIGHT.resolveDarkTheme(isSystemInDarkTheme = false))
        assertFalse(ThemeMode.LIGHT.resolveDarkTheme(isSystemInDarkTheme = true))

        // Forced Dark always resolves to dark regardless of OS setting.
        assertTrue(ThemeMode.DARK.resolveDarkTheme(isSystemInDarkTheme = false))
        assertTrue(ThemeMode.DARK.resolveDarkTheme(isSystemInDarkTheme = true))
    }

    @Test
    fun inMemoryThemePreferenceRepository_defaultsToSystemAndUpdatesStateFlow() {
        val repository = InMemoryThemePreferenceRepository()
        assertEquals(ThemeMode.SYSTEM, repository.themeMode.value)

        repository.setThemeMode(ThemeMode.DARK)
        assertEquals(ThemeMode.DARK, repository.themeMode.value)

        repository.setThemeMode(ThemeMode.LIGHT)
        assertEquals(ThemeMode.LIGHT, repository.themeMode.value)

        repository.setThemeMode(ThemeMode.SYSTEM)
        assertEquals(ThemeMode.SYSTEM, repository.themeMode.value)
    }
}
