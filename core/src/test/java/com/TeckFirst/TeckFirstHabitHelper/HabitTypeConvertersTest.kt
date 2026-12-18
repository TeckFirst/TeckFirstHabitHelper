package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.data.HabitTypeConverters
import com.TeckFirst.TeckFirstHabitHelper.domain.CompletionStatus
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [HabitTypeConverters] verifying lossless CSV round-tripping of [IntervalUnit],
 * canonical weekday ordering for `Set<DayOfWeek>`, chronological deduplication for `List<LocalTime>`,
 * and safe fallback when deserializing unrecognized enum strings.
 */
class HabitTypeConvertersTest {

    private val converters = HabitTypeConverters()

    @Test
    fun intervalUnit_roundTripsAllEnumValuesIncludingPrescheduled() {
        IntervalUnit.entries.forEach { unit ->
            val serialized = converters.fromIntervalUnit(unit)
            val deserialized = converters.toIntervalUnit(serialized)
            assertEquals(unit, deserialized)
        }
        assertEquals(IntervalUnit.DAYS, converters.toIntervalUnit("UNKNOWN_VALUE"))
    }

    @Test
    fun dayOfWeekSet_roundTripsEmptySubsetAndAllSevenDaysInCanonicalOrder() {
        assertEquals("", converters.fromDayOfWeekSet(emptySet()))
        assertTrue(converters.toDayOfWeekSet("").isEmpty())

        val mwf = setOf(DayOfWeek.FRIDAY, DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY)
        val serializedMwf = converters.fromDayOfWeekSet(mwf)
        assertEquals("MONDAY,WEDNESDAY,FRIDAY", serializedMwf)
        assertEquals(
            setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
            converters.toDayOfWeekSet(serializedMwf),
        )

        val allDays = DayOfWeek.entries.toSet()
        val serializedAll = converters.fromDayOfWeekSet(allDays)
        assertEquals(allDays, converters.toDayOfWeekSet(serializedAll))
    }

    @Test
    fun localTimeList_roundTripsSortedAndDeduplicated() {
        assertEquals("", converters.fromLocalTimeList(emptyList()))
        assertTrue(converters.toLocalTimeList("").isEmpty())

        val input = listOf(
            LocalTime(18, 0),
            LocalTime(8, 0),
            LocalTime(8, 0),
            LocalTime(12, 30),
            LocalTime(0, 5),
        )
        val serialized = converters.fromLocalTimeList(input)
        assertEquals("00:05,08:00,12:30,18:00", serialized)
        assertEquals(
            listOf(
                LocalTime(0, 5),
                LocalTime(8, 0),
                LocalTime(12, 30),
                LocalTime(18, 0),
            ),
            converters.toLocalTimeList(serialized),
        )
    }

    @Test
    fun completionStatus_roundTripsAllValuesAndFallsBackSafely() {
        CompletionStatus.entries.forEach { status ->
            val serialized = converters.fromCompletionStatus(status)
            val deserialized = converters.toCompletionStatus(serialized)
            assertEquals(status, deserialized)
        }
        assertEquals(CompletionStatus.COMPLETED_ON_TIME, converters.toCompletionStatus("UNKNOWN_STATUS"))
    }

    @Test
    fun habitEndType_roundTripsAllValuesAndFallsBackToOngoing() {
        com.TeckFirst.TeckFirstHabitHelper.domain.HabitEndType.entries.forEach { endType ->
            val serialized = converters.fromHabitEndType(endType)
            val deserialized = converters.toHabitEndType(serialized)
            assertEquals(endType, deserialized)
        }
        assertEquals(
            com.TeckFirst.TeckFirstHabitHelper.domain.HabitEndType.ONGOING,
            converters.toHabitEndType("UNRECOGNIZED"),
        )
    }
}
