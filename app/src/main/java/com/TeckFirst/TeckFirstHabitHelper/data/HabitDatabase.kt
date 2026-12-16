package com.TeckFirst.TeckFirstHabitHelper.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.execSQL

/**
 * Local-only Room database storing user habits offline on the device.
 *
 * Schema history:
 * - **v1 (V0.2–V0.3):** `habits` table with daily tracking (`lastCompletedEpochDay`, `completedCount`, `isDeleted`).
 * - **v2 (V0.4):** Adds flexible interval columns (`intervalValue`, `intervalUnit`,
 *   `lastCompletedTimestamp`, `nextDueTimestamp`) via [MIGRATION_1_2].
 */
@Database(
    entities = [HabitEntity::class],
    version = 2,
    exportSchema = false,
)
@TypeConverters(HabitTypeConverters::class)
abstract class HabitDatabase : RoomDatabase() {

    /** Provides the DAO used to query and upsert [HabitEntity] rows. */
    abstract fun habitDao(): HabitDao

    companion object {
        private const val DATABASE_NAME = "teckfirst_habit_helper.db"

        // Shared SQL statements keep Android SupportSQLiteDatabase and KMP SQLiteConnection migrations identical.
        private val MIGRATION_1_2_STATEMENTS = listOf(
            "ALTER TABLE habits ADD COLUMN intervalValue INTEGER NOT NULL DEFAULT 1",
            "ALTER TABLE habits ADD COLUMN intervalUnit TEXT NOT NULL DEFAULT 'DAYS'",
            "ALTER TABLE habits ADD COLUMN lastCompletedTimestamp INTEGER",
            "ALTER TABLE habits ADD COLUMN nextDueTimestamp INTEGER",
        )

        /**
         * Non-destructive migration from schema v1 to v2.
         *
         * Preserves all existing V0.2/V0.3 rows and defaults them to a daily cadence
         * (`intervalValue = 1`, `intervalUnit = 'DAYS'`) with nullable V0.4 timestamps.
         * Implements both [SupportSQLiteDatabase] (Android runtime) and [SQLiteConnection]
         * (Room KMP / JVM SQLite migration tests).
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_1_2_STATEMENTS.forEach { sql ->
                    db.execSQL(sql)
                }
            }

            override fun migrate(connection: SQLiteConnection) {
                MIGRATION_1_2_STATEMENTS.forEach { sql ->
                    connection.execSQL(sql)
                }
            }
        }

        @Volatile
        private var instance: HabitDatabase? = null

        /**
         * Returns the process-wide singleton [HabitDatabase], creating it lazily with double-checked locking.
         * Always binds to `context.applicationContext` to prevent leaking an Activity context.
         */
        fun getInstance(context: Context): HabitDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    HabitDatabase::class.java,
                    DATABASE_NAME,
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
