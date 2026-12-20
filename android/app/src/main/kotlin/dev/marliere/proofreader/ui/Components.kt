package dev.marliere.proofreader.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.marliere.proofreader.R

private const val RING = "M12 3.5a8.5 8.5 0 1 0 0 17a8.5 8.5 0 1 0 0-17z"

// The line icons of the design, drawn on a 24-unit grid like the extension's SVGs.
enum class Glyph(val lines: String, val filled: String = "") {
    CHECK("M5 12.5l4.5 4.5L19 7.5"),
    CLOSE("M6.5 6.5l11 11M17.5 6.5l-11 11"),
    BACK("M19 12H5M11 6l-6 6 6 6"),
    PREVIOUS("M15 6l-6 6 6 6"),
    NEXT("M9 6l6 6-6 6"),
    DOWN("M6 9l6 6 6-6"),
    UP("M6 15l6-6 6 6"),
    UNDO("M9 6l-5 5 5 5M4 11h11a4 4 0 0 1 4 4v3"),
    ALERT("M12 6.5v7M12 17.4v.1"),
    CHAT("M5.5 4.5h13a1.5 1.5 0 0 1 1.5 1.5v9a1.5 1.5 0 0 1-1.5 1.5H12l-4 3.5v-3.5H5.5A1.5 1.5 0 0 1 4 15V6a1.5 1.5 0 0 1 1.5-1.5zM8 8.7h8M8 12.2h5"),
    BAN("${RING}M6 6l12 12"),
    HALF(RING, "M12 3.5a8.5 8.5 0 0 1 0 17z"),
    HELP("${RING}M9.6 9.6a2.5 2.5 0 1 1 3.5 2.3c-.8.4-1.1.9-1.1 1.7M12 16.4v.1"),
}

@Composable
fun GlyphIcon(glyph: Glyph, color: Color, size: Dp = 22.dp, stroke: Float = 1.9f) {
    val lines = remember(glyph) { PathParser().parsePathString(glyph.lines).toPath() }
    val filled = remember(glyph) { PathParser().parsePathString(glyph.filled).toPath() }
    Canvas(Modifier.size(size)) {
        scale(this.size.width / 24f, pivot = Offset.Zero) {
            drawPath(lines, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(filled, color)
        }
    }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, glyph: Glyph? = null, enabled: Boolean = true) {
    val palette = LocalPalette.current
    Row(
        modifier
            .defaultMinSize(minHeight = 50.dp)
            .alpha(if (enabled) 1f else 0.6f)
            .clip(RoundedCornerShape(14.dp))
            .background(palette.accent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (glyph != null) {
            GlyphIcon(glyph, Color.White, 18.dp, 2.4f)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, glyph: Glyph? = null, small: Boolean = false) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .defaultMinSize(minHeight = if (small) 44.dp else 50.dp)
            .clip(shape)
            .background(palette.surface)
            .border(BorderStroke(1.dp, palette.line), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (glyph != null) {
            GlyphIcon(glyph, palette.muted, 17.dp, 2.2f)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = palette.text, fontSize = if (small) 14.sp else 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    }
}

// A word to tap, as tall as a button.
@Composable
fun TextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, label: String? = null, size: TextUnit = 14.sp) {
    val palette = LocalPalette.current
    Box(
        modifier
            .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .then(if (label == null) Modifier else Modifier.semantics { contentDescription = label }),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(text, color = palette.link, fontSize = size, fontWeight = FontWeight.SemiBold)
    }
}

// A round button with one icon, for the actions that stay in place on each row.
@Composable
fun GlyphButton(glyph: Glyph, label: String, filled: Boolean = false, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .then(if (filled) Modifier.background(palette.applyBg) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(glyph, if (filled) palette.applyFg else palette.muted, if (filled) 20.dp else 22.dp, if (filled) 2.4f else 2.1f)
    }
}

@Composable
fun Dot(color: Color, size: Dp = 9.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color))
}

@Composable
fun Logo(size: Dp = 36.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(LocalPalette.current.logo), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.ic_mark), contentDescription = null, modifier = Modifier.size(size * 0.62f))
    }
}

@Composable
fun Brand() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Logo()
        Text(stringResource(R.string.app_name), color = LocalPalette.current.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

// One screen of the app, scrolled as a whole.
@Composable
fun Screen(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(LocalPalette.current.page)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        content = content,
    )
}

// The top of a screen reached from the first one.
@Composable
fun TopBar(title: String, back: () -> Unit) {
    val palette = LocalPalette.current
    val label = stringResource(R.string.back)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier.offset(x = (-10).dp).size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = back).semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            GlyphIcon(Glyph.BACK, palette.text, 24.dp, 2f)
        }
        Headline(title, 26.sp)
    }
}

enum class Underline { NONE, FIXED, WRONG }

