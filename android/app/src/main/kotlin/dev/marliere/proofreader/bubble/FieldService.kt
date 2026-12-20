package dev.marliere.proofreader.bubble

import android.accessibilityservice.AccessibilityService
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
import dev.marliere.proofreader.Proofreader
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
import dev.marliere.proofreader.ui.Appearance
import dev.marliere.proofreader.ui.Dark
import dev.marliere.proofreader.ui.Light
import java.util.concurrent.Executors
import kotlin.math.abs

private const val SETTLE = 120L
private const val SENTENCE_PAUSE = 250L
private const val AUTO_PAUSE = 800L
private const val ECHO = 1_000L
private const val MEND_SOON = 20L
private const val MEND_LATER = 300L
private const val LANDS_WITHIN = 400L
private const val RACE_LASTS = 10_000L
private const val REDRAW_AFTER = 250L
private const val REDRAWS = 4
private const val CLEAN_SHOWN = 1_500L
private const val REMEMBERED = 20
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

private val inField = setOf(AccessibilityEvent.TYPE_VIEW_FOCUSED, AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED)

// The bubble: watches the field being typed in, in any app, and walks through the errors the server finds in it as they arrive.
class FieldService : AccessibilityService(), BubbleActions, TurnsHost {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val model = BubbleModel()
    private lateinit var shared: Shared
    private lateinit var checker: Checker
    private lateinit var here: Checker
    private var overlay: Overlay? = null
    private var field: AccessibilityNodeInfo? = null
    private var typedIn: AccessibilityNodeInfo? = null
    override var text = ""
        private set
    private var asked: String? = null
    private var panelOpen = false
    private var replaced: String? = null
    private var writtenAt = 0L
    private var race: Race? = null
    private var mended = false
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
    private val setup by lazy { Setup(this) }
    private val turns = Turns(this, AUTO_PAUSE)
    private val waiting = Turn.entries.associateWith { turn -> Runnable { turns.take(turn) } }

