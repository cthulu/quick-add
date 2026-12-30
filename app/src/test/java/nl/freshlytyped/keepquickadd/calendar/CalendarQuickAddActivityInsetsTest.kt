package nl.freshlytyped.keepquickadd.calendar

import android.view.View
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import nl.freshlytyped.keepquickadd.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
class CalendarQuickAddActivityInsetsTest {

    @Test
    fun `root padding uses the larger of IME and navigation bar insets`() {
        val activity = Robolectric.buildActivity(CalendarQuickAddActivity::class.java).setup().get()
        val root = activity.findViewById<View>(R.id.root)
        val initialPaddingBottom = root.paddingBottom

        root.dispatchApplyWindowInsets(
            WindowInsetsCompat.Builder()
                .setInsets(
                    WindowInsetsCompat.Type.ime(),
                    Insets.of(0, 0, 0, 300)
                )
                .setInsets(
                    WindowInsetsCompat.Type.navigationBars(),
                    Insets.of(0, 0, 0, 48)
                )
                .build()
                .toWindowInsets()
        )

        assertEquals(initialPaddingBottom + 300, root.paddingBottom)

        root.dispatchApplyWindowInsets(
            WindowInsetsCompat.Builder()
                .setInsets(
                    WindowInsetsCompat.Type.ime(),
                    Insets.of(0, 0, 0, 0)
                )
                .setInsets(
                    WindowInsetsCompat.Type.navigationBars(),
                    Insets.of(0, 0, 0, 72)
                )
                .build()
                .toWindowInsets()
        )

        assertEquals(initialPaddingBottom + 72, root.paddingBottom)
    }
}
