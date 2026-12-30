package nl.freshlytyped.keepquickadd.calendar

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.provider.CalendarContract
import android.widget.EditText
import android.view.View
import androidx.test.core.app.ApplicationProvider
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CalendarQuickAddActivitySubmissionTest {

    private lateinit var mockServer: MockWebServer
    private var originalBaseUrl: String? = null

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
            .edit().clear().commit()

        mockServer = MockWebServer()
        mockServer.start()
        mockServer.enqueue(MockResponse().setResponseCode(200).setBody("[]"))

        val settings = nl.freshlytyped.keepquickadd.AppSettings(context)
        settings.publishKey = "pub-test"
        settings.subscribeKey = "sub-test"
        settings.channel = "shopping-test"

        val baseUrlField = nl.freshlytyped.keepquickadd.AppSettings::class.java
            .getDeclaredField("PUBNUB_BASE_URL")
        baseUrlField.isAccessible = true
        originalBaseUrl = baseUrlField.get(null) as String
        baseUrlField.set(null, mockServer.url("/").toString().trimEnd('/'))
    }

    @After
    fun tearDown() {
        val baseUrlField = nl.freshlytyped.keepquickadd.AppSettings::class.java
            .getDeclaredField("PUBNUB_BASE_URL")
        baseUrlField.isAccessible = true
        baseUrlField.set(null, originalBaseUrl)
        mockServer.shutdown()

        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun `immediate calendar submission does not wait for debounce draft`() {
        val activity = Robolectric.buildActivity(CalendarQuickAddActivity::class.java).setup().get()
        clearStartedActivities(activity)
        val start = ZonedDateTime.of(2026, 12, 31, 15, 0, 0, 0, ZoneId.of("UTC"))
        val parser = RecordingParser(
            ParseResult(
                start = start,
                end = start.plusHours(1),
                titleText = "Lunch",
                state = ParseState.RESOLVED
            )
        )
        installParser(activity, parser)
        val rawInput = "Lunch tomorrow"

        input(activity).setText(rawInput)
        assertNull(currentDraft(activity))
        activity.findViewById<View>(nl.freshlytyped.keepquickadd.R.id.btnSave).performClick()

        assertEquals(listOf(rawInput), parser.inputs)
        val intent = requireNotNull(shadowOf(activity).nextStartedActivity)
        assertEquals(Intent.ACTION_INSERT, intent.action)
        assertEquals(CalendarContract.Events.CONTENT_URI, intent.data)
        assertEquals("Lunch", intent.getStringExtra(CalendarContract.Events.TITLE))
        assertEquals(
            start.toInstant().toEpochMilli(),
            intent.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, 0L)
        )
    }

    @Test
    fun `immediate unresolved submission publishes raw text to Shopping`() {
        val activity = Robolectric.buildActivity(CalendarQuickAddActivity::class.java).setup().get()
        clearStartedActivities(activity)
        val parser = RecordingParser(ParseResult(state = ParseState.NONE))
        installParser(activity, parser)
        val rawInput = "  buy milk  "

        input(activity).setText(rawInput)
        assertNull(currentDraft(activity))
        activity.findViewById<View>(nl.freshlytyped.keepquickadd.R.id.btnSave).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val request = requireNotNull(mockServer.takeRequest(5, TimeUnit.SECONDS))
        assertEquals("POST", request.method)
        val payload = JSONObject(request.body.readUtf8())
        assertEquals("add $rawInput to the list Shopping", payload.getString("message"))
        assertEquals(listOf(rawInput), parser.inputs)
    }

    @Test
    fun `immediate invalid time range shows validation without opening calendar`() {
        val activity = Robolectric.buildActivity(CalendarQuickAddActivity::class.java).setup().get()
        clearStartedActivities(activity)
        val start = ZonedDateTime.of(2026, 12, 31, 15, 0, 0, 0, ZoneId.of("UTC"))
        val parser = RecordingParser(
            ParseResult(
                start = start,
                end = start.minusHours(1),
                state = ParseState.RESOLVED
            )
        )
        installParser(activity, parser)

        input(activity).setText("Invalid range")
        assertNull(currentDraft(activity))
        activity.findViewById<View>(nl.freshlytyped.keepquickadd.R.id.btnSave).performClick()

        assertEquals("End time must be after start time", ShadowToast.getTextOfLatestToast())
        assertNull(shadowOf(activity).nextStartedActivity)
        assertTrue(parser.inputs.isNotEmpty())
    }

    private fun input(activity: Activity): EditText =
        activity.findViewById(nl.freshlytyped.keepquickadd.R.id.etEventInput)

    private fun installParser(activity: CalendarQuickAddActivity, parser: DateParserService) {
        setField(activity, "parserService", parser)
        setField(
            activity,
            "combinedQuickAddRouter",
            CombinedQuickAddRouter(parser, ZoneId.of("UTC"))
        )
    }

    private fun currentDraft(activity: CalendarQuickAddActivity): CalendarEventDraft? =
        getField(activity, "currentDraft") as CalendarEventDraft?

    private fun clearStartedActivities(activity: Activity) {
        while (shadowOf(activity).nextStartedActivity != null) {
            // Discard permission and other setup intents before testing submission.
        }
    }

    private fun setField(target: Any, name: String, value: Any?) {
        target.javaClass.getDeclaredField(name).apply {
            isAccessible = true
            set(target, value)
        }
    }

    private fun getField(target: Any, name: String): Any? =
        target.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(target)

    private class RecordingParser(
        private val result: ParseResult
    ) : DateParserService {
        val inputs = mutableListOf<String>()

        override fun parse(input: String, now: ZonedDateTime): ParseResult {
            inputs += input
            return result
        }
    }
}
