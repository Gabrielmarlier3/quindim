package dev.marliere.proofreader.bubble

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.marliere.proofreader.R
import dev.marliere.proofreader.check.CheckResult
import dev.marliere.proofreader.check.Issue
import dev.marliere.proofreader.check.Progress
import dev.marliere.proofreader.check.around
import dev.marliere.proofreader.check.wordOf
import dev.marliere.proofreader.errorText
import dev.marliere.proofreader.fixPreview
import dev.marliere.proofreader.kindColor
import dev.marliere.proofreader.kindLabel
import dev.marliere.proofreader.ui.Dot
import dev.marliere.proofreader.ui.Glyph
import dev.marliere.proofreader.ui.GlyphButton
import dev.marliere.proofreader.ui.GlyphIcon
import dev.marliere.proofreader.ui.LocalPalette
import dev.marliere.proofreader.ui.PrimaryButton
import dev.marliere.proofreader.ui.SecondaryButton
import dev.marliere.proofreader.ui.TextAction
import kotlinx.coroutines.delay

private val countColor = Color(0xFFD13B40)
private val checkingColor = Color(0xFF6B6E78)
private val problemColor = Color(0xFF60646C)
private val cleanColor = Color(0xFF1F7F52)
private const val WAVE_MS = 900
private const val CLEAN_STAYS_MS = 1_200L
private const val CLEAN_FADES_MS = 300
private const val WAVE_STEP_MS = 150
private const val PANEL_DP = 340

sealed interface Badge {
    data object Hidden : Badge
    data object Checking : Badge
    data class Count(val count: Int, val pending: Boolean = false) : Badge
    data class Failed(val error: String, val resetsAt: String?) : Badge
    data object Clean : Badge
}

// The bubble's state after a change: the count while errors are known, dots while asking, a check right after a check
// of the whole text finds nothing, or nothing at all.
fun nextBadge(previous: Badge, issues: Int, progress: Progress, asked: Boolean, failure: CheckResult.Failed?): Badge {
    val checking = asked && progress.waiting
    return when {
        issues > 0 -> Badge.Count(issues, pending = checking)
        checking -> Badge.Checking
        asked && !progress.complete && failure != null -> Badge.Failed(failure.error, failure.resetsAt)
        asked && progress.complete && (previous == Badge.Checking || previous is Badge.Count || previous == Badge.Clean) -> Badge.Clean
        else -> Badge.Hidden
    }
}

interface BubbleActions {
    fun open()
    fun apply(option: String? = null)
    fun ignore()
    fun previous()
    fun next()
    fun fixAll()
    fun close()
    fun retry()
    fun undo(fix: Fix)
    fun ignoreFix(fix: Fix)
    fun ignoreAlways()
    fun turnOffApp()
}

// What the bubble and its panel show, changed by the service on the main thread.
class BubbleModel {
    var badge by mutableStateOf<Badge>(Badge.Hidden)
    var text by mutableStateOf("")
    var issues by mutableStateOf<List<Issue>>(emptyList())
    var index by mutableIntStateOf(0)
    var refused by mutableStateOf(false)
    var maxHeight by mutableIntStateOf(0)
    var progress by mutableStateOf<Progress?>(null)
    var failure by mutableStateOf<CheckResult.Failed?>(null)
    var fixes by mutableStateOf<List<Fix>>(emptyList())
}

