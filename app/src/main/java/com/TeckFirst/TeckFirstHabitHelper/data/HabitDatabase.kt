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
    version = 2,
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
