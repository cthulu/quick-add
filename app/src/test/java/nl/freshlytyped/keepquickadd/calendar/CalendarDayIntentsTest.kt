package nl.freshlytyped.keepquickadd.calendar

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CalendarDayIntentsTest {

    @Test
    fun `view day intent targets the day start on the calendar time uri`() {
        val dayStartMillis = 1_731_574_800_000L
        val intent = CalendarDayIntents.viewDayIntent(dayStartMillis)

        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("content://com.android.calendar/time/$dayStartMillis", intent.data.toString())
    }
}
