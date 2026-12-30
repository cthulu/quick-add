package nl.freshlytyped.keepquickadd.calendar

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.CalendarContract
import android.text.Editable
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.MaterialColors
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.freshlytyped.keepquickadd.AppFeatures
import nl.freshlytyped.keepquickadd.AppSettings
import nl.freshlytyped.keepquickadd.KeepFailureCategory
import nl.freshlytyped.keepquickadd.KeepFailureMapper
import nl.freshlytyped.keepquickadd.KeepRepository
import nl.freshlytyped.keepquickadd.R
import nl.freshlytyped.keepquickadd.SettingsActivity
import nl.freshlytyped.keepquickadd.databinding.ActivityCalendarQuickAddBinding
import nl.freshlytyped.keepquickadd.databinding.LayoutCalendarFloatingWidgetBinding
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

class CalendarQuickAddActivity : AppCompatActivity() {

    private companion object {
        const val PARSE_DEBOUNCE_MS = 120L
        const val EVENT_LOOKUP_DEBOUNCE_MS = 300L
    }

    // Latest parse result with the input it was produced from, so the day
    // lookup can reuse it instead of parsing the same text again.
    private data class ParseSnapshot(val input: String, val result: ParseResult)

    private val deviceZoneId = ZoneId.systemDefault()

    private lateinit var activityBinding: ActivityCalendarQuickAddBinding
    private lateinit var binding: LayoutCalendarFloatingWidgetBinding
    private lateinit var parserService: DateParserService
    private lateinit var calendarRepository: CalendarRepository
    private lateinit var calendarPreferences: CalendarPreferences
    private lateinit var appSettings: AppSettings
    private lateinit var combinedQuickAddRouter: CombinedQuickAddRouter
    private lateinit var keepRepository: KeepRepository
    private val requestScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var currentDraft: CalendarEventDraft? = null
    private var previewCalendars: List<CalendarRepository.CalendarInfo> = emptyList()
    private var selectedCalendar: CalendarRepository.CalendarInfo? = null
    private var previewDayStartMillis: Long? = null

    private var parsePipelineJob: Job? = null
    private var parseSnapshot: ParseSnapshot? = null
    private var pipelineInput: String? = null
    private var permissionsRequested = false
    private var hasRequestedKeyboard = false

    private lateinit var eventPreviewAdapter: EventPreviewAdapter

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        if (PermissionHelper.hasReadCalendarPermission(this)) {
            loadCalendars()
        } else {
            showPermissionDeniedMessage(hasTemporaryDenial())
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DynamicColors.applyToActivityIfAvailable(this)

        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
        )
        WindowCompat.setDecorFitsSystemWindows(window, false)

        activityBinding = ActivityCalendarQuickAddBinding.inflate(layoutInflater)
        setContentView(activityBinding.root)
        applyWindowInsets()

        binding = activityBinding.popupCard
        activityBinding.dimOverlay.setOnClickListener { confirmDismissIfNeeded() }

        parserService = NattyDateParserService(zoneId = deviceZoneId)
        calendarRepository = CalendarRepository(this)
        calendarPreferences = CalendarPreferences(this)
        appSettings = AppSettings(this)
        if (AppFeatures.keepEnabled) {
            combinedQuickAddRouter = CombinedQuickAddRouter(parserService, deviceZoneId)
            keepRepository = KeepRepository(this)
        }

        setupTextWatcher()
        setupButtons()
        setupEventPreview()

        binding.etEventInput.setOnKeyListener(BackspaceHighlightInterceptor(binding.etEventInput))

