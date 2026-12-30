package nl.freshlytyped.keepquickadd

import nl.freshlytyped.keepquickadd.calendar.CalendarQuickAddActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class MainActivityTest {

    @Test
    fun `launcher opens calendar quick add and finishes`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()

        val intent = shadowOf(activity).nextStartedActivity
        assertEquals(CalendarQuickAddActivity::class.java.name, intent.component?.className)
        assertTrue(activity.isFinishing)
    }
}
