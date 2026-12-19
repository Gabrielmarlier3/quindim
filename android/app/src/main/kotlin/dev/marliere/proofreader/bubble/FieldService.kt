package dev.marliere.proofreader.bubble

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Point
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.compose.ui.graphics.toArgb
import dev.marliere.proofreader.BuildConfig
import dev.marliere.proofreader.Proofreader
import dev.marliere.proofreader.SettingsActivity
import dev.marliere.proofreader.Setup
import dev.marliere.proofreader.check.Checker
import dev.marliere.proofreader.check.Issue
import dev.marliere.proofreader.check.Kind
import dev.marliere.proofreader.check.Shared
import dev.marliere.proofreader.check.apart
import dev.marliere.proofreader.check.applyIssues
import dev.marliere.proofreader.check.keepOpen
import dev.marliere.proofreader.check.splitSentences
import dev.marliere.proofreader.check.without
import dev.marliere.proofreader.check.wordOf
import dev.marliere.proofreader.kindColor
import dev.marliere.proofreader.ui.Dark
import dev.marliere.proofreader.ui.Light
import java.util.concurrent.Executors
import kotlin.math.abs

private const val SETTLE = 120L
private const val SENTENCE_PAUSE = 250L
private const val AUTO_PAUSE = 500L
private const val ECHO = 1_000L
private const val REDRAW_AFTER = 250L
private const val REDRAWS = 4
private const val CLEAN_SHOWN = 1_500L

// Whether the bubble underlines fields, and the text of a field it cannot draw in, for the system spell checker to know where to step aside.
object Underlined {
    @Volatile
    var running = false

    @Volatile
    var blind: String? = null
}

// The bubble: watches the field being typed in, in any app, and walks through the errors the server finds in it as they arrive.
class FieldService : AccessibilityService(), BubbleActions {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val model = BubbleModel()
    private lateinit var shared: Shared
    private lateinit var checker: Checker
    private var overlay: Overlay? = null
    private var field: AccessibilityNodeInfo? = null
    private var text = ""
    private var asked: String? = null
    private var panelOpen = false
    private var replaced: String? = null
    private var writtenAt = 0L
    private val ignored = mutableSetOf<String>()
    private var scrolls = 0
    private var drawn: String? = null
    private var redraws = 0
    private val quick = Executors.newSingleThreadExecutor()
    private var memory = FixMemory()
    private var blank: AccessibilityNodeInfo? = null
    private var looked: String? = null
    private val setup by lazy { Setup(this) }

    private val swap = Runnable { swapChecked() }
    private val refresh = Runnable { refresh() }
    private val check = Runnable { check() }
    private val redraw = Runnable { place() }
    private val fade = Runnable {
        if (model.badge == Badge.Clean) {
            model.badge = Badge.Hidden
            place()
        }
    }
    private val landed = Runnable {
        show()
        place()
        swapLater()
    }
    private val arrived: () -> Unit = {
        main.removeCallbacks(landed)
        main.post(landed)
    }

