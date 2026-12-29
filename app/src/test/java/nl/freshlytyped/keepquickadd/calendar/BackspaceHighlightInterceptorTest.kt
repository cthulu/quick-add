package nl.freshlytyped.keepquickadd.calendar

import android.graphics.Color
import android.text.Spannable
import android.view.KeyEvent
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackspaceHighlightInterceptorTest {

    private fun highlightedInput(text: String, highlightStart: Int): EditText {
        val editText = EditText(ApplicationProvider.getApplicationContext())
        editText.setText(text)
        editText.text.setSpan(
            RoundedBackgroundSpan(Color.RED, Color.BLACK),
            highlightStart,
            editText.text.length,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        editText.setSelection(editText.text.length)
        return editText
    }

    private fun backspaceDown() = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL)

    @Test
    fun `first backspace removes the highlight and keeps the text`() {
        val editText = highlightedInput("Meeting tomorrow", highlightStart = 9)
        val interceptor = BackspaceHighlightInterceptor(editText)

        val consumed = interceptor.onKey(editText, KeyEvent.KEYCODE_DEL, backspaceDown())

        assertTrue(consumed)
        assertEquals("Meeting tomorrow", editText.text.toString())
        assertTrue(
            editText.text.getSpans(0, editText.text.length, RoundedBackgroundSpan::class.java)
                .isEmpty()
        )
    }

    @Test
    fun `subsequent backspaces delete single characters`() {
        val editText = highlightedInput("Meeting tomorrow", highlightStart = 9)
        val interceptor = BackspaceHighlightInterceptor(editText)

        interceptor.onKey(editText, KeyEvent.KEYCODE_DEL, backspaceDown())
        val consumed = interceptor.onKey(editText, KeyEvent.KEYCODE_DEL, backspaceDown())

        assertFalse(consumed)
        val editable = editText.text
        editable.delete(editable.length - 1, editable.length)
        assertEquals("Meeting tomorro", editable.toString())
    }

    @Test
    fun `backspace without a highlight is not consumed`() {
        val editText = EditText(ApplicationProvider.getApplicationContext())
        editText.setText("Meeting")
        editText.setSelection(editText.text.length)

        val interceptor = BackspaceHighlightInterceptor(editText)

        assertFalse(interceptor.onKey(editText, KeyEvent.KEYCODE_DEL, backspaceDown()))
    }

    @Test
    fun `key up is not consumed`() {
        val editText = highlightedInput("Meeting tomorrow", highlightStart = 9)
        val interceptor = BackspaceHighlightInterceptor(editText)

        val consumed = interceptor.onKey(
            editText,
            KeyEvent.KEYCODE_DEL,
            KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL)
        )

        assertFalse(consumed)
    }
}