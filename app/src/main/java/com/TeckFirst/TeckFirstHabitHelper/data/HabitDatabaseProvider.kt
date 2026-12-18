package com.TeckFirst.TeckFirstHabitHelper.data

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers

/**
 * Android platform provider for the process-wide [HabitDatabase] singleton.
 *
 * Keeps `android.content.Context` and filesystem path resolution isolated inside `:app`
 * while [HabitDatabase], DAOs, entities, and migrations remain KMP-ready inside `:core`.
 */
object HabitDatabaseProvider {

    @Volatile
    private var instance: HabitDatabase? = null

    /**
     * Returns the process-wide [HabitDatabase], creating it lazily with double-checked locking,
     * [BundledSQLiteDriver], and all sequential non-destructive migrations.
     */
    fun getInstance(context: Context): HabitDatabase {
        return instance ?: synchronized(this) {
            instance ?: run {
                val appContext = context.applicationContext
                val dbFile = appContext.getDatabasePath(HabitDatabase.DATABASE_NAME)
                Room.databaseBuilder<HabitDatabase>(
                    context = appContext,
                    name = dbFile.absolutePath,
                )
                    .setDriver(BundledSQLiteDriver())
                    .setQueryCoroutineContext(Dispatchers.IO)
                    .addMigrations(*HabitDatabase.ALL_MIGRATIONS)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
