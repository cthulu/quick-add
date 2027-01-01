package nl.freshlytyped.keepquickadd

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.Spannable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.MaterialColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.freshlytyped.keepquickadd.calendar.NattyDateParserService
import nl.freshlytyped.keepquickadd.calendar.ParseResult
import nl.freshlytyped.keepquickadd.calendar.ParseState
import nl.freshlytyped.keepquickadd.calendar.RoundedBackgroundSpan
import nl.freshlytyped.keepquickadd.calendar.CalendarQuickAddActivity
import nl.freshlytyped.keepquickadd.databinding.ActivityOnboardingBinding
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class OnboardingActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_OPEN_QUICK_ADD = "nl.freshlytyped.keepquickadd.extra.OPEN_QUICK_ADD"
        private const val PAGE_COUNT = 3
        private const val DEMO_PAGE = 2
        private const val PARSE_DEBOUNCE_MS = 120L
    }

    private lateinit var binding: ActivityOnboardingBinding
    private lateinit var settings: AppSettings
    private lateinit var parser: NattyDateParserService
    private val deviceZoneId = ZoneId.systemDefault()
    private var openQuickAddOnFinish = true

    private var demoInput: EditText? = null
    private var demoSummary: TextView? = null
    private var demoTextWatcher: TextWatcher? = null
    private var demoInputValue: String? = null
    private var demoParseJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DynamicColors.applyToActivityIfAvailable(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivityOnboardingBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyWindowInsets()

        settings = AppSettings(this)
        parser = NattyDateParserService(zoneId = deviceZoneId)
        openQuickAddOnFinish = intent.getBooleanExtra(EXTRA_OPEN_QUICK_ADD, true)

        setupIndicators()
        setupPager()
        setupButtons()

        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                finish()
            }
        })
    }

    private fun setupPager() {
        binding.onboardingPager.adapter = OnboardingPagerAdapter()
        binding.onboardingPager.offscreenPageLimit = 1
        binding.onboardingPager.setPageTransformer { page, position ->
            val distance = kotlin.math.abs(position)
            val scale = (1f - distance * 0.06f).coerceAtLeast(0.88f)
            page.scaleX = scale
            page.scaleY = scale
            page.alpha = (1f - distance * 0.25f).coerceIn(0f, 1f)
        }
        binding.onboardingPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                updateIndicators(position)
                updatePageControls(position)
            }
        })
        updateIndicators(0, animate = false)
        updatePageControls(0, animate = false)
    }

    private fun setupButtons() {
        binding.onboardingNext.setOnClickListener {
            val nextPage = binding.onboardingPager.currentItem + 1
            if (nextPage < PAGE_COUNT) {
                binding.onboardingPager.setCurrentItem(nextPage, true)
            } else {
                completeOnboarding()
            }
        }
        binding.onboardingSkip.setOnClickListener { completeOnboarding() }
    }

    private fun setupIndicators() {
        repeat(PAGE_COUNT) {
            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                    marginStart = dp(4)
                    marginEnd = dp(4)
                }
                background = ContextCompat.getDrawable(this@OnboardingActivity, R.drawable.onboarding_dot)
            }
            binding.onboardingIndicators.addView(dot)
        }
    }

    private fun updateIndicators(selectedPage: Int, animate: Boolean = true) {
        (0 until binding.onboardingIndicators.childCount).forEach { index ->
            val dot = binding.onboardingIndicators.getChildAt(index)
            val active = index == selectedPage
            dot.background = ContextCompat.getDrawable(
                this@OnboardingActivity,
                if (active) R.drawable.onboarding_dot_active else R.drawable.onboarding_dot
            )
            dot.contentDescription = getString(
                R.string.onboarding_page_description,
                index + 1,
                PAGE_COUNT
            )
            dot.animate().cancel()
            if (animate) {
                dot.animate()
                    .scaleX(if (active) 1.5f else 1f)
                    .scaleY(if (active) 1.5f else 1f)
                    .alpha(if (active) 1f else 0.55f)
                    .setDuration(250L)
                    .start()
            } else {
                dot.scaleX = if (active) 1.5f else 1f
                dot.scaleY = if (active) 1.5f else 1f
                dot.alpha = if (active) 1f else 0.55f
            }
        }
    }

    private fun updatePageControls(position: Int, animate: Boolean = true) {
        val lastPage = position == PAGE_COUNT - 1
        binding.onboardingNext.setText(
            if (lastPage) R.string.onboarding_get_started else R.string.onboarding_next
        )
        binding.onboardingSkip.visibility = if (lastPage) View.GONE else View.VISIBLE
        if (animate) {
            binding.onboardingNext.alpha = 0f
            binding.onboardingNext.animate().alpha(1f).setDuration(180L).start()
        }
    }

    private fun setupDemoPage(page: View) {
        demoTextWatcher?.let { demoInput?.removeTextChangedListener(it) }
        demoInput = page.findViewById(R.id.etOnboardingDemoInput)
        demoSummary = page.findViewById(R.id.tvOnboardingDemoSummary)
        demoInputValue = demoInput?.text?.toString().orEmpty()
        demoTextWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

            override fun afterTextChanged(editable: Editable?) {
                demoInputValue = editable?.toString().orEmpty()
                scheduleDemoParse()
            }
        }
        demoInput?.addTextChangedListener(demoTextWatcher)
        scheduleDemoParse()
    }

    private fun scheduleDemoParse() {
        demoParseJob?.cancel()
        val input = demoInputValue ?: return
        demoParseJob = lifecycleScope.launch {
            delay(PARSE_DEBOUNCE_MS)
            val result = withContext(Dispatchers.Default) {
                parser.parse(input, ZonedDateTime.now(deviceZoneId))
            }
            if (demoInputValue != input) return@launch
            applyDemoHighlighting(input, result)
            updateDemoSummary(result)
        }
    }

    private fun applyDemoHighlighting(input: String, result: ParseResult) {
        val editable = demoInput?.text ?: return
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
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }
    }

    private fun updateDemoSummary(result: ParseResult) {
        val summary = demoSummary ?: return
        val start = result.start
        if (result.state != ParseState.RESOLVED || start == null) {
            summary.setText(R.string.onboarding_demo_summary_placeholder)
            return
        }
        summary.text = formatDemoSummary(start)
    }

    private fun formatDemoSummary(start: ZonedDateTime): String {
        val now = ZonedDateTime.now(start.zone)
        val day = when (start.toLocalDate()) {
            now.toLocalDate() -> getString(R.string.onboarding_today)
            now.toLocalDate().plusDays(1) -> getString(R.string.onboarding_tomorrow)
            now.toLocalDate().minusDays(1) -> getString(R.string.onboarding_yesterday)
            else -> start.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()))
        }
        val time = start.format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))
        return getString(R.string.onboarding_demo_summary_format, day, time)
    }

    private fun completeOnboarding() {
        settings.onboardingCompleted = true
        if (openQuickAddOnFinish) {
            startActivity(Intent(this, CalendarQuickAddActivity::class.java))
        }
        finish()
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    private fun applyWindowInsets() {
        val root = binding.root
        val initialPaddingLeft = root.paddingLeft
        val initialPaddingTop = root.paddingTop
        val initialPaddingRight = root.paddingRight
        val initialPaddingBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(
                initialPaddingLeft + systemBars.left,
                initialPaddingTop + systemBars.top,
                initialPaddingRight + systemBars.right,
                initialPaddingBottom + maxOf(systemBars.bottom, ime.bottom)
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        demoParseJob?.cancel()
        demoTextWatcher?.let { demoInput?.removeTextChangedListener(it) }
        super.onDestroy()
    }

    private inner class OnboardingPagerAdapter : RecyclerView.Adapter<OnboardingPageHolder>() {
        override fun getItemViewType(position: Int): Int = position

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): OnboardingPageHolder {
            val layout = when (viewType) {
                0 -> R.layout.item_onboarding_welcome
                1 -> R.layout.item_onboarding_open
                else -> R.layout.item_onboarding_demo
            }
            val page = LayoutInflater.from(parent.context).inflate(layout, parent, false)
            if (viewType == DEMO_PAGE) setupDemoPage(page)
            return OnboardingPageHolder(page)
        }

        override fun onBindViewHolder(holder: OnboardingPageHolder, position: Int) = Unit

        override fun getItemCount(): Int = PAGE_COUNT
    }

    private class OnboardingPageHolder(view: View) : RecyclerView.ViewHolder(view)
}