    private val refresh = Runnable { refresh() }
    private val mend = Runnable { mend() }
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
        if (failing) askHere()
        turns.answered()
    }
    private val arrived: () -> Unit = {
        main.removeCallbacks(landed)
        main.post(landed)
    }

    override fun onServiceConnected() {
        shared = Proofreader.shared(this)
        checker = Checker(shared)
        overlay = Overlay(this, model, this)
        here = Checker(Proofreader.here(this))
        shared.onChecked(arrived)
        Proofreader.here(this).onChecked(arrived)
        setup.tidy()
        Underlined.running = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) scrolls++
        if (field == null && event.eventType in inField) event.source?.let { typedIn = it }
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
            val own = echoes(event)
            typed(event)
            if (!own) turns.typed()
        }
        main.removeCallbacks(refresh)
        main.postDelayed(refresh, SETTLE)
    }

    // Whether a change is the one the bubble itself just made.
    private fun echoes(event: AccessibilityEvent): Boolean =
        SystemClock.uptimeMillis() - writtenAt < ECHO && event.text.firstOrNull()?.toString() == memory.text

    // Has the memory follow each change as it comes, since a later look at the field tells fast typing and a paste alike.
    private fun typed(event: AccessibilityEvent) {
        if (!following || event.isPassword || event.packageName != field?.packageName && field != null) return
        val before = event.beforeText?.toString() ?: return
        if (racing(event, before)) return
        val after = changed(before, event.fromIndex, event.removedCount, event.addedCount, event.text.firstOrNull()?.toString().orEmpty()) ?: return
        if (after == memory.text) return
        val end = event.fromIndex + event.addedCount
        val brought = brings(before, after, end)
        if (before == memory.text) memory.follow(after, end, brought) else if (brought) pasted = true
    }

    // Has the memory follow what the person means to write, not what a field shows while the bubble's text is still reaching it.
    private fun racing(event: AccessibilityEvent, before: String): Boolean {
        val race = race ?: return false
        if (!race.follow(before, event.text.firstOrNull()?.toString().orEmpty())) {
            this.race = null
            return false
        }
        memory.follow(race.text, race.caret)
        if (race.broken) {
            main.removeCallbacks(mend)
            main.postDelayed(mend, if (mended) MEND_LATER else 0)
        } else if (race.over) {
            this.race = null
        }
        return true
    }

    // Whether the field has no change that it did not yet report.
    private fun steadyAt(text: String): Boolean =
        field?.let { it.refresh() && it.text?.toString().orEmpty().takeUnless { _ -> it.isShowingHintText }.orEmpty() == text } == true

    // Puts back in the field what a key pressed as the bubble wrote there lost, at once the first time and at a small pause after that.
    private fun mend() {
        val race = race ?: return
        if (!race.broken || SystemClock.uptimeMillis() - writtenAt > RACE_LASTS) return endRace()
        if (!steadyAt(race.seen)) {
            main.postDelayed(mend, MEND_SOON)
            return
        }
        mended = true
        val node = field
        if (node == null || !putText(node, race.text, race.caret)) return endRace()
        this.race = Race(race.seen, race.text, race.caret)
        writtenAt = SystemClock.uptimeMillis()
        main.removeCallbacks(refresh)
        main.postDelayed(refresh, LANDS_WITHIN)
    }

    private fun endRace() {
        race = null
        main.removeCallbacks(refresh)
        main.post(refresh)
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        Underlined.running = false
        Underlined.blind = null
        Underlined.turnedDown = TurnedDown()
        field = null
        if (::shared.isInitialized) {
            shared.offChecked(arrived)
            Proofreader.here(this).offChecked(arrived)
        }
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
        val node = focused()
        val facts = node?.let { FieldFacts(it.packageName?.toString().orEmpty(), it.isEditable, it.isPassword, it.isShowingHintText, it.text?.toString().orEmpty(), it.inputType, "${it.viewIdResourceName} ${it.hintText}", it.viewIdResourceName?.endsWith(TRY_HERE) == true) }
        if (node == null || facts == null) return forget()
        if (awaits(facts, packageName)) {
            forget()
            memory = memories.remove(node) ?: FixMemory()
            memories[node] = memory
            memory.follow("")
            following = true
            warm()
            return
        }
        if (!watches(facts, packageName)) return forget()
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
            turns.enter()
            warm()
        }
        field = node
        following = true
        race?.shows(facts.text)
        if (race?.broken == true) {
            main.removeCallbacks(mend)
            main.post(mend)
            return
        }
        if (SystemClock.uptimeMillis() - writtenAt > LANDS_WITHIN) race = null
        if (race != null && facts.text != memory.text) {
            main.postDelayed(refresh, SETTLE)
            return
        }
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

    // Has the word lists read and ready to search ahead of the first word, the long ones apart so that they hold no fix up.
    private fun warm() {
        if (setup.autoFix || !setup.ready) quick.execute { Proofreader.words(this, "porblema") }
        if (!setup.ready) worker.execute { Proofreader.everything(this) }
    }

    // The field with the focus, which screens made with Compose only tell after the field of one of their events was asked for.
    private fun focused(): AccessibilityNodeInfo? {
        val found = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (found?.isEditable == true) return found
        return typedIn?.takeIf { it.refresh() && it.isFocused && it.isEditable } ?: found
    }

    private fun caret(): Int = field?.textSelectionEnd?.takeIf { it >= 0 } ?: text.length

    private fun checked(now: String): List<Issue> = if (model.text == now) memory.pick(model.issues, caret()) else emptyList()

    override val fixing: Boolean get() = setup.autoFix

    // How long the last key must be old for the text to be checked: the phone alone does it as soon as it has fixed what it could.
    override val askAfter: Long get() = if (setup.ready) pauseFor(text, caretOrNull(), SENTENCE_PAUSE, setup.typingPause.toLong()) else AUTO_PAUSE

    // Whether the server there is does not answer, so the phone goes on alone.
    private val failing: Boolean get() = setup.ready && shared.lastFailure != null

    override fun now(): Long = SystemClock.uptimeMillis()

    override fun later(turn: Turn, delay: Long) {
        val task = waiting.getValue(turn)
        main.removeCallbacks(task)
        main.postDelayed(task, delay)
    }

    override fun steady(): Boolean {
        val node = field ?: return false
        return race?.broken != true && node.refresh() && memory.text == text && node.text?.toString() == text
    }

    override fun lookUp(text: String, found: (List<Issue>) -> Unit) {
        val node = field ?: return
        val chunks = finishedChunks(text, caret())
        quick.execute {
            val fixes = chunks.flatMap { chunk -> Proofreader.words(this, chunk.text).map { it.copy(start = it.start + chunk.from, end = it.end + chunk.from) } }
            main.post { if (field == node && memory.text == text) found(without(memory.pickQuick(fixes), setup.words)) }
        }
    }

    override fun known(found: List<Issue>): List<Issue> =
        checked(memory.text).filter { issue -> found.none { it.start < issue.end && issue.start < it.end } }

    // Writes fixes on their own, and offers to take them back.
    override fun write(fixes: List<Issue>): Boolean {
        val before = memory.text
        if (!write(fixes, alone = true)) return false
        memory.fixed(fixes)
        wrote(before)
        checker.learn(before, fixes)
        show()
        place()
        return true
    }

    private fun write(edits: List<Issue>, alone: Boolean): Boolean {
        val node = field ?: return false
        val value = applyIssues(memory.text, edits)
        val at = swapWords(node, memory.text, edits, alone) ?: return false
        race = Race(memory.text, value, at)
        mended = false
        main.removeCallbacks(refresh)
        main.postDelayed(refresh, SETTLE)
        for (after in CURSOR_CHECKS) main.postDelayed({ if (field == node && memory.text == value) returnCursor(node, value, at) }, after)
        return true
    }

    private fun wrote(before: String) {
        replaced = before
        writtenAt = SystemClock.uptimeMillis()
        text = memory.text
        model.refused = false
        main.removeCallbacks(waiting.getValue(Turn.ASK))
    }

    override fun undo(fix: Fix) {
        if (!reread()) return
        val held = memory.fixes.find { it.id == fix.id } ?: return place()
        val before = memory.text
        if (!write(listOf(Issue(held.at, held.until, held.suggestion, held.original, Kind.SPELLING, "")), alone = false)) {
            model.refused = true
            return
        }
        memory.undo(held)
        wrote(before)
        Underlined.turnedDown = memory.turnedDown
        sentenceAt(held.at, held.at)?.let { Proofreader.forget(this, it, held.original) }
        turns.ask()
    }

    override fun ignoreFix(fix: Fix) {
        undo(fix)
        wordOf(Issue(0, 0, fix.original, "", Kind.SPELLING, ""))?.let { setup.words += it }
    }

    private fun sentenceAt(start: Int, end: Int): String? =
        splitSentences(text).firstOrNull { start >= it.start && end <= it.start + it.text.length }?.text

    // A change typed by the person: what is known shows at once, and the check goes after a sentence ends or the typing pauses.
    private fun changed() {
        main.removeCallbacks(fade)
        model.refused = false
        show()
        turns.changed()
    }

    private fun caretOrNull(): Int? = field?.textSelectionEnd?.takeIf { it >= 0 }

    // Asks for the sentences not known yet, nearest to the cursor first, without waiting for any answer.
    override fun ask() {
        main.removeCallbacks(waiting.getValue(Turn.ASK))
        asked = text
        if (!setup.ready) {
            askHere()
            show()
            place()
            return
        }
        val now = text
        val caret = caretOrNull()
        worker.execute {
            checker.issues(now, 0, everything = true, caret = caret)
            main.post(landed)
        }
        show()
        place()
    }

    // Has the phone look at the sentences alone, as it does without a server.
    private fun askHere() {
        val now = text
        val caret = caretOrNull()
        worker.execute { here.issues(now, 0, everything = true, caret = caret) }
    }

    // Shows what is known of the field's text: the errors found so far, with a wave while the rest is on its way.
    private fun show() {
        if (field == null || !::checker.isInitialized) return
        val alone = !setup.ready
        val (known, progress) = checker.cached(text)
        val open = model.issues.getOrNull(model.index)
        val answered = if (alone) emptyList() else checker.answered(text)
        val own = if (alone || failing) here.cached(text).first.filter { outside(it, answered) } else emptyList()
        val looked = if (alone || failing) here.answered(text) else emptyList()
        val kept = carry(model.text, text, model.issues).filter { (alone || failing || it.options.isEmpty()) && outside(it, answered) && outside(it, looked) }
        model.text = text
        model.issues = without(apart((if (alone) emptyList() else known) + own + kept), setup.words).filter(memory::shows)
        model.failure = shared.lastFailure.takeIf { failing }
        model.index = keepOpen(model.issues, open)
        model.progress = progress.takeIf { setup.ready }
        val previous = model.badge
        model.badge = nextBadge(previous, model.issues.size, progress, asked == text && !alone, shared.lastFailure)
        if (model.badge == Badge.Clean && previous != Badge.Clean) {
            main.removeCallbacks(fade)
            main.postDelayed(fade, CLEAN_SHOWN)
        }
        val quiet = model.badge == Badge.Hidden || model.badge == Badge.Clean
        if (panelOpen && quiet && model.issues.isEmpty() && memory.fixes.isEmpty() && model.progress?.complete != false) closePanel()
    }

    private fun outside(issue: Issue, sentences: List<IntRange>): Boolean = sentences.none { issue.start >= it.first && issue.end <= it.last }

    // Leaves nothing of what was typed in memory, once the person turns the checking off.
    private fun forgetAll() {
        memories.clear()
        memory = FixMemory()
        forget()
    }

    private fun forget() {
        waiting.values.forEach(main::removeCallbacks)
        main.removeCallbacks(mend)
        race = null
        main.removeCallbacks(fade)
        field = null
        text = ""
        asked = null
        panelOpen = false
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
        val key = "$text|${model.issues.hashCode()}|${memory.fixes.hashCode()}|$box|$floor|$scrolls|$open|${Appearance.dark(this)}|${model.text == text}"
        if (key == drawn) return
        if (key != drawn?.substringBefore('#')) redraws = 0
        drawn = key
        if (model.text != text || !locates(node)) return overlay.showLines(emptyList())
        val palette = if (Appearance.dark(this)) Dark else Light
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
        if (!write(issues, alone = false)) {
            model.refused = true
            return
        }
        memory.chose(issues)
        wrote(before)
        checker.learn(before, issues)
        turns.ask()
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
        val problem = model.badge is Badge.Failed
        if (!problem && model.issues.isEmpty() && memory.fixes.isEmpty() && model.progress?.complete != false) return place()
        model.index = 0
        model.refused = false
        panelOpen = true
        place()
    }

    override fun apply(option: String?) {
        val shown = model.issues.getOrNull(model.index) ?: return
        if (!reread()) return
        val issue = model.issues.filter { key(it) == key(shown) }.minByOrNull { abs(it.start - shown.start) } ?: return place()
        rewrite(listOf(if (option == null) issue else issue.copy(suggestion = option)))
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
        ask()
    }
}
