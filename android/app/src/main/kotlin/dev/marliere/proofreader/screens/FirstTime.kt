package dev.marliere.proofreader.screens

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.marliere.proofreader.R
import dev.marliere.proofreader.ui.Body
import dev.marliere.proofreader.ui.Brand
import dev.marliere.proofreader.ui.Fold
import dev.marliere.proofreader.ui.Headline
import dev.marliere.proofreader.ui.Labels
import dev.marliere.proofreader.ui.LocalPalette
import dev.marliere.proofreader.ui.Note
import dev.marliere.proofreader.ui.Palette
import dev.marliere.proofreader.ui.PrimaryButton
import dev.marliere.proofreader.ui.Screen
import dev.marliere.proofreader.ui.SectionTitle
import dev.marliere.proofreader.ui.TextAction

// What Quindim does and the steps to turn the bubble on, for who just installed it or turned it off.
@Composable
fun FirstTime(phone: Phone) = Screen {
    val palette = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Brand()
        Headline(stringResource(R.string.tagline))
        Text(fixes(palette, stringResource(R.string.first_example)), color = palette.muted, fontSize = 20.sp, lineHeight = 30.sp)
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SectionTitle(stringResource(R.string.first_steps))
        Step(1, stringResource(R.string.first_open), stringResource(R.string.first_open_text))
        Step(2, stringResource(R.string.first_find), stringResource(R.string.first_find_text))
        Step(3, stringResource(R.string.first_switch), stringResource(R.string.first_switch_text))
    }
    PrimaryButton(stringResource(R.string.bubble_open), phone::openAccessibility, Modifier.fillMaxWidth())
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Fold(stringResource(R.string.first_gray)) {
            Body(stringResource(R.string.bubble_restricted))
            TextAction(stringResource(R.string.first_app_info), phone::openAppInfo)
        }
    }
    Note(stringResource(R.string.bubble_privacy))
}

@Composable
private fun Step(number: Int, title: String, text: String) {
    val palette = LocalPalette.current
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(palette.applyBg), contentAlignment = Alignment.Center) {
            Text("$number", color = palette.applyFg, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Labels(title, text, Modifier.weight(1f))
    }
}

// Writes "[wrong>right]" as a word struck through and the one in its place.
fun fixes(palette: Palette, text: String): AnnotatedString = buildAnnotatedString {
    var at = 0
    for (fix in Regex("\\[(.+?)>(.+?)]").findAll(text)) {
        append(text.substring(at, fix.range.first))
        withStyle(SpanStyle(color = palette.del, textDecoration = TextDecoration.LineThrough)) { append(fix.groupValues[1]) }
        append(" ")
        withStyle(SpanStyle(color = palette.ins, fontWeight = FontWeight.SemiBold)) { append(fix.groupValues[2]) }
        at = fix.range.last + 1
    }
    append(text.substring(at))
}
