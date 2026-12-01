package com.sc.biap.reminders

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test

class WeeklyReminderTest {
    private val ist = TimeZone.getTimeZone("Asia/Kolkata")
    private val hour = 3_600_000L

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0): Long = Calendar.getInstance(ist).apply {
        clear()
        set(y, m - 1, d, h, min)
    }.timeInMillis

    @Test fun nextMondayTen() {
        // Sunday 29 Nov 2026 10:45 -> Monday 30 Nov 10:00
        assertEquals(23 * hour + 15 * 60_000, WeeklyReminder.millisUntilNext(at(2026, 11, 29, 10, 45), ist))
        // Monday 09:00 -> same day 10:00
        assertEquals(hour, WeeklyReminder.millisUntilNext(at(2026, 11, 30, 9), ist))
        // Monday 10:00 exactly -> the following Monday
        assertEquals(7 * 24 * hour, WeeklyReminder.millisUntilNext(at(2026, 11, 30, 10), ist))
    }
}