// The pill next to the field: the number of errors, dots while checking, an exclamation mark when it cannot check, or an
// arrow when what is left to see is what it fixed on its own.
@Composable
fun BubbleChip(model: BubbleModel, actions: BubbleActions) {
    val badge = model.badge
    val fixed = model.fixes.isNotEmpty() && (badge == Badge.Hidden || badge == Badge.Clean)
    val (label, color) = if (fixed) "" to cleanColor else when (badge) {
        is Badge.Count -> badge.count.toString() to countColor
        Badge.Checking -> "···" to checkingColor
        Badge.Clean -> "" to cleanColor
        else -> "!" to problemColor
    }
    val description = if (fixed) stringResource(R.string.bubble_fixed) else when (badge) {
        is Badge.Count -> pluralStringResource(R.plurals.bubble_count, badge.count, badge.count)
        Badge.Checking -> stringResource(R.string.bubble_checking)
        Badge.Clean -> stringResource(R.string.bubble_clean)
        else -> stringResource(R.string.bubble_failed)
    }
    val fading = remember { Animatable(1f) }
    LaunchedEffect(badge, fixed) {
        fading.snapTo(1f)
        if (badge == Badge.Clean && !fixed) {
            delay(CLEAN_STAYS_MS)
            fading.animateTo(0f, tween(CLEAN_FADES_MS))
        }
    }
    Box(
        Modifier
            .size(BUBBLE_DP.dp)
            .graphicsLayer { alpha = fading.value }
            .clickable(interactionSource = null, indication = null, role = Role.Button) { actions.open() }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Pill(color) {
            when {
                fixed -> GlyphIcon(Glyph.UNDO, Color.White, 17.dp, stroke = 2.8f)
                badge == Badge.Checking -> Wave()
                badge == Badge.Clean -> GlyphIcon(Glyph.CHECK, Color.White, 17.dp, stroke = 3f)
                badge is Badge.Count && badge.pending -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(4.dp))
                    Wave(dot = 3.dp, gap = 2.dp)
                }
                else -> Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun Pill(color: Color, content: @Composable () -> Unit) {
    Box(
        Modifier
            .defaultMinSize(minWidth = 28.dp)
            .height(28.dp)
            .shadow(3.dp, CircleShape)
            .clip(CircleShape)
            .background(color)
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) { content() }
}

// The bubble as it looks after a fix of its own, to show in the app.
@Composable
fun FixedPill() = Pill(cleanColor) { GlyphIcon(Glyph.UNDO, Color.White, 17.dp, stroke = 2.8f) }

// Three dots that rise one after the other, while the server has not answered yet.
@Composable
private fun Wave(dot: Dp = 4.dp, gap: Dp = 3.dp) {
    val wave = rememberInfiniteTransition(label = "wave")
    Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { i ->
            val lift by wave.animateFloat(
                initialValue = 0f,
                targetValue = 0f,
                animationSpec = infiniteRepeatable(
                    animation = keyframes {
                        durationMillis = WAVE_MS
                        0f at 0
                        -3f at WAVE_MS / 4 using FastOutSlowInEasing
                        0f at WAVE_MS / 2 using FastOutSlowInEasing
                    },
                    initialStartOffset = StartOffset(i * WAVE_STEP_MS),
                ),
                label = "dot$i",
            )
            Box(
                Modifier
                    .offset { IntOffset(0, lift.dp.roundToPx()) }
                    .size(dot)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White),
            )
        }
    }
}

// The card that goes through the errors one at a time, or says why the bubble cannot check. With more than one it keeps its height, so the buttons stay put from one to the next.
@Composable
fun PanelCard(model: BubbleModel, actions: BubbleActions) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(20.dp)
    val most = minOf(with(LocalDensity.current) { model.maxHeight.toDp() }, PANEL_DP.dp)
    val issue = model.issues.getOrNull(model.index).takeIf { model.badge !is Badge.Failed }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .then(if (issue != null && model.issues.size > 1) Modifier.height(most) else Modifier.heightIn(max = most))
            .shadow(8.dp, shape)
            .clip(shape)
            .background(palette.surface)
            .border(1.dp, palette.line, shape),
    ) {
        val badge = model.badge
        when {
            issue != null -> Walk(model, issue, actions)
            badge is Badge.Failed -> Failure(model, badge, actions)
            else -> Waiting(model, actions)
        }
    }
}

// What may not fit in the card, between what stays at its top and at its bottom.
@Composable
private fun ColumnScope.Middle(fill: Boolean = false, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.weight(1f, fill).verticalScroll(rememberScrollState()), content = content)

@Composable
private fun ColumnScope.Failure(model: BubbleModel, badge: Badge.Failed, actions: BubbleActions) {
    Head(actions) { Title(stringResource(R.string.fix_failed_title)) }
    Middle {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Reason(errorText(LocalContext.current, badge.error, badge.resetsAt), Modifier.padding(horizontal = 4.dp))
            SecondaryButton(stringResource(R.string.fix_retry), { actions.retry() }, Modifier.fillMaxWidth())
        }
        Fixed(model, actions)
    }
}

@Composable
private fun Head(actions: BubbleActions, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        content()
        GlyphButton(Glyph.CLOSE, stringResource(R.string.fix_close)) { actions.close() }
    }
}

@Composable
private fun RowScope.Title(text: String) {
    Text(text, color = LocalPalette.current.text, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
}

@Composable
private fun Reason(text: String, modifier: Modifier = Modifier, color: Color = LocalPalette.current.muted) {
    Text(text, color = color, fontSize = 14.sp, lineHeight = 21.sp, modifier = modifier)
}

@Composable
private fun Line() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(LocalPalette.current.soft))
}

