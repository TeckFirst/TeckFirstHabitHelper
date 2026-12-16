package com.TeckFirst.TeckFirstHabitHelper

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import com.TeckFirst.TeckFirstHabitHelper.data.HabitDatabase
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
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
    fun migration1To2_preservesExistingHabitsAndDefaultsIntervalTo1Day() {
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
    fun migration2To3_preservesExistingV04HabitsAndDefaultsScheduledColumns() {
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
