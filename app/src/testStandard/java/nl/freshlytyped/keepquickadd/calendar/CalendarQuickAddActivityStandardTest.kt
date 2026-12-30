package nl.freshlytyped.keepquickadd.calendar

import android.app.Activity
import android.widget.EditText
import android.view.View
import nl.freshlytyped.keepquickadd.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CalendarQuickAddActivityStandardTest {

    @Test
    fun `unresolved input remains calendar only`() {
        val activity = Robolectric.buildActivity(CalendarQuickAddActivity::class.java).setup().get()
        clearStartedActivities(activity)
        val input = activity.findViewById<EditText>(R.id.etEventInput)

        input.setText("buy milk")
        assertNull(currentDraft(activity))
        activity.findViewById<View>(R.id.btnSave).performClick()

        assertEquals("Please include a date/time", ShadowToast.getTextOfLatestToast())
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    private fun currentDraft(activity: CalendarQuickAddActivity): CalendarEventDraft? =
        activity.javaClass.getDeclaredField("currentDraft").apply { isAccessible = true }
            .get(activity) as CalendarEventDraft?

    private fun clearStartedActivities(activity: Activity) {
        while (shadowOf(activity).nextStartedActivity != null) {
            // Discard permission and other setup intents before testing submission.
        }
    }
}
