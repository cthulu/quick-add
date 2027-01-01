package nl.freshlytyped.keepquickadd

import android.content.Context
import android.widget.Button
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.appbar.MaterialToolbar
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class SettingsActivityTest {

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
    fun `settings shows QuickAdd header`() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        val toolbar = controller.get().findViewById<MaterialToolbar>(R.id.settingsToolbar)

        assertEquals("QuickAdd", toolbar.title.toString())
    }

    @Test
    fun `show onboarding again launches a replay without opening quick add`() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        val activity = controller.get()

        activity.findViewById<Button>(R.id.btnShowOnboarding).performClick()

        val intent = shadowOf(activity).nextStartedActivity
        assertEquals(OnboardingActivity::class.java.name, intent.component?.className)
        assertFalse(intent.getBooleanExtra(OnboardingActivity.EXTRA_OPEN_QUICK_ADD, true))
    }

    @Test
    fun `stopping settings saves blank PubNub keys`() {
        assumeTrue(AppFeatures.keepEnabled)
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        val activity = controller.get()
        activity.findViewById<EditText>(R.id.etPublishKey).setText("")
        activity.findViewById<EditText>(R.id.etSubscribeKey).setText("   ")

        controller.stop()

        val settings = AppSettings(activity)
        assertEquals("", settings.publishKey)
        assertEquals("", settings.subscribeKey)
    }

    @Test
    fun `leaving settings closes and saves when PubNub keys are blank`() {
        assumeTrue(AppFeatures.keepEnabled)
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        val activity = controller.get()
        activity.findViewById<EditText>(R.id.etPublishKey).setText("")
        activity.findViewById<EditText>(R.id.etSubscribeKey).setText("")

        activity.onSupportNavigateUp()
        controller.stop()

        assertTrue(activity.isFinishing)
        val settings = AppSettings(activity)
        assertEquals("", settings.publishKey)
        assertEquals("", settings.subscribeKey)
    }
}
