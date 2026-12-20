package dev.marliere.proofreader

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import dev.marliere.proofreader.screens.FirstTime
import dev.marliere.proofreader.screens.Grammar
import dev.marliere.proofreader.screens.Home
import dev.marliere.proofreader.screens.HowTo
import dev.marliere.proofreader.screens.Ignored
import dev.marliere.proofreader.screens.LookScreen
import dev.marliere.proofreader.screens.Phone
import dev.marliere.proofreader.screens.Place
import dev.marliere.proofreader.ui.Appearance
import dev.marliere.proofreader.ui.ProofreaderTheme

// The app's own screens: whether it is working, a field to try it and, one tap away, everything that can be changed.
class SettingsActivity : ComponentActivity() {
    private lateinit var phone: Phone

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Setup(this).tidy()
        phone = Phone(this)
        phone.read()
        setContent { ProofreaderTheme { App() } }
    }

    override fun onResume() {
        super.onResume()
        phone.read()
    }

    @Composable
    private fun App() {
        val setup = Setup(this)
        var place by rememberSaveable { mutableStateOf(if (phone.bubbleOn || setup.welcomed) Place.HOME else Place.FIRST_TIME) }
        val states = rememberSaveableStateHolder()
        val dark = Appearance.dark()
        LaunchedEffect(dark) {
            val bars = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            enableEdgeToEdge(bars, bars)
        }
        LaunchedEffect(phone.bubbleOn) { if (phone.bubbleOn && place == Place.FIRST_TIME) place = Place.HOME }
        LaunchedEffect(place) { if (place == Place.HOME) setup.welcomed = true }
        val home = { place = Place.HOME }
        BackHandler(enabled = place != Place.HOME, onBack = home)
        states.SaveableStateProvider(place) {
            when (place) {
                Place.HOME -> Home(phone) { place = it }
                Place.FIRST_TIME -> FirstTime(phone)
                Place.GRAMMAR -> Grammar(phone, home)
                Place.IGNORED -> Ignored(phone, home)
                Place.LOOK -> LookScreen(home)
                Place.HOW_TO -> HowTo(phone, home)
            }
        }
    }
}