        binding.etEventInput.requestFocus()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val imeVisible = ViewCompat.getRootWindowInsets(binding.etEventInput)
                    ?.isVisible(WindowInsetsCompat.Type.ime()) == true
                if (imeVisible) {
                    WindowCompat.getInsetsController(window, binding.etEventInput)
                        .hide(WindowInsetsCompat.Type.ime())
                } else {
                    confirmDismissIfNeeded()
                }
            }
        })

        if (!permissionsRequested) {
            requestCalendarPermissionsIfNeeded()
        }
    }

    private var textWatcher: android.text.TextWatcher? = null

    private fun setupTextWatcher() {
        textWatcher = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

            override fun afterTextChanged(editable: Editable?) {
                currentDraft = null
                val text = editable?.toString() ?: ""
                scheduleParsePipeline(text)
            }
        }
        binding.etEventInput.addTextChangedListener(textWatcher)
    }

    private fun scheduleParsePipeline(input: String) {
        parsePipelineJob?.cancel()
        pipelineInput = input
        parsePipelineJob = lifecycleScope.launch {
            delay(PARSE_DEBOUNCE_MS)
            val pipelineStart = SystemClock.elapsedRealtime()
            val result = withContext(Dispatchers.Default) {
                parserService.parse(input, ZonedDateTime.now(deviceZoneId))
            }
            if (pipelineInput != input) return@launch

            val snapshot = ParseSnapshot(input, result)
            parseSnapshot = snapshot
            applyHighlighting(input, result)
            updateCurrentDraft(input, result)

            val elapsed = SystemClock.elapsedRealtime() - pipelineStart
            delay((EVENT_LOOKUP_DEBOUNCE_MS - elapsed).coerceAtLeast(0L))
            runEventLookup(snapshot)
        }
    }

    private fun lookupWithLatestParse() {
        val snapshot = parseSnapshot ?: return
        lifecycleScope.launch {
            // Text diverged from the snapshot without a new pipeline (shouldn't
            // normally happen) — don't look up a stale day.
            if (binding.etEventInput.text.toString() != snapshot.input) return@launch
            try {
                runEventLookup(snapshot)
            } catch (e: Exception) {
                Log.e("CalendarQuickAdd", "Event lookup failed", e)
                hidePreviewPanel()
            }
        }
    }

    private fun setupEventPreview() {
        eventPreviewAdapter = EventPreviewAdapter { openPreviewDayInCalendarApp() }
        binding.previewPanel.rvPreviewEvents.layoutManager = LinearLayoutManager(this)
        binding.previewPanel.rvPreviewEvents.adapter = eventPreviewAdapter
        binding.previewPanel.root.setOnClickListener { openPreviewDayInCalendarApp() }
    }

    private suspend fun runEventLookup(snapshot: ParseSnapshot) {
        val result = snapshot.result
        val start = result.start
        val end = result.end
        if (result.state != ParseState.RESOLVED || start == null || end == null) {
            hidePreviewPanel()
            return
        }

        val day = start.toLocalDate()
        val dayStartMillis = day.atStartOfDay(deviceZoneId).toInstant().toEpochMilli()
        val dayEndMillis = day.plusDays(1).atStartOfDay(deviceZoneId).toInstant().toEpochMilli()

        // Read-only shared calendars show up too, so the preview can warn about conflicts there.
        val events = withContext(Dispatchers.Default) {
            calendarRepository.findEventsOnDay(dayStartMillis, dayEndMillis, previewCalendars)
        }

        val selected = withContext(Dispatchers.Default) {
            EventPreviewSelection.select(events, start, end, ZonedDateTime.now(deviceZoneId))
        }

        if (selected.isEmpty()) {
            hidePreviewPanel()
        } else {
            showPreviewPanel(selected, day)
        }
    }

    private fun showPreviewPanel(events: List<CalendarEventItem>, day: LocalDate) {
        previewDayStartMillis = day.atStartOfDay(deviceZoneId).toInstant().toEpochMilli()
        binding.previewPanel.tvPreviewDay.text = day.format(DateTimeFormatter.ofPattern("EEEE, MMM d"))
        eventPreviewAdapter.submitList(events)
        binding.previewPanel.root.visibility = View.VISIBLE
    }

    private fun hidePreviewPanel() {
        previewDayStartMillis = null
        if (binding.previewPanel.root.visibility == View.VISIBLE) {
            binding.previewPanel.root.visibility = View.GONE
            eventPreviewAdapter.submitList(emptyList())
        }
    }

    private fun applyHighlighting(input: String, result: ParseResult) {
        val editText = binding.etEventInput
        val editable = editText.text
        if (editable.toString() != input) return

        val highlightColor = MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorPrimaryContainer,
            ContextCompat.getColor(this, R.color.primary_light)
        )
        val textColor = MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorOnPrimaryContainer,
            ContextCompat.getColor(this, R.color.black)
        )

        editable.getSpans(0, editable.length, RoundedBackgroundSpan::class.java)
            .forEach { editable.removeSpan(it) }

        for (range in result.matchedRanges) {
            val safeStart = range.first.coerceAtLeast(0).coerceAtMost(input.length)
            val safeEnd = (range.last + 1).coerceAtLeast(0).coerceAtMost(input.length)
            if (safeStart < safeEnd) {
                editable.setSpan(
                    RoundedBackgroundSpan(highlightColor, textColor),
                    safeStart,
                    safeEnd,
                    android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }
    }

    private fun updateCurrentDraft(input: String, result: ParseResult) {
        currentDraft = CalendarEventDraft(
            rawInput = input,
            titleText = result.titleText ?: input.takeIf { it.isNotEmpty() },
            parsedStart = result.start,
            parsedEnd = result.end,
            parseState = result.state,
            matchedRanges = result.matchedRanges,
            timezoneId = deviceZoneId.id
        )
    }

    private fun setupButtons() {
        binding.btnSettings.visibility = if (appSettings.hideCalendarSettingsButton) {
            View.GONE
        } else {
            View.VISIBLE
        }
        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        binding.btnSave.setOnClickListener { submitEvent() }
        binding.etEventInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submitEvent()
                true
            } else {
                false
            }
        }
    }

    private fun confirmDismissIfNeeded(onDiscard: () -> Unit = { finish() }) {
        if (binding.etEventInput.text.toString().trim().isEmpty()) {
            onDiscard()
            return
        }

        AlertDialog.Builder(this)
            .setMessage("Discard this event?")
            .setPositiveButton("Discard") { _, _ -> onDiscard() }
            .setNegativeButton("Cancel") { _, _ -> restoreInputFocus() }
            .setOnCancelListener { restoreInputFocus() }
            .show()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Bring up the keyboard once the window is actually focused. Doing this in
        // onWindowFocusChanged (not onCreate) makes it work when the activity is
        // launched via the shortcut trampoline, where onCreate runs before the
        // window reaches a stably focused state.
        if (hasFocus && !hasRequestedKeyboard && ::binding.isInitialized) {
            hasRequestedKeyboard = true
            showKeyboard()
        }
    }

    private fun showKeyboard() {
        binding.etEventInput.requestFocus()
        binding.etEventInput.post {
            WindowCompat.getInsetsController(window, binding.etEventInput)
                .show(WindowInsetsCompat.Type.ime())
        }
    }

    private fun restoreInputFocus() {
        showKeyboard()
    }

    private fun applyWindowInsets() {
        val root = activityBinding.root
        val initialPaddingBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bottomInset = maxOf(
                insets.getInsets(WindowInsetsCompat.Type.ime()).bottom,
                insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            )
            view.setPadding(
                view.paddingLeft,
                view.paddingTop,
                view.paddingRight,
                initialPaddingBottom + bottomInset
            )
            insets
        }
    }

    private fun requestCalendarPermissionsIfNeeded() {
        permissionsRequested = true
        if (PermissionHelper.hasReadCalendarPermission(this)) {
            loadCalendars()
        } else {
            permissionLauncher.launch(PermissionHelper.getRequiredPermissions())
        }
    }

    private fun loadCalendars() {
        lifecycleScope.launch(Dispatchers.Default) {
            // All calendars accessible on the device, writable or read-only:
            // they drive the event preview, and the selected one pre-fills the draft.
            val calendars = calendarPreferences.filterHiddenCalendars(
                calendarRepository.findAllCalendars(),
                appSettings.hiddenCalendarIds
            )
            withContext(Dispatchers.Main) {
                previewCalendars = calendars
                selectedCalendar = calendarPreferences.selectCalendar(calendars)

                // Calendars arrived after the first lookup ran with an empty set — re-run it
                // with the parse we already have.
                lookupWithLatestParse()
            }
        }
    }

    private fun submitEvent() {
        val rawInput = binding.etEventInput.text.toString()

        if (rawInput.isBlank()) {
            Toast.makeText(this, "Please enter event details", Toast.LENGTH_SHORT).show()
            return
        }

        if (AppFeatures.keepEnabled) {
            parsePipelineJob?.cancel()
            when (val submission = combinedQuickAddRouter.route(rawInput, currentDraft)) {
                is CombinedQuickAddRouter.Submission.CalendarEvent ->
                    openCalendarEventDraft(submission.draft)
                is CombinedQuickAddRouter.Submission.KeepItem -> submitKeepItem(submission)
                CombinedQuickAddRouter.Submission.InvalidTimeRange ->
                    Toast.makeText(this, "End time must be after start time", Toast.LENGTH_SHORT).show()
            }
            return
        }

        val draft = currentDraft
        if (draft?.parseState != ParseState.RESOLVED) {
            Toast.makeText(this, "Please include a date/time", Toast.LENGTH_SHORT).show()
            return
        }

        if (!draft.hasValidTimeRange()) {
            Toast.makeText(this, "End time must be after start time", Toast.LENGTH_SHORT).show()
            return
        }

        openCalendarEventDraft(draft)
    }

    private fun submitKeepItem(item: CombinedQuickAddRouter.Submission.KeepItem) {
        requestScope.launch {
            val result = keepRepository.addItem(item.listName, item.text)
            if (isDestroyed) return@launch

            if (result.isSuccess) {
                Toast.makeText(
                    this@CalendarQuickAddActivity,
                    "✓ Added to \"${item.listName}\"",
                    Toast.LENGTH_SHORT
                ).show()
                finish()
            } else {
                val message = result.exceptionOrNull()
                    ?.let { KeepFailureMapper.messageFor(it) }
                    ?: KeepFailureMapper.messageFor(KeepFailureCategory.SERVER)
                Log.e("CalendarQuickAdd", "Keep submission failed: $message")
                showError("✗ $message")
            }
        }
    }

    private fun openPreviewDayInCalendarApp() {
        val dayStartMillis = previewDayStartMillis ?: return
        confirmDismissIfNeeded {
            val opened = startIntentSafely(
                CalendarDayIntents.viewDayIntent(dayStartMillis),
                "Cannot open calendar app"
            )
            if (opened) finish()
        }
    }

    private fun openCalendarEventDraft(draft: CalendarEventDraft) {
        val start = draft.parsedStart ?: return
        val end = draft.parsedEnd ?: start.plusHours(1)
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, draft.titleText ?: "Event")
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start.toInstant().toEpochMilli())
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end.toInstant().toEpochMilli())
            selectedCalendar?.id?.let { calendarId ->
                putExtra(CalendarContract.Events.CALENDAR_ID, calendarId)
            }
        }

        try {
            startActivity(intent)
            finish()
        } catch (e: Exception) {
            Log.e("CalendarQuickAdd", "Cannot open calendar event draft", e)
            showError("Cannot open calendar app")
        }
    }

    private fun openAppSettings() {
        startIntentSafely(
            Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.parse("package:$packageName")),
            "Cannot open app settings"
        )
    }

    private fun startIntentSafely(intent: Intent, errorMessage: String): Boolean {
        return try {
            startActivity(intent)
            true
        } catch (e: Exception) {
            Log.e("CalendarQuickAdd", errorMessage, e)
            Toast.makeText(this, errorMessage, Toast.LENGTH_SHORT).show()
            false
        }
    }

    private fun hasTemporaryDenial(): Boolean {
        return PermissionHelper.hasTemporaryDenial(this) { permission ->
            ActivityCompat.shouldShowRequestPermissionRationale(this, permission)
        }
    }

    private fun showPermissionDeniedMessage(canRetry: Boolean) {
        Snackbar.make(
            binding.root,
            "Calendar permission required to show events",
            Snackbar.LENGTH_LONG
        )
            .setAction(if (canRetry) "Retry" else "Settings") {
                if (canRetry) {
                    permissionLauncher.launch(PermissionHelper.getRequiredPermissions())
                } else {
                    openAppSettings()
                }
            }
            .show()
    }

    private fun showError(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    override fun onDestroy() {
        parsePipelineJob?.cancel()
        super.onDestroy()
    }
}