// The panel with no error to show: whether the check is still on, when there is a server to check, and what was fixed on its own.
@Composable
private fun ColumnScope.Waiting(model: BubbleModel, actions: BubbleActions) {
    val checking = model.progress?.complete == false
    Head(actions) { Title(stringResource(if (model.progress == null) R.string.walk_fixed else if (checking) R.string.bubble_checking else R.string.bubble_clean)) }
    Middle {
        if (checking) Reason(stringResource(R.string.bubble_checking_text), Modifier.padding(start = 18.dp, end = 18.dp, bottom = 18.dp))
        Fixed(model, actions, titled = model.progress == null)
    }
}

// The words swapped on their own, the latest first, each with its way back.
@Composable
private fun Fixed(model: BubbleModel, actions: BubbleActions, refused: Boolean = model.refused, titled: Boolean = false) {
    if (model.fixes.isEmpty()) return
    val palette = LocalPalette.current
    if (!titled) {
        Line()
        Text(
            stringResource(R.string.walk_fixed), color = palette.muted, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 8.dp),
        )
    }
    if (refused) Reason(stringResource(R.string.walk_refused), Modifier.padding(start = 18.dp, end = 18.dp, bottom = 12.dp), palette.warn)
    for (fix in model.fixes.asReversed()) {
        Line()
        Row(Modifier.padding(start = 18.dp, end = 14.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = palette.muted)) { append("${fix.original} → ") }
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(fix.suggestion) }
                    },
                    color = palette.text, fontSize = 17.sp, lineHeight = 24.sp,
                )
                if (fix.original.none(Char::isWhitespace)) {
                    TextAction(stringResource(R.string.walk_ignore_always), { actions.ignoreFix(fix) }, label = stringResource(R.string.walk_ignore_word, fix.original), size = 13.sp)
                }
            }
            SecondaryButton(stringResource(R.string.walk_undo), { actions.undo(fix) }, glyph = Glyph.UNDO, small = true)
        }
    }
}

@Composable
private fun ColumnScope.Walk(model: BubbleModel, issue: Issue, actions: BubbleActions) {
    val palette = LocalPalette.current
    val total = model.issues.size
    Head(actions) {
        Dot(kindColor(palette, issue.kind))
        Spacer(Modifier.width(8.dp))
        Title(stringResource(kindLabel(issue.kind)))
        if (total > 1) {
            GlyphButton(Glyph.PREVIOUS, stringResource(R.string.walk_previous)) { actions.previous() }
            Text(stringResource(R.string.walk_position, model.index + 1, total), color = palette.muted, fontSize = 14.sp)
            GlyphButton(Glyph.NEXT, stringResource(R.string.walk_next)) { actions.next() }
        }
    }
    Middle(fill = total > 1) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                fixPreview(palette, around(model.text, issue.start, issue.end), issue, stringResource(R.string.fix_remove)),
                color = palette.text, fontSize = 18.sp, lineHeight = 27.sp,
            )
            if (issue.reason.isNotBlank()) Reason(issue.reason)
            if (model.refused) Reason(stringResource(R.string.walk_refused), color = palette.warn)
        }
        val note = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp)
        model.progress?.takeIf { !it.complete && it.waiting }?.let { progress ->
            Reason(pluralStringResource(R.plurals.walk_checking_rest, progress.total, progress.done, progress.total), note)
        }
        if (model.failure != null) {
            Reason(stringResource(R.string.walk_alone), Modifier.padding(horizontal = 18.dp))
            TextAction(stringResource(R.string.fix_retry), { actions.retry() }, Modifier.padding(horizontal = 18.dp))
        }
        Fixed(model, actions, refused = false)
    }
    Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (issue.options.isEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton(stringResource(R.string.walk_apply), { actions.apply() }, Modifier.weight(1f), Glyph.CHECK)
                SecondaryButton(stringResource(R.string.walk_ignore), { actions.ignore() })
            }
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (option in issue.options) PrimaryButton(option, { actions.apply(option) })
            }
        }
        val together = model.issues.count { !it.ask }
        if (total > 1 && together > 0) SecondaryButton(pluralStringResource(R.plurals.walk_fix_all, together, together), { actions.fixAll() }, Modifier.fillMaxWidth())
    }
    Line()
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        if (issue.options.isNotEmpty()) TextAction(stringResource(R.string.walk_ignore), { actions.ignore() })
        if (wordOf(issue) != null) TextAction(stringResource(R.string.walk_ignore_always), { actions.ignoreAlways() })
        TextAction(stringResource(R.string.walk_off_app), { actions.turnOffApp() })
    }
}

const val BUBBLE_DP = 44