// A title whose word between brackets gets the line the bubble draws under words.
@Composable
fun Headline(text: String, size: TextUnit = 30.sp, underline: Underline = Underline.NONE) =
    Lined(text, underline, TextStyle(fontSize = size, lineHeight = size * 1.27f, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp, lineBreak = LineBreak.Heading), 3.dp, 7.dp, Modifier.semantics { heading() })

// A sentence whose word between brackets looks as it does in a field.
@Composable
fun Marked(text: String, fixed: Boolean = true) =
    Lined(text, if (fixed) Underline.FIXED else Underline.WRONG, TextStyle(fontSize = 17.sp, lineHeight = 28.sp), 2.dp, 4.dp)

@Composable
private fun Lined(text: String, underline: Underline, style: TextStyle, thickness: Dp, below: Dp, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val start = text.indexOf('[')
    val end = text.indexOf(']') - 1
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text.filterNot { it in "[]" },
        color = palette.text, style = style, onTextLayout = { layout = it },
        modifier = modifier.drawBehind {
            val lines = layout ?: return@drawBehind
            if (underline == Underline.NONE || start < 0 || end > lines.layoutInput.text.length) return@drawBehind
            val fixed = underline == Underline.FIXED
            val dash = if (fixed) PathEffect.dashPathEffect(floatArrayOf(thickness.toPx() * 2, thickness.toPx() * 1.4f)) else null
            for (line in lines.getLineForOffset(start)..lines.getLineForOffset(end - 1)) {
                val from = lines.getHorizontalPosition(maxOf(start, lines.getLineStart(line)), true)
                val until = lines.getHorizontalPosition(minOf(end, lines.getLineEnd(line, true)), true)
                val y = lines.getLineBaseline(line) + below.toPx()
                drawLine(if (fixed) palette.ok else palette.spelling, Offset(from, y), Offset(until, y), thickness.toPx(), pathEffect = dash)
            }
        },
    )
}

@Composable
fun SectionTitle(text: String) {
    Text(text, color = LocalPalette.current.text, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
}

@Composable
fun Body(text: String, color: Color = LocalPalette.current.muted) {
    Text(text, color = color, fontSize = 15.sp, lineHeight = 22.sp)
}

@Composable
fun Note(text: String) {
    Text(text, color = LocalPalette.current.muted, fontSize = 13.sp, lineHeight = 19.sp)
}

// Rows on one card, with a line between each two.
@Composable
fun Group(vararg rows: @Composable () -> Unit) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(palette.surface)) {
        rows.forEachIndexed { i, row ->
            if (i > 0) Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(1.dp).background(palette.line))
            row()
        }
    }
}

@Composable
fun Labels(title: String, text: String?, modifier: Modifier = Modifier, color: Color = LocalPalette.current.muted) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, color = LocalPalette.current.text, fontSize = 16.sp, lineHeight = 22.sp)
        if (text != null) Text(text, color = color, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

@Composable
fun ToggleRow(title: String, text: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val palette = LocalPalette.current
    val shift by animateDpAsState(if (checked) 20.dp else 0.dp, label = "switch")
    Row(
        Modifier
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .alpha(if (enabled) 1f else 0.5f)
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Labels(title, text, Modifier.weight(1f))
        Box(Modifier.size(52.dp, 32.dp).clip(CircleShape).background(if (checked) palette.accent else palette.edge).padding(4.dp)) {
            Box(Modifier.offset(x = shift).size(24.dp).clip(CircleShape).background(Color.White))
        }
    }
}

@Composable
fun LinkRow(glyph: Glyph, title: String, text: String?, color: Color = LocalPalette.current.muted, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier
            .clickable(role = Role.Button, onClick = onClick)
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        GlyphIcon(glyph, palette.muted)
        Labels(title, text, Modifier.weight(1f), color)
        GlyphIcon(Glyph.NEXT, palette.muted, 20.dp)
    }
}

@Composable
fun Badge(good: Boolean, size: Dp = 28.dp) {
    val palette = LocalPalette.current
    Box(Modifier.size(size).clip(CircleShape).background(if (good) palette.okBg else palette.warnBg), contentAlignment = Alignment.Center) {
        GlyphIcon(if (good) Glyph.CHECK else Glyph.ALERT, if (good) palette.ok else palette.warn, size * 0.6f, 2.6f)
    }
}

// Something that works or needs the person, with what to do about it.
@Composable
fun StateRow(good: Boolean, title: String, text: String, action: (@Composable ColumnScope.() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Badge(good)
            Labels(title, text, Modifier.weight(1f))
        }
        action?.invoke(this)
    }
}

// A question that opens its answer under it.
@Composable
fun Fold(title: String, content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalPalette.current
    var open by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(palette.surface)) {
        Row(
            Modifier.clickable(role = Role.Button) { open = !open }.fillMaxWidth().defaultMinSize(minHeight = 56.dp).padding(start = 16.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, color = palette.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
            GlyphIcon(if (open) Glyph.UP else Glyph.DOWN, palette.muted, 20.dp)
        }
        if (open) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), content = content)
    }
}