    override fun onServiceConnected() {
        shared = Proofreader.shared(this)
        checker = Checker(shared)
        overlay = Overlay(this, model, this)
        shared.onChecked(arrived)
        Underlined.running = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) scrolls++
        main.removeCallbacks(refresh)
        main.postDelayed(refresh, SETTLE)
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        Underlined.running = false
        Underlined.blind = null
        if (::shared.isInitialized) shared.offChecked(arrived)
        main.removeCallbacksAndMessages(null)
        overlay?.destroy()
        worker.shutdownNow()
        quick.shutdownNow()
        super.onDestroy()
    }

    private fun refresh() {
        if (overlay == null) return
        if (!setup.enabled) return forget()
        val node = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val facts = node?.let { FieldFacts(it.packageName?.toString().orEmpty(), it.isEditable, it.isPassword, it.isShowingHintText, it.text?.toString().orEmpty(), it.inputType) }
        val own = if (BuildConfig.DEBUG) "" else packageName
        if (node != null && facts != null && facts.editable && (facts.showingHint || facts.text.isBlank())) blank = node
        if (node == null || facts == null || !watches(facts, own)) return forget()
        if (facts.packageName in setup.offApps) {
            forget()
            Underlined.blind = facts.text
            return
        }
        if (node != field) {
            forget()
            memory = FixMemory(if (node == blank) "" else facts.text)
            if (setup.autoFix) quick.execute { Proofreader.lists(this) }
        }
        field = node
        val echo = SystemClock.uptimeMillis() - writtenAt < ECHO && facts.text == replaced
        if (facts.text != text && !echo) {
            if (text.isNotEmpty()) memory.track(text, facts.text)
            text = facts.text
            changed()
            lookUp(node)
        }
        Underlined.blind = if (locates(node)) null else text
        place()
    }

    private fun caret(): Int = field?.textSelectionEnd?.takeIf { it >= 0 } ?: text.length

    // Asks for the sure fixes of the words just finished, without waiting for the check of the sentences.
    private fun lookUp(node: AccessibilityNodeInfo) {
        if (!setup.autoFix) return
        val chunk = finishedChunk(text, caret()) ?: return
        if (chunk.text == looked) return
        looked = chunk.text
        quick.execute {
            val found = Proofreader.words(this, chunk.text)
            main.post {
                if (field != node || !setup.autoFix) return@post
                refresh()
                if (field == node) swap(without(memory.pickQuick(text, chunk.from, found, caret()), setup.words))
            }
        }
    }

    private fun swapLater() {
        main.removeCallbacks(swap)
        if (setup.autoFix) main.postDelayed(swap, AUTO_PAUSE)
    }

    private fun swapChecked() {
        if (field == null || model.text != text) return
        swap(memory.pick(text, model.issues, caret()))
    }

    // Writes fixes on their own, only between words, and offers to take them back.
    private fun swap(picked: List<Issue>) {
        val node = field ?: return
        val at = caret()
        if (picked.isEmpty()) return
        val before = text
        if (!swapWords(this, node, before, picked, at)) {
            looked = null
            return
        }
        memory.made(picked)
        wrote(before, applyIssues(before, picked))
        checker.learn(before, picked)
        show()
        place()
        main.postDelayed(check, setup.typingPause.toLong())
    }

    private fun wrote(before: String, value: String) {
        replaced = before
        writtenAt = SystemClock.uptimeMillis()
        text = value
        model.refused = false
        main.removeCallbacks(check)
    }

    override fun undo(fix: Fix) {
        if (!reread()) return
        val node = field ?: return
        val held = memory.fixes.filter { it.original == fix.original && it.suggestion == fix.suggestion }
            .minByOrNull { abs(it.at - fix.at) } ?: return place()
        val before = text
        val back = Issue(held.at, held.until, held.suggestion, held.original, Kind.SPELLING, "")
        if (!swapWords(this, node, before, listOf(back), caret())) {
            model.refused = true
            return
        }
        val restored = memory.undo(before, held) ?: return place()
        wrote(before, restored)
        ignored += "${held.original}\u0000${held.suggestion}"
        splitSentences(restored).firstOrNull { held.at >= it.start && held.at <= it.start + it.text.length }
            ?.let { Proofreader.forget(this, it.text, held.original) }
        check()
    }

    // A change typed by the person: what is known shows at once, and the check goes after a sentence ends or the typing pauses.
    private fun changed() {
        main.removeCallbacks(check)
        main.removeCallbacks(fade)
        model.refused = false
        show()
        main.postDelayed(check, pauseFor(text, field?.textSelectionEnd?.takeIf { it >= 0 }, SENTENCE_PAUSE, setup.typingPause.toLong()))
        swapLater()
    }

    // Asks the server for the sentences not known yet, nearest to the cursor first, without waiting for any answer.
    private fun check() {
        main.removeCallbacks(check)
        if (!setup.ready) {
            model.badge = Badge.Unconfigured
            place()
            return
        }
        asked = text
        val now = text
        val caret = field?.textSelectionEnd?.takeIf { it >= 0 }
        worker.execute {
            checker.issues(now, 0, everything = true, caret = caret)
            main.post(landed)
        }
        show()
        place()
    }

    // Shows what is known of the field's text: the errors found so far, with a wave while the rest is on its way.
    private fun show() {
        if (field == null || !::checker.isInitialized) return
        val (found, progress) = checker.cached(text)
        val open = model.issues.getOrNull(model.index)
        val answered = checker.answered(text)
        val kept = carry(model.text, text, model.issues).filter { issue -> answered.none { issue.start >= it.first && issue.end <= it.last } }
        model.text = text
        model.issues = without(apart(found + kept), setup.words).filter { key(it) !in ignored }
        model.index = keepOpen(model.issues, open)
        model.progress = progress
        if (model.badge == Badge.Unconfigured && !setup.ready) return
        val previous = model.badge
        model.badge = nextBadge(previous, model.issues.size, progress, asked == text, shared.lastFailure)
        if (model.badge == Badge.Clean && previous != Badge.Clean) {
            main.removeCallbacks(fade)
            main.postDelayed(fade, CLEAN_SHOWN)
        }
        val quiet = model.badge == Badge.Hidden || model.badge == Badge.Clean
        if (panelOpen && quiet && model.issues.isEmpty() && memory.fixes.isEmpty() && progress.complete) closePanel()
    }

    private fun forget() {
        main.removeCallbacks(check)
        main.removeCallbacks(fade)
        field = null
        text = ""
        asked = null
        panelOpen = false
        ignored.clear()
        looked = null
        main.removeCallbacks(swap)
        memory = FixMemory()
        model.fixes = emptyList()
        model.badge = Badge.Hidden
        model.issues = emptyList()
        model.progress = null
        drawn = null
        Underlined.blind = null
        overlay?.hidePanel()
        overlay?.hideBubble()
        overlay?.showLines(emptyList())
    }

    private fun place() {
        val overlay = overlay ?: return
        val node = field ?: return
        val bounds = Rect().also(node::getBoundsInScreen)
        val box = Box(bounds.left, bounds.top, bounds.right, bounds.bottom)
        val screen = screenSize()
        val floor = keyboardTop() ?: screen.y
        model.fixes = memory.fixes
        drawLines(overlay, node, box, floor)
        if (panelOpen) {
            overlay.hideBubble()
            val bottom = usableHeight(screen)
            val spot = panelSpot(box, top = dp(32), floor = minOf(floor, bottom), screenHeight = bottom, gap = dp(8), least = dp(280))
            model.maxHeight = spot.maxHeight
            overlay.showPanel(spot)
        } else {
            overlay.hidePanel()
            if (model.badge == Badge.Hidden && model.fixes.isEmpty()) overlay.hideBubble() else overlay.showBubble(bubbleSpot(box, dp(BUBBLE_DP), screen.x, floor))
        }
    }

    // Underlines the errors where the field says its characters are, again only when the text, the errors or the field's place changed.
    private fun drawLines(overlay: Overlay, node: AccessibilityNodeInfo, box: Box, floor: Int) {
        val open = if (panelOpen) model.issues.getOrNull(model.index) else null
        val key = "$text|${model.issues.hashCode()}|${memory.fixes.hashCode()}|$box|$floor|$scrolls|$open|${model.text == text}"
        if (key == drawn) return
        if (key != drawn?.substringBefore('#')) redraws = 0
        drawn = key
        if (model.text != text || !locates(node)) return overlay.showLines(emptyList())
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val palette = if (night) Dark else Light
        var missing = false
        overlay.showLines(model.issues.flatMap { issue ->
            val boxes = boxesOf(node, issue, box)
            if (boxes.isEmpty()) missing = true
            boxes.mapNotNull { clip(it, box, floor) }.map { Mark(it, kindColor(palette, issue.kind).toArgb(), issue == open) }
        } + memory.fixes.flatMap { fix ->
            val swapped = Issue(fix.at, fix.until, fix.suggestion, fix.original, Kind.SPELLING, "")
            val boxes = boxesOf(node, swapped, box)
            if (boxes.isEmpty()) missing = true
            boxes.mapNotNull { clip(it, box, floor) }.map { Mark(it, palette.ok.toArgb(), open = false, dashed = true) }
        })
        if (missing && redraws < REDRAWS) {
            redraws++
            drawn = "$key#$redraws"
            main.removeCallbacks(redraw)
            main.postDelayed(redraw, REDRAW_AFTER)
        }
    }

    private fun locates(node: AccessibilityNodeInfo): Boolean =
        node.availableExtraData?.contains(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY) == true

    @Suppress("DEPRECATION")
    private fun boxesOf(node: AccessibilityNodeInfo, issue: Issue, field: Box): List<Stroke> {
        val arguments = Bundle().apply {
            putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_START_INDEX, issue.start)
            putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_LENGTH, issue.end - issue.start)
        }
        if (!node.refreshWithExtraData(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY, arguments)) return emptyList()
        val found = node.extras.getParcelableArray(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY) ?: return emptyList()
        return strokes(found.map { (it as? RectF)?.let { r -> Stroke(r.left, r.top, r.right, r.bottom) } }, field)
    }

    @Suppress("DEPRECATION")
    private fun screenSize(): Point = Point().also { getSystemService(WindowManager::class.java).defaultDisplay.getRealSize(it) }

    // Where overlays placed from the bottom start: the top of the navigation bar, or the end of the screen without one.
    private fun usableHeight(screen: Point): Int = windows
        .filter { it.type == AccessibilityWindowInfo.TYPE_SYSTEM }
        .map { Rect().also(it::getBoundsInScreen) }
        .filter { it.bottom >= screen.y && it.top > screen.y / 2 && it.width() >= screen.x }
        .minOfOrNull { it.top } ?: screen.y

    private fun keyboardTop(): Int? =
        windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }?.let { Rect().also(it::getBoundsInScreen).top }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun key(issue: Issue): String = "${issue.original}\u0000${issue.suggestion}"

    // Reads the field again, following what changed since the panel was drawn; false when the field is gone.
    private fun reread(): Boolean {
        val node = field ?: return false
        if (!node.refresh()) {
            forget()
            return false
        }
        val now = node.text?.toString().orEmpty()
        if (now != text) {
            memory.track(text, now)
            text = now
            changed()
        }
        return true
    }

    // Writes the fixes the person asked for, keeping the cursor where it is, and checks what is not known yet.
    private fun rewrite(issues: List<Issue>) {
        val node = field ?: return
        val before = text
        if (!swapWords(this, node, before, issues, caret())) {
            model.refused = true
            return
        }
        memory.track(before, applyIssues(before, issues))
        wrote(before, applyIssues(before, issues))
        checker.learn(before, issues)
        check()
    }

    private fun closePanel() {
        if (!panelOpen) return
        panelOpen = false
        model.refused = false
        overlay?.hidePanel()
    }

    override fun open() {
        if (field == null) return
        show()
        val problem = model.badge is Badge.Failed || model.badge == Badge.Unconfigured
        if (!problem && model.issues.isEmpty() && memory.fixes.isEmpty() && model.progress?.complete != false) return place()
        model.index = 0
        model.refused = false
        panelOpen = true
        place()
    }

    override fun apply() {
        val shown = model.issues.getOrNull(model.index) ?: return
        if (!reread()) return
        val issue = model.issues.filter { key(it) == key(shown) }.minByOrNull { abs(it.start - shown.start) } ?: return place()
        rewrite(listOf(issue))
    }

    override fun ignore() {
        val issue = model.issues.getOrNull(model.index) ?: return
        ignored += key(issue)
        splitSentences(text).firstOrNull { issue.start >= it.start && issue.end <= it.start + it.text.length }?.let {
            Proofreader.forget(this, it.text, issue.original)
        }
        moveOn()
    }

    override fun ignoreAlways() {
        val issue = model.issues.getOrNull(model.index) ?: return
        val word = wordOf(issue) ?: return
        setup.words += word
        splitSentences(text).firstOrNull { issue.start >= it.start && issue.end <= it.start + it.text.length }?.let {
            Proofreader.forget(this, it.text, issue.original)
        }
        moveOn()
    }

    // After an error is turned down: the next one shows, or the panel closes when nothing is left to see.
    private fun moveOn() {
        show()
        place()
    }

    override fun turnOffApp() {
        val app = field?.packageName?.toString() ?: return
        val held = text
        setup.offApps += app
        forget()
        Underlined.blind = held
    }

    override fun previous() {
        if (model.issues.isEmpty()) return
        model.index = (model.index - 1 + model.issues.size) % model.issues.size
        place()
    }

    override fun next() {
        if (model.issues.isEmpty()) return
        model.index = (model.index + 1) % model.issues.size
        place()
    }

    override fun fixAll() {
        if (!reread()) return
        rewrite(apart(model.issues.filter { !it.ask }))
    }

    override fun close() {
        closePanel()
        place()
    }

    override fun retry() {
        shared.retryNow()
        closePanel()
        check()
    }

    override fun openSettings() {
        closePanel()
        place()
        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
