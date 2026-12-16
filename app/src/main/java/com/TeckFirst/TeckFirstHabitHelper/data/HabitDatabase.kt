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

@Database(
    entities = [HabitEntity::class],
    version = 3,
    exportSchema = false,
)
@TypeConverters(HabitTypeConverters::class)
abstract class HabitDatabase : RoomDatabase() {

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

        val MIGRATION_1_2: Migration = sqlMigration(1, 2, MIGRATION_1_2_STATEMENTS)
        val MIGRATION_2_3: Migration = sqlMigration(2, 3, MIGRATION_2_3_STATEMENTS)

        @Volatile
        private var instance: HabitDatabase? = null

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
