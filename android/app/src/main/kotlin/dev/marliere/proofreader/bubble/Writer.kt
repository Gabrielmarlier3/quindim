package dev.marliere.proofreader.bubble

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import dev.marliere.proofreader.check.Issue
import dev.marliere.proofreader.check.apart
import dev.marliere.proofreader.check.applyIssues

// Swaps words in the field without the person asking for each one: like a keyboard where Android allows it, else by rewriting the field.
fun swapWords(service: AccessibilityService, node: AccessibilityNodeInfo, before: String, edits: List<Issue>, caret: Int?): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && betweenWords(before, caret) && typeIn(service, before, edits, caret)) return true
    if (!node.refresh() || node.text?.toString() != before) return false
    val value = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, applyIssues(before, edits)) }
    if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, value)) return false
    if (caret != null) {
        val at = caretAfter(caret, edits)
        val selection = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, at)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, at)
        }
        node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selection)
    }
    return true
}

// Replaces only the words, through the service's own input connection, keeping the field's formatting and undo.
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun typeIn(service: AccessibilityService, before: String, edits: List<Issue>, caret: Int?): Boolean {
    val input = service.inputMethod ?: return false
    val connection = input.currentInputConnection?.takeIf { input.currentInputStarted } ?: return false
    fun held(): String? = connection.getSurroundingText(before.length * 2, before.length * 2, 0)?.takeIf { it.offset == 0 }?.text?.toString()
    if (held() != before) return false
    for (edit in apart(edits).asReversed()) {
        connection.setSelection(edit.start, edit.end)
        connection.commitText(edit.suggestion, 1, null)
    }
    if (caret != null) caretAfter(caret, edits).let { connection.setSelection(it, it) }
    return held() == applyIssues(before, edits)
}
