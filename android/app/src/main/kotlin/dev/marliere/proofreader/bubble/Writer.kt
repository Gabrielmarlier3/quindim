package dev.marliere.proofreader.bubble

import android.os.Bundle
import android.text.Spanned
import android.text.style.CharacterStyle
import android.text.style.LocaleSpan
import android.text.style.ParagraphStyle
import android.text.style.SuggestionSpan
import android.view.accessibility.AccessibilityNodeInfo
import dev.marliere.proofreader.check.Issue
import dev.marliere.proofreader.check.applyIssues

private const val WEB_ROLE = "AccessibilityNodeInfo.chromeRole"
private val mention = Regex("(?<![\\p{L}\\p{N}._-])@\\p{L}|\u2068")

// Swaps words by putting the whole text in the field again, which makes the keyboard start over, and says where the cursor goes; null when the field is not as expected, would lose formatting or not fit, or the cursor is on a word to swap on its own.
fun swapWords(node: AccessibilityNodeInfo, before: String, edits: List<Issue>, alone: Boolean): Int? {
    if (!node.refresh() || node.text?.toString() != before || formatted(node)) return null
    val caret = node.textSelectionEnd.takeIf { it in 0..before.length } ?: before.length
    val selecting = node.textSelectionStart >= 0 && node.textSelectionStart != caret
    if (alone && (selecting || edits.any { caret in it.start..it.end })) return null
    val value = applyIssues(before, edits)
    if (node.maxTextLength in 0 until value.length) return null
    val at = caretAfter(caret, edits)
    return at.takeIf { putText(node, value, at) }
}

// Puts a whole text in a field, with the cursor where it belongs; at the end it goes by itself, and an order of its own would come late and leave it behind a key pressed since.
fun putText(node: AccessibilityNodeInfo, value: String, at: Int): Boolean {
    val put = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
    if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, put)) return false
    if (at < value.length) placeCursor(node, at)
    return true
}

// Puts the cursor back in a field of a web page that, a moment after showing a change, left it at the start.
fun returnCursor(node: AccessibilityNodeInfo, text: String, at: Int) {
    if (at > 0 && node.refresh() && node.extras.containsKey(WEB_ROLE) && node.text?.toString() == text && node.textSelectionEnd == 0) placeCursor(node, at)
}

private fun placeCursor(node: AccessibilityNodeInfo, at: Int) {
    val selection = Bundle().apply {
        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, at)
        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, at)
    }
    node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selection)
}

// Whether a mark on a text is formatting, not the work of a spell checker or of the keyboard on the word being written.
private fun styles(text: Spanned, mark: Any): Boolean =
    (mark is CharacterStyle || mark is ParagraphStyle) && mark !is SuggestionSpan && mark !is LocaleSpan && text.getSpanFlags(mark) and Spanned.SPAN_COMPOSING == 0

// Whether putting the text again would lose something: a mention, formatting, or, in a web page, whose style looks like formatting, the parts of a rich field.
private fun formatted(node: AccessibilityNodeInfo): Boolean {
    val text = node.text ?: return false
    if (mention.containsMatchIn(text)) return true
    if (node.extras.containsKey(WEB_ROLE)) return node.childCount > 0
    return text is Spanned && text.getSpans(0, text.length, Any::class.java).any { styles(text, it) }
}
