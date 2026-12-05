package com.orchestrator.app.ui.todos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class QuickAddParserTest {

    private val today = LocalDate.of(2026, 12, 4) // Friday
    private val noon = LocalTime.NOON

    private fun parse(s: String) = QuickAddParser.parse(s, today, noon)

    @Test
    fun noDateWords() {
        val p = parse("Buy milk")
        assertEquals("Buy milk", p.title)
        assertNull(p.date)
        assertFalse(p.recognized)
    }

    @Test
    fun todayAndTomorrow() {
        assertEquals(today, parse("Pay rent today").date)
        assertEquals("Pay rent", parse("Pay rent today").title)
        assertEquals(today.plusDays(1), parse("Pay rent tomorrow").date)
        assertEquals(today.plusDays(1), parse("Pay rent tmr").date)
        assertEquals("Pay rent", parse("Pay rent due tomorrow").title)
    }

    @Test
    fun onlyTrailingWordsAreParsed() {
        val p = parse("Today show tickets")
        assertEquals("Today show tickets", p.title)
        assertNull(p.date)
    }

    @Test
    fun aSingleDateWordIsATitle() {
        assertEquals("Tomorrow", parse("Tomorrow").title)
        assertNull(parse("Tomorrow").date)
    }

    @Test
    fun weekdays_nextOccurrenceNeverToday() {
        assertEquals(LocalDate.of(2026, 12, 7), parse("Call mom monday").date)
        assertEquals(LocalDate.of(2026, 12, 7), parse("Call mom mon").date)
        assertEquals(LocalDate.of(2026, 12, 11), parse("Call mom fri").date) // today is Friday
        assertEquals(LocalDate.of(2026, 12, 8), parse("Dentist next tuesday").date)
        assertEquals("Dentist", parse("Dentist next tuesday").title)
        assertEquals("Call mom", parse("Call mom on wed").title)
    }

    @Test
    fun timeWithDate() {
        val p = parse("Call mom fri 5pm")
        assertEquals("Call mom", p.title)
        assertEquals(LocalDate.of(2026, 12, 11), p.date)
        assertEquals(LocalTime.of(17, 0), p.time)
        assertEquals("Call mom ".length, p.matchStart)

        val q = parse("Standup tomorrow at 9:30am")
        assertEquals("Standup", q.title)
        assertEquals(LocalTime.of(9, 30), q.time)

        val r = parse("Report 17:00 today")
        assertEquals("Report", r.title)
        assertEquals(today, r.date)
        assertEquals(LocalTime.of(17, 0), r.time)
    }

    @Test
    fun timeAlone_isTodayOrTomorrow() {
        assertEquals(today, parse("Gym 6pm").date)
        assertEquals(today.plusDays(1), parse("Gym 7am").date)
        assertEquals(LocalTime.of(19, 0), parse("Gym at 7 pm").time)
    }

    @Test
    fun timeParsing() {
        assertEquals(LocalTime.of(0, 0), QuickAddParser.parseTime("12am"))
        assertEquals(LocalTime.of(12, 15), QuickAddParser.parseTime("12:15pm"))
        assertEquals(LocalTime.of(23, 59), QuickAddParser.parseTime("23:59"))
        assertNull(QuickAddParser.parseTime("13pm"))
        assertNull(QuickAddParser.parseTime("24:00"))
        assertNull(QuickAddParser.parseTime("2026"))
    }
}
