package dev.marliere.proofreader.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.marliere.proofreader.BuildConfig
import dev.marliere.proofreader.R
import dev.marliere.proofreader.bubble.FixedPill
import dev.marliere.proofreader.ui.Appearance
import dev.marliere.proofreader.ui.Dark
import dev.marliere.proofreader.ui.Group
import dev.marliere.proofreader.ui.Labels
import dev.marliere.proofreader.ui.Light
import dev.marliere.proofreader.ui.LocalPalette
import dev.marliere.proofreader.ui.Look
import dev.marliere.proofreader.ui.Marked
import dev.marliere.proofreader.ui.Note
import dev.marliere.proofreader.ui.Palette
import dev.marliere.proofreader.ui.Screen
import dev.marliere.proofreader.ui.SectionTitle
import dev.marliere.proofreader.ui.TextAction
import dev.marliere.proofreader.ui.TopBar

// The words and apps the person told Quindim to leave alone.
@Composable
fun Ignored(phone: Phone, back: () -> Unit) = Screen {
    TopBar(stringResource(R.string.ignored_title), back)
    Kept(stringResource(R.string.words_title), phone.words, { it }, stringResource(R.string.words_empty), stringResource(R.string.words_hint), phone::keepWord)
    Kept(stringResource(R.string.apps_title), phone.offApps, phone::appName, stringResource(R.string.apps_empty), stringResource(R.string.apps_hint), phone::keepApp)
}

@Composable
private fun Kept(title: String, items: List<String>, name: (String) -> String, empty: String, hint: String, remove: (String) -> Unit) {
    val palette = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(title)
        val rows = items.map<String, @Composable () -> Unit> { item ->
            {
                Row(Modifier.defaultMinSize(minHeight = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name(item), color = palette.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    TextAction(stringResource(R.string.kept_remove), { remove(item) }, label = stringResource(R.string.kept_remove_label, name(item)))
                }
            }
        }
        if (rows.isEmpty()) Group({ Text(empty, color = palette.muted, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.padding(16.dp)) })
        else Group(*rows.toTypedArray())
        Note(hint)
    }
}

// Light, dark or whatever the phone uses.
@Composable
fun LookScreen(back: () -> Unit) = Screen {
    val context = LocalContext.current
    val chosen = Appearance.of(context)
    TopBar(stringResource(R.string.look_title), back)
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val rows = Look.entries.map<Look, @Composable () -> Unit> { look -> { LookRow(look, look == chosen) { Appearance.choose(context, look) } } }
        Group(*rows.toTypedArray())
        Note(stringResource(R.string.look_hint))
    }
}

@Composable
private fun LookRow(look: Look, chosen: Boolean, choose: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier.selectable(chosen, role = Role.RadioButton, onClick = choose).fillMaxWidth().defaultMinSize(minHeight = 88.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val shape = RoundedCornerShape(10.dp)
        Canvas(Modifier.size(48.dp, 64.dp).clip(shape).border(1.dp, palette.edge, shape)) {
            if (look != Look.DARK) page(Light)
            if (look != Look.LIGHT) clipRect(left = if (look == Look.AUTO) size.width / 2 else 0f) { page(Dark) }
        }
        Labels(stringResource(lookName(look)), if (look == Look.AUTO) stringResource(R.string.look_auto_hint) else null, Modifier.weight(1f))
        Box(Modifier.size(24.dp).border(2.dp, if (chosen) palette.accent else palette.edge, CircleShape), contentAlignment = Alignment.Center) {
            if (chosen) Box(Modifier.size(12.dp).clip(CircleShape).background(palette.accent))
        }
    }
}

// A small page in the colors of an appearance.
private fun DrawScope.page(colors: Palette) {
    drawRect(colors.page)
    drawRoundRect(colors.text, Offset(8.dp.toPx(), 9.dp.toPx()), Size(18.dp.toPx(), 4.dp.toPx()), CornerRadius(2.dp.toPx()))
    for (y in listOf(18, 37)) drawRoundRect(colors.surface, Offset(7.dp.toPx(), y.dp.toPx()), Size(34.dp.toPx(), 14.dp.toPx()), CornerRadius(4.dp.toPx()))
}

// The ways to use it, each with what it looks like.
@Composable
fun HowTo(phone: Phone, back: () -> Unit) = Screen {
    val palette = LocalPalette.current
    TopBar(stringResource(R.string.settings_how), back)
    Way(stringResource(R.string.how_pause), stringResource(R.string.how_pause_text)) { Marked(stringResource(R.string.how_pause_example)) }
    Way(stringResource(R.string.how_undo), stringResource(R.string.how_undo_text)) {
        FixedPill()
        Text(stringResource(R.string.how_undo_example), color = palette.text, fontSize = 17.sp, modifier = Modifier.weight(1f))
        Text(stringResource(R.string.walk_undo), color = palette.link, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
    Way(stringResource(R.string.how_doubt), stringResource(R.string.how_doubt_text)) { Marked(stringResource(R.string.how_doubt_example), fixed = false) }
    Way(stringResource(R.string.how_menu), stringResource(R.string.how_menu_text)) {
        Row(Modifier.clip(CircleShape).background(palette.kbd).border(1.dp, palette.line, CircleShape).padding(horizontal = 6.dp)) {
            for (item in listOf(R.string.how_menu_copy, R.string.how_menu_paste, R.string.app_name)) {
                val own = item == R.string.app_name
                Text(
                    stringResource(item), color = if (own) palette.link else palette.muted, fontSize = 14.sp, fontWeight = if (own) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
        }
    }
    Column {
        Note(stringResource(R.string.settings_about, BuildConfig.VERSION_NAME))
        TextAction("quindim.marliere.dev", { phone.openSite() })
        TextAction(stringResource(R.string.how_licenses), { phone.openSite("licencas/") })
    }
}

@Composable
private fun ColumnScope.Way(title: String, text: String, picture: @Composable RowScope.() -> Unit) {
    val palette = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.padding(bottom = 6.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(palette.surface).defaultMinSize(minHeight = 64.dp).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            content = picture,
        )
        Text(title, color = palette.text, fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
        Text(text, color = palette.muted, fontSize = 14.sp, lineHeight = 21.sp)
    }
}
