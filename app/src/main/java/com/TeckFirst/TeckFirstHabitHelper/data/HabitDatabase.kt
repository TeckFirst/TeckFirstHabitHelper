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
 * - **v3 (V0.5):** Adds prescheduled day/time columns (`scheduledDays`, `scheduledTimes`) via [MIGRATION_2_3].
 */
@Database(
    entities = [HabitEntity::class],
    version = 3,
    exportSchema = false,
)
@TypeConverters(HabitTypeConverters::class)
abstract class HabitDatabase : RoomDatabase() {

    /** Provides the DAO used to query and upsert [HabitEntity] rows. */
    abstract fun habitDao(): HabitDao

    companion object {
        private const val DATABASE_NAME = "teckfirst_habit_helper.db"

        private val MIGRATION_1_2_STATEMENTS = listOf(
            "ALTER TABLE habits ADD COLUMN intervalValue INTEGER NOT NULL DEFAULT 1",
            "ALTER TABLE habits ADD COLUMN intervalUnit TEXT NOT NULL DEFAULT 'DAYS'",
            "ALTER TABLE habits ADD COLUMN lastCompletedTimestamp INTEGER",
            "ALTER TABLE habits ADD COLUMN nextDueTimestamp INTEGER",
        )

        private val MIGRATION_2_3_STATEMENTS = listOf(
            "ALTER TABLE habits ADD COLUMN scheduledDays TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE habits ADD COLUMN scheduledTimes TEXT NOT NULL DEFAULT ''",
        )

        /** Non-destructive v1 -> v2 migration defaulting legacy V0.2/V0.3 rows to `"Every 1 day"`. */
        val MIGRATION_1_2: Migration = sqlMigration(1, 2, MIGRATION_1_2_STATEMENTS)

        /** Non-destructive v2 -> v3 migration adding empty prescheduled day/time strings to existing rows. */
        val MIGRATION_2_3: Migration = sqlMigration(2, 3, MIGRATION_2_3_STATEMENTS)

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
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { instance = it }
            }
        }

        // Implements both SupportSQLiteDatabase (Android runtime) and SQLiteConnection (Room KMP / JVM SQLite tests).
        private fun sqlMigration(
            startVersion: Int,
            endVersion: Int,
            statements: List<String>,
        ): Migration = object : Migration(startVersion, endVersion) {
            override fun migrate(db: SupportSQLiteDatabase) {
                statements.forEach { sql -> db.execSQL(sql) }
            }

            override fun migrate(connection: SQLiteConnection) {
                statements.forEach { sql -> connection.execSQL(sql) }
            }
        }
    }
}
