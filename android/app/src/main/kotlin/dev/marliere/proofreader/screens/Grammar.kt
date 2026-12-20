package dev.marliere.proofreader.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.marliere.proofreader.R
import dev.marliere.proofreader.check.LONGEST_PAUSE
import dev.marliere.proofreader.check.SHORTEST_PAUSE
import dev.marliere.proofreader.check.pauseOf
import dev.marliere.proofreader.errorText
import dev.marliere.proofreader.ui.Badge
import dev.marliere.proofreader.ui.Body
import dev.marliere.proofreader.ui.Group
import dev.marliere.proofreader.ui.Labels
import dev.marliere.proofreader.ui.LocalPalette
import dev.marliere.proofreader.ui.Note
import dev.marliere.proofreader.ui.PrimaryButton
import dev.marliere.proofreader.ui.Screen
import dev.marliere.proofreader.ui.SecondaryButton
import dev.marliere.proofreader.ui.SectionTitle
import dev.marliere.proofreader.ui.StateRow
import dev.marliere.proofreader.ui.TextAction
import dev.marliere.proofreader.ui.TopBar
import kotlin.math.roundToInt

private val unreachable = setOf("offline", "dns", "blocked")

// Grammar through a server of the person's own: what it is and how to turn it on, or how it is doing.
@Composable
fun Grammar(phone: Phone, back: () -> Unit) = Screen {
    TopBar(stringResource(R.string.grammar_title), back)
    var editing by remember { mutableStateOf(false) }
    if (!phone.ready) {
        Offer(phone)
        ServerForm(phone) {}
        Note(stringResource(R.string.grammar_privacy))
        return@Screen
    }
    Status(phone)
    if (editing) {
        ServerForm(phone) { editing = false }
    } else {
        Group({ Address(phone) { editing = true } }, { Pause(phone) })
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(stringResource(R.string.grammar_here))
        val vpn = phone.health.vpn
        if (vpn == null) Group({ Checker(phone) }, { Background(phone) })
        else Group({ Checker(phone) }, { Background(phone) }, { StateRow(vpn, stringResource(R.string.vpn_title), stringResource(if (vpn) R.string.health_vpn_on else R.string.health_vpn_off)) })
    }
    phone.answers?.takeIf { it.memory + it.model > 0 }?.let { week ->
        Note(stringResource(R.string.health_memory, week.memory, week.memory + week.model))
    }
}

@Composable
private fun Offer(phone: Phone) {
    Group({ Example(stringResource(R.string.grammar_example_here), R.string.grammar_example_here_fix) }, { Example(stringResource(R.string.grammar_example_ai), R.string.grammar_example_ai_fix) })
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Body(stringResource(R.string.settings_server_hint))
        TextAction(stringResource(R.string.grammar_how), { phone.openSite("gramatica-com-ia/") })
    }
}

@Composable
private fun Example(title: String, fix: Int) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = palette.muted, fontSize = 13.sp, lineHeight = 18.sp)
        Text(fixes(palette, stringResource(fix)), color = palette.text, fontSize = 16.sp, lineHeight = 24.sp)
    }
}

@Composable
private fun Status(phone: Phone) {
    val palette = LocalPalette.current
    val state = phone.health
    val good = state.answer == null || state.answer == "ok"
    val title = when {
        phone.testing -> R.string.settings_testing
        state.answer == null -> R.string.grammar_saved
        good -> R.string.grammar_answering
        state.answer in unreachable -> R.string.grammar_silent
        else -> R.string.grammar_failed
    }
    val text = when {
        state.answer == null -> stringResource(R.string.health_never_answered)
        good -> stringResource(R.string.health_answered_ok, phone.ago(state.answeredAt ?: 0L))
        state.answer == "check_failed" -> stringResource(R.string.grammar_meanwhile)
        else -> "${errorText(LocalContext.current, state.answer.orEmpty())} ${stringResource(R.string.grammar_meanwhile)}"
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Badge(good)
                Text(stringResource(title), color = palette.text, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
            }
            Body(text)
        }
        val label = stringResource(R.string.settings_test)
        if (good) SecondaryButton(label, phone::test, Modifier.fillMaxWidth()) else PrimaryButton(label, phone::test, Modifier.fillMaxWidth(), enabled = !phone.testing)
    }
}

