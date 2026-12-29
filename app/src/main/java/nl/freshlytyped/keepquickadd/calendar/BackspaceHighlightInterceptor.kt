package nl.freshlytyped.keepquickadd.calendar

import android.view.KeyEvent
import android.view.View
import android.widget.EditText

/**
 * Turns a highlighted date into plain, editable text on the first Backspace press.
 *
 * A [RoundedBackgroundSpan] makes the framework treat the highlighted range as one
 * atomic, non-editable unit, so a single Backspace deletes the whole range. This
 * listener consumes the first Backspace, removes the highlight spans and leaves the
 * text untouched. Subsequent Backspace presses are not consumed and delete
 * characters one at a time, as normal.
 */
class BackspaceHighlightInterceptor(private val editText: EditText) : View.OnKeyListener {

    override fun onKey(v: View?, keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_DEL || event.action != KeyEvent.ACTION_DOWN) {
            return false
        }
        return removeHighlighting()
    }

    private fun removeHighlighting(): Boolean {
        val editable = editText.text ?: return false
        val spans = editable.getSpans(0, editable.length, RoundedBackgroundSpan::class.java)
        if (spans.isEmpty()) return false
        spans.forEach { editable.removeSpan(it) }
        return true
    }
}