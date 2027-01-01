package nl.freshlytyped.keepquickadd

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.color.DynamicColors
import nl.freshlytyped.keepquickadd.calendar.CalendarQuickAddActivity
import nl.freshlytyped.keepquickadd.databinding.ActivityOnboardingBinding

class OnboardingActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_OPEN_QUICK_ADD = "nl.freshlytyped.keepquickadd.extra.OPEN_QUICK_ADD"
        private const val PAGE_COUNT = 2
    }

    private lateinit var binding: ActivityOnboardingBinding
    private lateinit var settings: AppSettings
    private var openQuickAddOnFinish = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DynamicColors.applyToActivityIfAvailable(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivityOnboardingBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyWindowInsets()

        settings = AppSettings(this)
        openQuickAddOnFinish = intent.getBooleanExtra(EXTRA_OPEN_QUICK_ADD, true)

        setupIndicators()
        setupPager()
        setupButtons()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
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

    private inner class OnboardingPagerAdapter : RecyclerView.Adapter<OnboardingPageHolder>() {
        override fun getItemViewType(position: Int): Int = position

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): OnboardingPageHolder {
            val layout = when (viewType) {
                0 -> R.layout.item_onboarding_welcome
                else -> R.layout.item_onboarding_open
            }
            val page = LayoutInflater.from(parent.context).inflate(layout, parent, false)
            return OnboardingPageHolder(page)
        }

        override fun onBindViewHolder(holder: OnboardingPageHolder, position: Int) = Unit

        override fun getItemCount(): Int = PAGE_COUNT
    }

    private class OnboardingPageHolder(view: View) : RecyclerView.ViewHolder(view)
}
