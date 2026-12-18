package com.TeckFirst.TeckFirstHabitHelper

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import com.TeckFirst.TeckFirstHabitHelper.data.HabitDatabase
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * Host-JVM SQLite verification of [HabitDatabase.MIGRATION_1_2] (v1 -> v2) and
 * [HabitDatabase.MIGRATION_2_3] (v2 -> v3).
 *
 * Seeds exact historical Room schemas into an in-memory SQLite database, executes the real
 * migrations, and verifies both `PRAGMA table_info` column specs and preserved row data
 * without requiring an Android emulator.
 */
class HabitDatabaseMigrationTest {

    @Test
    fun migration1To2_preservesExistingHabitsAndDefaultsIntervalTo1Day() = runTest {
        // Use an in-memory JDBC SQLite database so schema migrations run fast in local unit tests.
        DriverManager.getConnection("jdbc:sqlite::memory:").use { jdbcConnection ->
            jdbcConnection.createStatement().use { stmt ->
                // Exact V1 (V0.3) Room schema for table `habits`
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS `habits` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `lastCompletedEpochDay` INTEGER,
                        `completedCount` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `isDeleted` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )

                // Seed two V0.3 rows (one active, one soft-deleted)
                stmt.execute(
                    """
                    INSERT INTO habits (id, title, lastCompletedEpochDay, completedCount, updatedAt, isDeleted)
                    VALUES ('uuid-1', 'Daily Walk', 20619, 12, 1781500000000, 0)
                    """.trimIndent(),
                )
                stmt.execute(
                    """
                    INSERT INTO habits (id, title, lastCompletedEpochDay, completedCount, updatedAt, isDeleted)
                    VALUES ('uuid-2', 'Archived Stretch', NULL, 3, 1781400000000, 1)
                    """.trimIndent(),
                )
            }

            // Execute Room's real MIGRATION_1_2 against the SQLite database
            HabitDatabase.MIGRATION_1_2.migrate(JdbcSQLiteConnection(jdbcConnection))

            // Verify Room V2 schema columns, nullability, and SQLite default values
            val columns = mutableMapOf<String, ColumnSpec>()
            jdbcConnection.createStatement().use { stmt ->
                stmt.executeQuery("PRAGMA table_info(habits)").use { rs ->
                    while (rs.next()) {
                        columns[rs.getString("name")] = ColumnSpec(
                            type = rs.getString("type"),
                            notNull = rs.getInt("notnull") == 1,
                            defaultValue = rs.getString("dflt_value"),
                        )
                    }
                }
            }
            assertEquals(ColumnSpec("INTEGER", notNull = true, defaultValue = "1"), columns["intervalValue"])
            assertEquals(ColumnSpec("TEXT", notNull = true, defaultValue = "'DAYS'"), columns["intervalUnit"])
            assertEquals(ColumnSpec("INTEGER", notNull = false, defaultValue = null), columns["lastCompletedTimestamp"])
            assertEquals(ColumnSpec("INTEGER", notNull = false, defaultValue = null), columns["nextDueTimestamp"])

            // Verify existing rows are preserved intact with V0.4 defaults applied
            jdbcConnection.createStatement().use { stmt ->
                stmt.executeQuery(
                    """
                    SELECT id, title, lastCompletedEpochDay, completedCount, updatedAt, isDeleted,
                           intervalValue, intervalUnit, lastCompletedTimestamp, nextDueTimestamp
                    FROM habits
                    ORDER BY id ASC
                    """.trimIndent(),
                ).use { rs ->
                    assertTrue(rs.next())
                    assertEquals("uuid-1", rs.getString("id"))
                    assertEquals("Daily Walk", rs.getString("title"))
                    assertEquals(20619L, rs.getLong("lastCompletedEpochDay"))
                    assertEquals(12, rs.getInt("completedCount"))
                    assertEquals(1781500000000L, rs.getLong("updatedAt"))
                    assertEquals(0, rs.getInt("isDeleted"))
                    assertEquals(1, rs.getInt("intervalValue"))
                    assertEquals(IntervalUnit.DAYS.name, rs.getString("intervalUnit"))
                    assertNull(rs.getObject("lastCompletedTimestamp"))
                    assertNull(rs.getObject("nextDueTimestamp"))

                    assertTrue(rs.next())
                    assertEquals("uuid-2", rs.getString("id"))
                    assertEquals("Archived Stretch", rs.getString("title"))
                    assertNull(rs.getObject("lastCompletedEpochDay"))
                    assertEquals(3, rs.getInt("completedCount"))
                    assertEquals(1781400000000L, rs.getLong("updatedAt"))
                    assertEquals(1, rs.getInt("isDeleted"))
                    assertEquals(1, rs.getInt("intervalValue"))
                    assertEquals(IntervalUnit.DAYS.name, rs.getString("intervalUnit"))
                    assertNull(rs.getObject("lastCompletedTimestamp"))
                    assertNull(rs.getObject("nextDueTimestamp"))

                    assertFalse(rs.next())
                }
            }
        }
    }

    @Test
    fun migration2To3_preservesExistingV04HabitsAndDefaultsScheduledColumns() = runTest {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { jdbcConnection ->
            jdbcConnection.createStatement().use { stmt ->
                // Exact V2 (V0.4) Room schema for table `habits`
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS `habits` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `lastCompletedEpochDay` INTEGER,
                        `completedCount` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `isDeleted` INTEGER NOT NULL,
                        `intervalValue` INTEGER NOT NULL DEFAULT 1,
                        `intervalUnit` TEXT NOT NULL DEFAULT 'DAYS',
                        `lastCompletedTimestamp` INTEGER,
                        `nextDueTimestamp` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )

                // Seed V0.4 habits (a 3-day habit and a 7-hour habit)
                stmt.execute(
                    """
                    INSERT INTO habits (
                        id, title, lastCompletedEpochDay, completedCount, updatedAt, isDeleted,
                        intervalValue, intervalUnit, lastCompletedTimestamp, nextDueTimestamp
                    ) VALUES (
                        'uuid-days', 'Strength Training', 20619, 6, 1781500000000, 0,
                        3, 'DAYS', 1781500000000, 1781740800000
                    )
                    """.trimIndent(),
                )
                stmt.execute(
                    """
                    INSERT INTO habits (
                        id, title, lastCompletedEpochDay, completedCount, updatedAt, isDeleted,
                        intervalValue, intervalUnit, lastCompletedTimestamp, nextDueTimestamp
                    ) VALUES (
                        'uuid-hours', 'Hydrate', 20619, 14, 1781510000000, 0,
                        7, 'HOURS', 1781510000000, 1781535200000
                    )
                    """.trimIndent(),
                )
            }

            // Execute Room's real MIGRATION_2_3
            HabitDatabase.MIGRATION_2_3.migrate(JdbcSQLiteConnection(jdbcConnection))

            // Verify new V3 schema columns, nullability, and SQLite defaults
            val columns = mutableMapOf<String, ColumnSpec>()
            jdbcConnection.createStatement().use { stmt ->
                stmt.executeQuery("PRAGMA table_info(habits)").use { rs ->
                    while (rs.next()) {
                        columns[rs.getString("name")] = ColumnSpec(
                            type = rs.getString("type"),
                            notNull = rs.getInt("notnull") == 1,
                            defaultValue = rs.getString("dflt_value"),
                        )
                    }
                }
            }
            assertEquals(ColumnSpec("TEXT", notNull = true, defaultValue = "''"), columns["scheduledDays"])
            assertEquals(ColumnSpec("TEXT", notNull = true, defaultValue = "''"), columns["scheduledTimes"])

            // Verify existing rows and V0.4 fields are intact with empty schedule defaults
            jdbcConnection.createStatement().use { stmt ->
                stmt.executeQuery(
                    """
                    SELECT id, title, intervalValue, intervalUnit, completedCount,
                           lastCompletedTimestamp, nextDueTimestamp, scheduledDays, scheduledTimes
                    FROM habits
                    ORDER BY id ASC
                    """.trimIndent(),
                ).use { rs ->
                    assertTrue(rs.next())
                    assertEquals("uuid-days", rs.getString("id"))
                    assertEquals("Strength Training", rs.getString("title"))
                    assertEquals(3, rs.getInt("intervalValue"))
                    assertEquals(IntervalUnit.DAYS.name, rs.getString("intervalUnit"))
                    assertEquals(6, rs.getInt("completedCount"))
                    assertEquals(1781500000000L, rs.getLong("lastCompletedTimestamp"))
                    assertEquals(1781740800000L, rs.getLong("nextDueTimestamp"))
                    assertEquals("", rs.getString("scheduledDays"))
                    assertEquals("", rs.getString("scheduledTimes"))

                    assertTrue(rs.next())
                    assertEquals("uuid-hours", rs.getString("id"))
                    assertEquals("Hydrate", rs.getString("title"))
                    assertEquals(7, rs.getInt("intervalValue"))
                    assertEquals(IntervalUnit.HOURS.name, rs.getString("intervalUnit"))
                    assertEquals(14, rs.getInt("completedCount"))
                    assertEquals("", rs.getString("scheduledDays"))
                    assertEquals("", rs.getString("scheduledTimes"))

                    assertFalse(rs.next())
                }
            }
        }
    }

    @Test
    fun migration3To4_createsHabitCompletionLogsTableAndPreservesV05Habits() = runTest {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { jdbcConnection ->
            jdbcConnection.createStatement().use { stmt ->
                // Enable foreign key enforcement in SQLite so we also verify the FK constraint works post-migration.
                stmt.execute("PRAGMA foreign_keys = ON")

                // Exact V3 (V0.5) Room schema for table `habits`
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS `habits` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `lastCompletedEpochDay` INTEGER,
                        `completedCount` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `isDeleted` INTEGER NOT NULL,
                        `intervalValue` INTEGER NOT NULL DEFAULT 1,
                        `intervalUnit` TEXT NOT NULL DEFAULT 'DAYS',
                        `lastCompletedTimestamp` INTEGER,
                        `nextDueTimestamp` INTEGER,
                        `scheduledDays` TEXT NOT NULL DEFAULT '',
                        `scheduledTimes` TEXT NOT NULL DEFAULT '',
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )

                // Seed a V0.5 prescheduled habit row to verify zero data loss
                stmt.execute(
                    """
                    INSERT INTO habits (
                        id, title, lastCompletedEpochDay, completedCount, updatedAt, isDeleted,
                        intervalValue, intervalUnit, lastCompletedTimestamp, nextDueTimestamp,
                        scheduledDays, scheduledTimes
                    ) VALUES (
                        'uuid-presched', 'Take Vitamins', 20619, 9, 1781520000000, 0,
                        1, 'PRESCHEDULED', 1781520000000, 1781546400000,
                        'MONDAY,WEDNESDAY,FRIDAY', '08:00,18:00'
                    )
                    """.trimIndent(),
                )
            }

            // Execute Room's real MIGRATION_3_4
            HabitDatabase.MIGRATION_3_4.migrate(JdbcSQLiteConnection(jdbcConnection))

            // Verify new `habit_completion_logs` schema columns, nullability, and defaults
            val columns = mutableMapOf<String, ColumnSpec>()
            jdbcConnection.createStatement().use { stmt ->
                stmt.executeQuery("PRAGMA table_info(habit_completion_logs)").use { rs ->
                    while (rs.next()) {
                        columns[rs.getString("name")] = ColumnSpec(
                            type = rs.getString("type"),
                            notNull = rs.getInt("notnull") == 1,
                            defaultValue = rs.getString("dflt_value"),
                        )
                    }
                }
            }
            assertEquals(ColumnSpec("TEXT", notNull = true, defaultValue = null), columns["id"])
            assertEquals(ColumnSpec("TEXT", notNull = true, defaultValue = null), columns["habitId"])
            assertEquals(ColumnSpec("INTEGER", notNull = false, defaultValue = null), columns["scheduledDueTimestamp"])
            assertEquals(ColumnSpec("INTEGER", notNull = true, defaultValue = null), columns["actualActionTimestamp"])
            assertEquals(ColumnSpec("TEXT", notNull = true, defaultValue = null), columns["status"])
            assertEquals(ColumnSpec("TEXT", notNull = true, defaultValue = "'android_local'"), columns["sourceDevice"])

            // Verify foreign key to `habits(id)` with ON DELETE CASCADE
            var hasExpectedFk = false
            jdbcConnection.createStatement().use { stmt ->
                stmt.executeQuery("PRAGMA foreign_key_list(habit_completion_logs)").use { rs ->
                    while (rs.next()) {
                        if (
                            rs.getString("table") == "habits" &&
                            rs.getString("from") == "habitId" &&
                            rs.getString("to") == "id" &&
                            rs.getString("on_delete") == "CASCADE"
                        ) {
                            hasExpectedFk = true
                        }
                    }
                }
            }
            assertTrue("Expected foreign key from habit_completion_logs.habitId -> habits.id", hasExpectedFk)

            // Verify inserting a completion log uses default sourceDevice and preserves the parent V0.5 habit row
            jdbcConnection.createStatement().use { stmt ->
                stmt.execute(
                    """
                    INSERT INTO habit_completion_logs (id, habitId, scheduledDueTimestamp, actualActionTimestamp, status)
                    VALUES ('log-1', 'uuid-presched', 1781510400000, 1781510700000, 'COMPLETED_LATE')
                    """.trimIndent(),
                )
                stmt.executeQuery(
                    "SELECT id, habitId, scheduledDueTimestamp, actualActionTimestamp, status, sourceDevice FROM habit_completion_logs",
                ).use { rs ->
                    assertTrue(rs.next())
                    assertEquals("log-1", rs.getString("id"))
                    assertEquals("uuid-presched", rs.getString("habitId"))
                    assertEquals(1781510400000L, rs.getLong("scheduledDueTimestamp"))
                    assertEquals(1781510700000L, rs.getLong("actualActionTimestamp"))
                    assertEquals("COMPLETED_LATE", rs.getString("status"))
                    assertEquals("android_local", rs.getString("sourceDevice"))
                    assertFalse(rs.next())
                }
                stmt.executeQuery(
                    "SELECT title, scheduledDays, scheduledTimes, completedCount FROM habits WHERE id = 'uuid-presched'",
                ).use { rs ->
                    assertTrue(rs.next())
                    assertEquals("Take Vitamins", rs.getString("title"))
                    assertEquals("MONDAY,WEDNESDAY,FRIDAY", rs.getString("scheduledDays"))
                    assertEquals("08:00,18:00", rs.getString("scheduledTimes"))
                    assertEquals(9, rs.getInt("completedCount"))
                }
            }
        }
    }

    @Test
    fun migration4To5_addsReminderColumnsAndPreservesV06HabitsAndLogs() = runTest {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { jdbcConnection ->
            jdbcConnection.createStatement().use { stmt ->
                // Exact V4 (V0.6) Room schema for `habits` and `habit_completion_logs`
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS `habits` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `lastCompletedEpochDay` INTEGER,
                        `completedCount` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `isDeleted` INTEGER NOT NULL,
                        `intervalValue` INTEGER NOT NULL DEFAULT 1,
                        `intervalUnit` TEXT NOT NULL DEFAULT 'DAYS',
                        `lastCompletedTimestamp` INTEGER,
                        `nextDueTimestamp` INTEGER,
                        `scheduledDays` TEXT NOT NULL DEFAULT '',
                        `scheduledTimes` TEXT NOT NULL DEFAULT '',
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                stmt.execute(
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
                )
                stmt.execute(
                    """
                    INSERT INTO habits (
                        id, title, lastCompletedEpochDay, completedCount, updatedAt, isDeleted,
                        intervalValue, intervalUnit, lastCompletedTimestamp, nextDueTimestamp,
                        scheduledDays, scheduledTimes
                    ) VALUES (
                        'uuid-v06', 'Daily Walk', 20619, 15, 1781520000000, 0,
                        1, 'DAYS', 1781520000000, 1781568000000, '', ''
                    )
                    """.trimIndent(),
                )
                stmt.execute(
                    """
                    INSERT INTO habit_completion_logs (
                        id, habitId, scheduledDueTimestamp, actualActionTimestamp, status, sourceDevice
                    ) VALUES (
                        'log-v06', 'uuid-v06', 1781481600000, 1781520000000, 'COMPLETED_ON_TIME', 'android_local'
                    )
                    """.trimIndent(),
                )
            }

            // Execute Room's real MIGRATION_4_5
            HabitDatabase.MIGRATION_4_5.migrate(JdbcSQLiteConnection(jdbcConnection))

            // Verify new V5 reminder columns, nullability, and SQLite defaults
            val columns = mutableMapOf<String, ColumnSpec>()
            jdbcConnection.createStatement().use { stmt ->
                stmt.executeQuery("PRAGMA table_info(habits)").use { rs ->
                    while (rs.next()) {
                        columns[rs.getString("name")] = ColumnSpec(
                            type = rs.getString("type"),
                            notNull = rs.getInt("notnull") == 1,
                            defaultValue = rs.getString("dflt_value"),
                        )
                    }
                }
            }
            assertEquals(ColumnSpec("INTEGER", notNull = true, defaultValue = "0"), columns["isReminderEnabled"])
            assertEquals(ColumnSpec("TEXT", notNull = false, defaultValue = null), columns["customReminderMessage"])

            // Verify existing V0.6 habit and completion log are intact with reminder defaults applied
            jdbcConnection.createStatement().use { stmt ->
                stmt.executeQuery(
                    """
                    SELECT id, title, completedCount, isReminderEnabled, customReminderMessage
                    FROM habits
                    WHERE id = 'uuid-v06'
                    """.trimIndent(),
                ).use { rs ->
                    assertTrue(rs.next())
                    assertEquals("uuid-v06", rs.getString("id"))
                    assertEquals("Daily Walk", rs.getString("title"))
                    assertEquals(15, rs.getInt("completedCount"))
                    assertEquals(0, rs.getInt("isReminderEnabled"))
                    assertNull(rs.getObject("customReminderMessage"))
                    assertFalse(rs.next())
                }
                stmt.executeQuery("SELECT COUNT(*) AS cnt FROM habit_completion_logs WHERE habitId = 'uuid-v06'").use { rs ->
                    assertTrue(rs.next())
                    assertEquals(1, rs.getInt("cnt"))
                }
            }
        }
    }

    @Test
    fun migration5To6_addsTemporaryHabitColumnsAndDefaultsExistingToOngoing() = runTest {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { jdbcConnection ->
            jdbcConnection.createStatement().use { stmt ->
                // Exact V5 (V0.7–V0.9.1) Room schema for `habits`
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS `habits` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `lastCompletedEpochDay` INTEGER,
                        `completedCount` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `isDeleted` INTEGER NOT NULL,
                        `intervalValue` INTEGER NOT NULL DEFAULT 1,
                        `intervalUnit` TEXT NOT NULL DEFAULT 'DAYS',
                        `lastCompletedTimestamp` INTEGER,
                        `nextDueTimestamp` INTEGER,
                        `scheduledDays` TEXT NOT NULL DEFAULT '',
                        `scheduledTimes` TEXT NOT NULL DEFAULT '',
                        `isReminderEnabled` INTEGER NOT NULL DEFAULT 0,
                        `customReminderMessage` TEXT,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                stmt.execute(
                    """
                    INSERT INTO habits (
                        id, title, lastCompletedEpochDay, completedCount, updatedAt, isDeleted,
                        intervalValue, intervalUnit, lastCompletedTimestamp, nextDueTimestamp,
                        scheduledDays, scheduledTimes, isReminderEnabled, customReminderMessage
                    ) VALUES (
                        'uuid-v091', 'Evening Walk', 20619, 22, 1781520000000, 0,
                        1, 'DAYS', 1781520000000, 1781568000000, '', '', 1, 'Fresh air time!'
                    )
                    """.trimIndent(),
                )
            }

            // Execute Room's real MIGRATION_5_6
            HabitDatabase.MIGRATION_5_6.migrate(JdbcSQLiteConnection(jdbcConnection))

            // Verify new V6 temporary habit columns, nullability, and SQLite defaults
            val columns = mutableMapOf<String, ColumnSpec>()
            jdbcConnection.createStatement().use { stmt ->
                stmt.executeQuery("PRAGMA table_info(habits)").use { rs ->
                    while (rs.next()) {
                        columns[rs.getString("name")] = ColumnSpec(
                            type = rs.getString("type"),
                            notNull = rs.getInt("notnull") == 1,
                            defaultValue = rs.getString("dflt_value"),
                        )
                    }
                }
            }
            assertEquals(ColumnSpec("TEXT", notNull = true, defaultValue = "'ongoing'"), columns["endType"])
            assertEquals(ColumnSpec("INTEGER", notNull = false, defaultValue = null), columns["targetSessions"])
            assertEquals(ColumnSpec("INTEGER", notNull = false, defaultValue = null), columns["endDateEpochDay"])
            assertEquals(ColumnSpec("INTEGER", notNull = true, defaultValue = "0"), columns["makeUpPendingCount"])

            // Verify existing V0.9.1 habit is intact and defaults to ongoing
            jdbcConnection.createStatement().use { stmt ->
                stmt.executeQuery(
                    """
                    SELECT id, title, completedCount, isReminderEnabled, customReminderMessage,
                           endType, targetSessions, endDateEpochDay, makeUpPendingCount
                    FROM habits
                    WHERE id = 'uuid-v091'
                    """.trimIndent(),
                ).use { rs ->
                    assertTrue(rs.next())
                    assertEquals("uuid-v091", rs.getString("id"))
                    assertEquals("Evening Walk", rs.getString("title"))
                    assertEquals(22, rs.getInt("completedCount"))
                    assertEquals(1, rs.getInt("isReminderEnabled"))
                    assertEquals("Fresh air time!", rs.getString("customReminderMessage"))
                    assertEquals("ongoing", rs.getString("endType"))
                    assertNull(rs.getObject("targetSessions"))
                    assertNull(rs.getObject("endDateEpochDay"))
                    assertEquals(0, rs.getInt("makeUpPendingCount"))
                    assertFalse(rs.next())
                }
            }
        }
    }

    private data class ColumnSpec(
        val type: String,
        val notNull: Boolean,
        val defaultValue: String?,
    )

    /** Minimal [SQLiteConnection] adapter bridging JVM JDBC into Room's `Migration.migrate(SQLiteConnection)`. */
    private class JdbcSQLiteConnection(
        private val connection: Connection,
    ) : SQLiteConnection {
        override fun prepare(sql: String): SQLiteStatement = JdbcExecOnlyStatement(connection, sql)
        override fun close() = connection.close()
    }

    /** Executes DDL statements via `step()`; binding/column accessors are unused by schema migrations. */
    private class JdbcExecOnlyStatement(
        private val connection: Connection,
        private val sql: String,
    ) : SQLiteStatement {
        override fun step(): Boolean {
            connection.createStatement().use { it.execute(sql) }
            return false
        }

        override fun close() = Unit
        override fun reset() = Unit
        override fun clearBindings() = Unit
        override fun bindBlob(index: Int, value: ByteArray) = throw UnsupportedOperationException()
        override fun bindDouble(index: Int, value: Double) = throw UnsupportedOperationException()
        override fun bindLong(index: Int, value: Long) = throw UnsupportedOperationException()
        override fun bindText(index: Int, value: String) = throw UnsupportedOperationException()
        override fun bindNull(index: Int) = throw UnsupportedOperationException()
        override fun getBlob(index: Int): ByteArray = throw UnsupportedOperationException()
        override fun getDouble(index: Int): Double = throw UnsupportedOperationException()
        override fun getLong(index: Int): Long = throw UnsupportedOperationException()
        override fun getText(index: Int): String = throw UnsupportedOperationException()
        override fun isNull(index: Int): Boolean = throw UnsupportedOperationException()
        override fun getColumnCount(): Int = 0
        override fun getColumnName(index: Int): String = throw UnsupportedOperationException()
        override fun getColumnType(index: Int): Int = throw UnsupportedOperationException()
    }
}
