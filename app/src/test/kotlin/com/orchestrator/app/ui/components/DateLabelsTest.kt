package com.orchestrator.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

class DateLabelsTest {
    private val today = LocalDate.of(2026, 12, 4) // Friday

    @Test
    fun `friendly dates`() {
        val l = Locale.US
        assertEquals("Today", DateLabels.friendlyDate(today, today, l))
        assertEquals("Tomorrow", DateLabels.friendlyDate(today.plusDays(1), today, l))
        assertEquals("Yesterday", DateLabels.friendlyDate(today.minusDays(1), today, l))
        assertEquals("Wed", DateLabels.friendlyDate(today.plusDays(5), today, l))
        assertEquals("Dec 25", DateLabels.friendlyDate(LocalDate.of(2026, 12, 25), today, l))
        assertEquals("Jan 2, 2027", DateLabels.friendlyDate(LocalDate.of(2027, 1, 2), today, l))
    }

    @Test
    fun `times and overdue`() {
        assertEquals("9:05 AM", DateLabels.friendlyTime(LocalTime.of(9, 5), false, Locale.US))
        assertEquals("21:30", DateLabels.friendlyTime(LocalTime.of(21, 30), true, Locale.US))
        assertNull(DateLabels.overdueLabel(today, today))
        assertEquals("1 day overdue", DateLabels.overdueLabel(today.minusDays(1), today))
        assertEquals("3 days overdue", DateLabels.overdueLabel(today.minusDays(3), today))
    }
}
