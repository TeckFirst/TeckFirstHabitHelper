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
 * Local-only Room database storing user habits and completion history offline on the device.
 *
 * Schema history:
 * - **v1 (V0.2–V0.3):** `habits` table with daily tracking (`lastCompletedEpochDay`, `completedCount`, `isDeleted`).
 * - **v2 (V0.4):** Adds flexible interval columns (`intervalValue`, `intervalUnit`,
 *   `lastCompletedTimestamp`, `nextDueTimestamp`) via [MIGRATION_1_2].
 * - **v3 (V0.5):** Adds prescheduled day/time columns (`scheduledDays`, `scheduledTimes`) via [MIGRATION_2_3].
 * - **v4 (V0.6):** Adds the append-only `habit_completion_logs` event table via [MIGRATION_3_4].
 * - **v5 (V0.7):** Adds per-habit reminder settings (`isReminderEnabled`, `customReminderMessage`) via [MIGRATION_4_5].
 */
@Database(
    entities = [HabitEntity::class, HabitCompletionLogEntity::class],
    version = 5,
    exportSchema = false,
)
@TypeConverters(HabitTypeConverters::class)
abstract class HabitDatabase : RoomDatabase() {

    /** Provides the DAO used to query and upsert [HabitEntity] rows. */
    abstract fun habitDao(): HabitDao

    /** Provides the append-only DAO used to record and query [HabitCompletionLogEntity] events. */
    abstract fun habitCompletionLogDao(): HabitCompletionLogDao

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

        // DDL and index names match HabitCompletionLogEntity's generated Room TableInfo byte-for-byte.
        private val MIGRATION_3_4_STATEMENTS = listOf(
            """
            CREATE TABLE IF NOT EXISTS `habit_completion_logs` (
                `id` TEXT NOT NULL,
                `habitId` TEXT NOT NULL,
                `scheduledDueTimestamp` INTEGER,
                `actualActionTimestamp` INTEGER NOT NULL,
                `status` TEXT NOT NULL,
                `sourceDevice` TEXT NOT NULL DEFAULT 'android_local',
                PRIMARY KEY(`id`),
                FOREIGN KEY(`habitId`) REFERENCES `habits`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
            "CREATE INDEX IF NOT EXISTS `index_habit_completion_logs_habitId` ON `habit_completion_logs` (`habitId`)",
            "CREATE INDEX IF NOT EXISTS `index_habit_completion_logs_habitId_actualActionTimestamp` ON `habit_completion_logs` (`habitId`, `actualActionTimestamp`)",
        )

        private val MIGRATION_4_5_STATEMENTS = listOf(
            "ALTER TABLE habits ADD COLUMN isReminderEnabled INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE habits ADD COLUMN customReminderMessage TEXT",
        )

        /** Non-destructive v1 -> v2 migration defaulting legacy V0.2/V0.3 rows to `"Every 1 day"`. */
        val MIGRATION_1_2: Migration = sqlMigration(1, 2, MIGRATION_1_2_STATEMENTS)

        /** Non-destructive v2 -> v3 migration adding empty prescheduled day/time strings to existing rows. */
        val MIGRATION_2_3: Migration = sqlMigration(2, 3, MIGRATION_2_3_STATEMENTS)

        /** Non-destructive v3 -> v4 migration creating the append-only `habit_completion_logs` table. */
        val MIGRATION_3_4: Migration = sqlMigration(3, 4, MIGRATION_3_4_STATEMENTS)

        /** Non-destructive v4 -> v5 migration adding reminder toggle and optional custom message columns. */
        val MIGRATION_4_5: Migration = sqlMigration(4, 5, MIGRATION_4_5_STATEMENTS)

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
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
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
