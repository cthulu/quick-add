package nl.freshlytyped.keepquickadd

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import nl.freshlytyped.keepquickadd.calendar.CalendarQuickAddActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class MainActivityTest {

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
    fun `launcher opens onboarding and finishes when onboarding is incomplete`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()

        val intent = shadowOf(activity).nextStartedActivity
        assertEquals(OnboardingActivity::class.java.name, intent.component?.className)
        assertTrue(activity.isFinishing)
    }

    @Test
    fun `launcher opens calendar quick add and finishes when onboarding is complete`() {
        AppSettings(context).onboardingCompleted = true
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()

        val intent = shadowOf(activity).nextStartedActivity
        assertEquals(CalendarQuickAddActivity::class.java.name, intent.component?.className)
        assertTrue(activity.isFinishing)
    }
}
