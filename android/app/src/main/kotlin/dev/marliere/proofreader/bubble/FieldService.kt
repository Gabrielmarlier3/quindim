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
private const val AUTO_PAUSE = 1_200L
private const val ECHO = 1_000L
private const val REDRAW_AFTER = 250L
private const val REDRAWS = 4
private const val CLEAN_SHOWN = 1_500L
private const val REMEMBERED = 20
private const val TRIES = 3
private val CURSOR_CHECKS = listOf(30L, 100L, 250L)

// Whether the bubble underlines fields, and the text of a field it cannot draw in, for the system spell checker to know where to step aside.
object Underlined {
    @Volatile
    var running = false

    @Volatile
    var blind: String? = null

    @Volatile
    var turnedDown = TurnedDown()

    // Leaves out what the person turned down in the field they are in.
    fun worth(issues: List<Issue>): List<Issue> = turnedDown.let { down -> issues.filterNot(down::holds) }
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
    private var scrolls = 0
    private var drawn: String? = null
    private var redraws = 0
    private val quick = Executors.newSingleThreadExecutor()
    private var memory = FixMemory()
    private val memories = object : LinkedHashMap<AccessibilityNodeInfo, FixMemory>(REMEMBERED, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<AccessibilityNodeInfo, FixMemory>): Boolean = size > REMEMBERED
    }
    private var following = false
    private var pasted = false
    private var tries = 0
    private val setup by lazy { Setup(this) }

    private val swap = Runnable { swapPaused() }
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
        setup.tidy()
        Underlined.running = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) scrolls++
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
            typed(event)
            tries = 0
            swapLater()
        }
        main.removeCallbacks(refresh)
        main.postDelayed(refresh, SETTLE)
    }

    // Has the memory follow each change as it comes, since a later look at the field tells fast typing and a paste alike.
    private fun typed(event: AccessibilityEvent) {
        if (!following || event.isPassword || event.packageName != field?.packageName && field != null) return
        val before = event.beforeText?.toString() ?: return
        val after = changed(before, event.fromIndex, event.removedCount, event.addedCount, event.text.firstOrNull()?.toString().orEmpty()) ?: return
        if (after == memory.text) return
        val end = event.fromIndex + event.addedCount
        val brought = brings(before, after, end)
        if (before == memory.text) memory.follow(after, end, brought) else if (brought) pasted = true
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        Underlined.running = false
        Underlined.blind = null
        Underlined.turnedDown = TurnedDown()
        field = null
        if (::shared.isInitialized) shared.offChecked(arrived)
        main.removeCallbacksAndMessages(null)
        overlay?.destroy()
        worker.shutdownNow()
        quick.shutdownNow()
        super.onDestroy()
    }

    private fun refresh() {
        if (overlay == null) return
        following = false
        if (!setup.enabled) return forgetAll()
        val node = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val facts = node?.let { FieldFacts(it.packageName?.toString().orEmpty(), it.isEditable, it.isPassword, it.isShowingHintText, it.text?.toString().orEmpty(), it.inputType, "${it.viewIdResourceName} ${it.hintText}") }
        val own = if (BuildConfig.DEBUG) "" else packageName
        if (node == null || facts == null) return forget()
        if (awaits(facts, own)) {
            forget()
            memory = memories.remove(node) ?: FixMemory()
            memories[node] = memory
            memory.follow("")
            following = true
            return
        }
        if (!watches(facts, own)) return forget()
        if (facts.packageName in setup.offApps) {
            forget()
            memories.remove(node)
            Underlined.blind = facts.text
            return
        }
        if (node != field) {
            forget()
            memory = memories.remove(node) ?: memories.entries.lastOrNull { it.value.text == facts.text && !it.key.refresh() }?.value ?: FixMemory(facts.text)
            memories[node] = memory
            if (setup.autoFix) quick.execute { Proofreader.lists(this) }
        }
        field = node
        following = true
        val echo = SystemClock.uptimeMillis() - writtenAt < ECHO && facts.text == replaced && memory.text != facts.text
        if (echo) {
            main.postDelayed(refresh, ECHO)
        } else {
            memory.follow(facts.text, caret(), pasted || brings(memory.text, facts.text, caret()))
            pasted = false
        }
        if (facts.text != text && !echo) {
            text = facts.text
            changed()
        }
        Underlined.turnedDown = memory.turnedDown
        Underlined.blind = if (locates(node)) null else text
        place()
    }

    private fun caret(): Int = field?.textSelectionEnd?.takeIf { it >= 0 } ?: text.length

    private fun checked(now: String): List<Issue> = if (model.text == now) memory.pick(model.issues, caret()) else emptyList()

    private fun swapLater() {
        main.removeCallbacks(swap)
        if (setup.autoFix) main.postDelayed(swap, AUTO_PAUSE)
    }

    // Once the typing pauses, makes the sure fixes of the words finished and, with them, those of the check; between one letter and the next, the keyboard starting over would lose the next.
    private fun swapPaused() {
        val node = field ?: return
        val now = memory.text
        if (!setup.autoFix || !node.refresh()) return
        if (now != text || node.text?.toString() != now) return swapAgain()
        val chunks = finishedChunks(now, caret())
        quick.execute {
            val found = chunks.flatMap { chunk -> Proofreader.words(this, chunk.text).map { it.copy(start = it.start + chunk.from, end = it.end + chunk.from) } }
            main.post {
                if (field != node || !setup.autoFix || memory.text != now) return@post
                val sure = without(memory.pickQuick(found), setup.words)
                swap(sure + checked(now).filter { issue -> sure.none { it.start < issue.end && issue.start < it.end } })
            }
        }
    }

    // Waits for another pause, a few times at most, when the field was not yet as expected.
    private fun swapAgain() {
        if (++tries < TRIES) swapLater()
    }

    // Writes fixes on their own, and offers to take them back.
    private fun swap(picked: List<Issue>) {
        val before = memory.text
        if (picked.isEmpty()) return
        if (!write(picked, alone = true)) return swapAgain()
        memory.fixed(picked)
        wrote(before)
        checker.learn(before, picked)
        show()
        place()
        main.postDelayed(check, setup.typingPause.toLong())
    }

    private fun write(edits: List<Issue>, alone: Boolean = false): Boolean {
        val node = field ?: return false
        val value = applyIssues(memory.text, edits)
        val at = swapWords(node, memory.text, edits, alone) ?: return false
        for (after in CURSOR_CHECKS) main.postDelayed({ if (field == node && memory.text == value) returnCursor(node, value, at) }, after)
        return true
    }

    private fun wrote(before: String) {
        replaced = before
        writtenAt = SystemClock.uptimeMillis()
        text = memory.text
        model.refused = false
        main.removeCallbacks(check)
    }

    override fun undo(fix: Fix) {
        if (!reread()) return
        val held = memory.fixes.find { it.id == fix.id } ?: return place()
        val before = memory.text
        if (!write(listOf(Issue(held.at, held.until, held.suggestion, held.original, Kind.SPELLING, "")))) {
            model.refused = true
            return
        }
        memory.undo(held)
        wrote(before)
        Underlined.turnedDown = memory.turnedDown
        sentenceAt(held.at, held.at)?.let { Proofreader.forget(this, it, held.original) }
        check()
    }

    override fun ignoreFix(fix: Fix) {
        undo(fix)
        wordOf(Issue(0, 0, fix.original, "", Kind.SPELLING, ""))?.let { setup.words += it }
    }

    private fun sentenceAt(start: Int, end: Int): String? =
        splitSentences(text).firstOrNull { start >= it.start && end <= it.start + it.text.length }?.text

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
            show()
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
        model.issues = without(apart(found + kept), setup.words).filter(memory::shows)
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

    // Leaves nothing of what was typed in memory, once the person turns the checking off.
    private fun forgetAll() {
        memories.clear()
        memory = FixMemory()
        forget()
    }

    private fun forget() {
        main.removeCallbacks(check)
        main.removeCallbacks(fade)
        field = null
        text = ""
        asked = null
        panelOpen = false
        main.removeCallbacks(swap)
        model.fixes = emptyList()
        model.badge = Badge.Hidden
        model.issues = emptyList()
        model.progress = null
        drawn = null
        Underlined.blind = null
        Underlined.turnedDown = TurnedDown()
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
        } + memory.fixes.filter { fix -> model.issues.none { it.start < fix.until && fix.at < it.end } }.flatMap { fix ->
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
        memory.follow(now, caret(), pasted || brings(memory.text, now, caret()))
        pasted = false
        if (now != text) {
            text = now
            changed()
        }
        return true
    }

    // Writes the fixes the person asked for, keeping the cursor where it is, and checks what is not known yet.
    private fun rewrite(issues: List<Issue>) {
        val before = memory.text
        if (!write(issues)) {
            model.refused = true
            return
        }
        memory.chose(issues)
        wrote(before)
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
        memory.ignore(issue)
        Underlined.turnedDown = memory.turnedDown
        sentenceAt(issue.start, issue.end)?.let { Proofreader.forget(this, it, issue.original) }
        moveOn()
    }

    override fun ignoreAlways() {
        val issue = model.issues.getOrNull(model.index) ?: return
        val word = wordOf(issue) ?: return
        setup.words += word
        sentenceAt(issue.start, issue.end)?.let { Proofreader.forget(this, it, issue.original) }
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
        forgetAll()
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
