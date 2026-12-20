package dev.marliere.proofreader.screens

import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.widget.EditText
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.widget.doAfterTextChanged
import dev.marliere.proofreader.BuildConfig
import dev.marliere.proofreader.R
import dev.marliere.proofreader.ui.Appearance
import dev.marliere.proofreader.ui.Body
import dev.marliere.proofreader.ui.Brand
import dev.marliere.proofreader.ui.Glyph
import dev.marliere.proofreader.ui.Group
import dev.marliere.proofreader.ui.Headline
import dev.marliere.proofreader.ui.LinkRow
import dev.marliere.proofreader.ui.LocalPalette
import dev.marliere.proofreader.ui.Look
import dev.marliere.proofreader.ui.Note
import dev.marliere.proofreader.ui.PrimaryButton
import dev.marliere.proofreader.ui.Screen
import dev.marliere.proofreader.ui.SectionTitle
import dev.marliere.proofreader.ui.ToggleRow
import dev.marliere.proofreader.ui.Underline

// The first screen: whether it is working, a field to try it, the two main switches and the way to everything else.
@Composable
fun Home(phone: Phone, go: (Place) -> Unit) = Screen {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Brand()
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when {
                !phone.bubbleOn -> {
                    Headline(stringResource(R.string.home_missing), underline = Underline.WRONG)
                    Body(stringResource(R.string.home_missing_text))
                }
                !phone.enabled -> {
                    Headline(stringResource(R.string.home_paused))
                    Body(stringResource(R.string.home_paused_text))
                }
                else -> {
                    Headline(if (phone.offApps.isEmpty()) stringResource(R.string.home_on) else pluralStringResource(R.plurals.home_on_except, phone.offApps.size, phone.offApps.size), underline = Underline.FIXED)
                    Body(stringResource(if (phone.autoFix) R.string.home_on_text else R.string.home_on_underlined))
                }
            }
        }
        if (!phone.bubbleOn) PrimaryButton(stringResource(R.string.home_turn_on), { go(Place.FIRST_TIME) }, Modifier.fillMaxWidth())
    }
    if (phone.bubbleOn && phone.enabled) TryHere()
    Group(
        { ToggleRow(stringResource(R.string.correction_enabled), null, phone.enabled, onChange = phone::enable) },
        { ToggleRow(stringResource(R.string.correction_auto_fix), stringResource(R.string.correction_auto_fix_hint), phone.autoFix && phone.enabled, phone.enabled, phone::fixAlone) },
    )
    val palette = LocalPalette.current
    val failing = phone.health.answer.let { it != null && it != "ok" }
    Group(
        {
            LinkRow(
                Glyph.CHAT, stringResource(R.string.grammar_title),
                stringResource(if (!phone.ready) R.string.grammar_off else if (failing) R.string.grammar_failing else R.string.grammar_on),
                if (!phone.ready) palette.muted else if (failing) palette.warn else palette.ok,
            ) { go(Place.GRAMMAR) }
        },
        { LinkRow(Glyph.BAN, stringResource(R.string.ignored_title), ignoredCount(phone.words.size, phone.offApps.size)) { go(Place.IGNORED) } },
        { LinkRow(Glyph.HALF, stringResource(R.string.look_title), stringResource(lookName(Appearance.of(LocalContext.current)))) { go(Place.LOOK) } },
        { LinkRow(Glyph.HELP, stringResource(R.string.settings_how), null) { go(Place.HOW_TO) } },
    )
    Note(stringResource(R.string.settings_about, BuildConfig.VERSION_NAME))
}

fun lookName(look: Look): Int = when (look) {
    Look.AUTO -> R.string.look_auto
    Look.LIGHT -> R.string.look_light
    Look.DARK -> R.string.look_dark
}

@Composable
private fun ignoredCount(words: Int, apps: Int): String {
    val ofWords = pluralStringResource(R.plurals.ignored_words, words, words)
    val ofApps = pluralStringResource(R.plurals.ignored_apps, apps, apps)
    return when {
        words == 0 && apps == 0 -> stringResource(R.string.ignored_none)
        apps == 0 -> ofWords
        words == 0 -> ofApps
        else -> stringResource(R.string.ignored_both, ofWords, ofApps)
    }
}

// A field of the app itself that the bubble watches like any other, to see it work: a native one, where the lines fall in their place.
@Composable
private fun TryHere() {
    val palette = LocalPalette.current
    val example = stringResource(R.string.try_example)
    var text by rememberSaveable { mutableStateOf("") }
    val shape = RoundedCornerShape(18.dp)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle(stringResource(R.string.try_title))
        AndroidView(
            factory = { context ->
                EditText(context).apply {
                    id = R.id.try_here
                    background = null
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                    gravity = Gravity.TOP or Gravity.START
                    minLines = 2
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                    val edge = (16 * resources.displayMetrics.density).toInt()
                    setPadding(edge, edge, edge, edge)
                    setText(text)
                    doAfterTextChanged { text = it?.toString().orEmpty() }
                }
            },
            update = {
                it.hint = example
                it.setTextColor(palette.text.toArgb())
                it.setHintTextColor(palette.muted.toArgb())
                it.textCursorDrawable?.setTint(palette.accent.toArgb())
            },
            modifier = Modifier.clip(shape).background(palette.surface).border(1.5.dp, palette.edge, shape).fillMaxWidth(),
        )
        Note(stringResource(if (text.isEmpty()) R.string.try_how else R.string.try_bubble))
    }
}