@Composable
private fun Address(phone: Phone, edit: () -> Unit) {
    Row(Modifier.defaultMinSize(minHeight = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Labels(stringResource(R.string.grammar_address), phone.serverUrl.substringAfter("://"), Modifier.weight(1f))
        TextAction(stringResource(R.string.grammar_edit), edit, label = stringResource(R.string.grammar_edit_label))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Pause(phone: Phone) {
    val palette = LocalPalette.current
    var pause by remember { mutableFloatStateOf(phone.typingPause.toFloat()) }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row {
            Text(stringResource(R.string.correction_pause), color = palette.text, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.weight(1f))
            Text(stringResource(R.string.correction_pause_seconds, pause / 1000), color = palette.muted, fontSize = 16.sp, lineHeight = 22.sp)
        }
        val label = stringResource(R.string.correction_pause)
        Slider(
            value = pause,
            onValueChange = { pause = pauseOf(it.roundToInt()).toFloat() },
            onValueChangeFinished = { phone.pauseFor(pause.roundToInt()) },
            valueRange = SHORTEST_PAUSE.toFloat()..LONGEST_PAUSE.toFloat(),
            thumb = { Box(Modifier.size(24.dp).clip(CircleShape).background(palette.accent)) },
            track = {
                SliderDefaults.Track(
                    it, Modifier.height(6.dp), drawStopIndicator = null, thumbTrackGapSize = 0.dp,
                    colors = SliderDefaults.colors(activeTrackColor = palette.accent, inactiveTrackColor = palette.line),
                )
            },
            modifier = Modifier.semantics { contentDescription = label },
        )
        Note(stringResource(R.string.correction_pause_hint))
    }
}

@Composable
private fun Checker(phone: Phone) {
    val palette = LocalPalette.current
    if (phone.active) return StateRow(true, stringResource(R.string.settings_checker), stringResource(R.string.settings_checker_on))
    var shown by remember { mutableStateOf(false) }
    StateRow(false, stringResource(R.string.settings_checker), stringResource(R.string.settings_checker_off)) {
        when {
            phone.canSelect -> SecondaryButton(stringResource(R.string.settings_checker_select), phone::select, Modifier.fillMaxWidth(), small = true)
            !shown -> SecondaryButton(stringResource(R.string.settings_checker_how), { shown = true }, Modifier.fillMaxWidth(), small = true)
            else -> {
                Note(stringResource(R.string.settings_checker_adb))
                SelectionContainer {
                    Text(
                        "adb shell pm grant dev.marliere.proofreader android.permission.WRITE_SECURE_SETTINGS",
                        color = palette.text, fontSize = 12.sp, lineHeight = 18.sp, fontFamily = FontFamily.Monospace,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(palette.kbd).padding(10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Background(phone: Phone) {
    val title = stringResource(R.string.background_title)
    if (phone.unrestricted) return StateRow(true, title, stringResource(R.string.background_on))
    StateRow(false, title, stringResource(R.string.background_off)) {
        SecondaryButton(stringResource(R.string.background_allow), phone::allowBackground, Modifier.fillMaxWidth(), small = true)
    }
}

// The address and key of the server, saved and tried in one go.
@Composable
private fun ServerForm(phone: Phone, done: () -> Unit) {
    val palette = LocalPalette.current
    var address by remember { mutableStateOf(phone.serverUrl) }
    var key by remember { mutableStateOf(phone.accessKey) }
    var shown by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Field(stringResource(R.string.settings_address), address, stringResource(R.string.settings_address_example), KeyboardType.Uri) { address = it }
        Field(
            stringResource(R.string.settings_key), key, stringResource(R.string.settings_key_example), KeyboardType.Password, hidden = !shown,
            action = { TextAction(stringResource(if (shown) R.string.settings_hide else R.string.settings_show), { shown = !shown }) },
        ) { key = it }
        problem?.let {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Badge(false, 24.dp)
                Body(it, palette.warn)
            }
        }
        PrimaryButton(stringResource(R.string.settings_save), {
            problem = phone.save(address, key)
            if (problem == null) {
                phone.test()
                done()
            }
        }, Modifier.fillMaxWidth())
    }
}

@Composable
private fun Field(label: String, value: String, example: String, type: KeyboardType, hidden: Boolean = false, action: (@Composable () -> Unit)? = null, onChange: (String) -> Unit) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(14.dp)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = palette.muted, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            textStyle = TextStyle(color = palette.text, fontSize = 16.sp),
            cursorBrush = SolidColor(palette.accent),
            keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false),
            visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            decorationBox = { field ->
                Row(
                    Modifier.clip(shape).background(palette.surface).border(1.5.dp, palette.edge, shape).defaultMinSize(minHeight = 52.dp).fillMaxWidth().padding(start = 14.dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        if (value.isEmpty()) Text(example, color = palette.muted, fontSize = 16.sp, maxLines = 1)
                        field()
                    }
                    action?.invoke()
                }
            },
        )
    }
}
