package nl.freshlytyped.keepquickadd

import android.content.Context
import android.content.Intent
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.viewpager2.widget.ViewPager2
import nl.freshlytyped.keepquickadd.calendar.CalendarQuickAddActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
class OnboardingActivityTest {

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @After
    fun tearDown() {
        context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun `onboarding shows three pages and animated indicators`() {
        val activity = Robolectric.buildActivity(OnboardingActivity::class.java).setup().get()

        val pager = activity.findViewById<ViewPager2>(R.id.onboardingPager)
        val indicators = activity.findViewById<LinearLayout>(R.id.onboardingIndicators)

        assertEquals(3, pager.adapter?.itemCount)
        assertEquals(3, indicators.childCount)
        assertEquals(
            activity.getString(R.string.onboarding_next),
            activity.findViewById<Button>(R.id.onboardingNext).text.toString()
        )
    }

    @Test
    fun `get started completes onboarding and opens quick add`() {
        val activity = Robolectric.buildActivity(OnboardingActivity::class.java).setup().get()
        activity.findViewById<ViewPager2>(R.id.onboardingPager).setCurrentItem(2, false)

        activity.findViewById<Button>(R.id.onboardingNext).performClick()

        assertTrue(AppSettings(context).onboardingCompleted)
        assertTrue(activity.isFinishing)
        assertEquals(
            CalendarQuickAddActivity::class.java.name,
            shadowOf(activity).nextStartedActivity?.component?.className
        )
    }

    @Test
    fun `replay completion does not open quick add`() {
        val intent = Intent(context, OnboardingActivity::class.java).putExtra(
            OnboardingActivity.EXTRA_OPEN_QUICK_ADD,
            false
        )
        val activity = Robolectric.buildActivity(OnboardingActivity::class.java, intent).setup().get()

        activity.findViewById<Button>(R.id.onboardingSkip).performClick()

        assertTrue(AppSettings(context).onboardingCompleted)
        assertTrue(activity.isFinishing)
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    @Test
    fun `demo input recognizes the date and time`() {
        val activity = Robolectric.buildActivity(OnboardingActivity::class.java).setup().get()
        activity.findViewById<ViewPager2>(R.id.onboardingPager).setCurrentItem(2, false)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val input = activity.findViewById<EditText>(R.id.etOnboardingDemoInput)
        assertNotNull(input)
        input.setText("Lunch tomorrow at 3pm")

        val summary = activity.findViewById<TextView>(R.id.tvOnboardingDemoSummary)
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline) {
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            if (summary.text.toString().contains("Tomorrow")) break
            Thread.sleep(25)
        }

        assertTrue(summary.text.toString(), summary.text.toString().contains("Tomorrow"))
        assertTrue(summary.text.toString(), summary.text.toString().contains("3:00"))
    }
}
