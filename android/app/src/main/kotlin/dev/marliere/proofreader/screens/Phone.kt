package dev.marliere.proofreader.screens

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.text.format.DateUtils
import android.view.accessibility.AccessibilityManager
import android.view.textservice.TextServicesManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.marliere.proofreader.BuildConfig
import dev.marliere.proofreader.Health
import dev.marliere.proofreader.HealthState
import dev.marliere.proofreader.Proofreader
import dev.marliere.proofreader.ProofreaderSpellChecker
import dev.marliere.proofreader.R
import dev.marliere.proofreader.Setup
import dev.marliere.proofreader.check.Answers
import dev.marliere.proofreader.check.CheckClient
import dev.marliere.proofreader.check.CheckResult
import java.net.URI
import kotlin.concurrent.thread

private const val SPELL_CHECKER_SETTING = "selected_spell_checker"

// What the screens show of the phone and the settings, read again each time the app comes to the front.
class Phone(private val activity: Activity) {
    private val setup = Setup(activity)

    var bubbleOn by mutableStateOf(false)
        private set
    var ready by mutableStateOf(setup.ready)
        private set
    var active by mutableStateOf(false)
        private set
    var unrestricted by mutableStateOf(false)
        private set
    var health by mutableStateOf(HealthState(null, null, null, null))
        private set
    var answers by mutableStateOf<Answers?>(null)
        private set
    var enabled by mutableStateOf(setup.enabled)
        private set
    var autoFix by mutableStateOf(setup.autoFix)
        private set
    var words by mutableStateOf(emptyList<String>())
        private set
    var offApps by mutableStateOf(emptyList<String>())
        private set
    var testing by mutableStateOf(false)
        private set

    val serverUrl: String get() = setup.serverUrl
    val accessKey: String get() = setup.accessKey
    val typingPause: Int get() = setup.typingPause
    val canSelect: Boolean get() = activity.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun read() {
        ready = setup.ready
        active = isActive()
        unrestricted = activity.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(activity.packageName) == true
        health = Health(activity).state()
        words = setup.words.sorted()
        offApps = setup.offApps.sorted()
        bubbleOn = activity.getSystemService(AccessibilityManager::class.java)
            ?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            ?.any { it.resolveInfo.serviceInfo.packageName == activity.packageName } == true
        if (!ready) return
        thread {
            val got = CheckClient(setup.serverUrl, setup.accessKey).answers()
            activity.runOnUiThread { answers = got }
        }
    }

    fun enable(on: Boolean) {
        setup.enabled = on
        enabled = on
    }

    fun fixAlone(on: Boolean) {
        setup.autoFix = on
        autoFix = on
    }

    fun pauseFor(millis: Int) {
        setup.typingPause = millis
    }

    fun keepWord(word: String) {
        setup.words -= word
        words = words - word
    }

    fun keepApp(app: String) {
        setup.offApps -= app
        offApps = offApps - app
    }

    fun appName(id: String): String =
        runCatching { activity.packageManager.run { getApplicationLabel(getApplicationInfo(id, 0)).toString() } }.getOrDefault(id)

    // Keeps the address and key of a server, or says what is wrong with them.
    fun save(address: String, key: String): String? {
        val origin = originOf(address) ?: return activity.getString(if (BuildConfig.DEBUG) R.string.settings_address_debug else R.string.settings_address_https)
        if (key.isBlank()) return activity.getString(R.string.settings_key_missing)
        setup.save(origin, key.trim())
        ready = true
        return null
    }

    // Has the server check a sentence, which also tells it is back when it had stopped answering.
    fun test() {
        testing = true
        val sample = activity.getString(R.string.settings_test_text)
        thread {
            val answer = CheckClient(setup.serverUrl, setup.accessKey).check(listOf(sample), Proofreader.reasonLocale())
            Proofreader.tested(activity, answer)
            activity.runOnUiThread {
                testing = false
                health = Health(activity).state()
            }
        }
    }

    fun openAccessibility() = activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    fun openAppInfo() = activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}")))

    fun openSite(path: String = "") {
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://quindim.marliere.dev/$path"))) }
    }

    // Asks Android, with its own dialog, to let the app reach the server while others are on screen.
    @SuppressLint("BatteryLife")
    fun allowBackground() = activity.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${activity.packageName}")))

    // Makes Quindim the system spell checker, clearing the choice first so Android binds it afresh.
    fun select() {
        Settings.Secure.putString(activity.contentResolver, SPELL_CHECKER_SETTING, "")
        Settings.Secure.putString(activity.contentResolver, SPELL_CHECKER_SETTING, "${activity.packageName}/.${ProofreaderSpellChecker::class.java.simpleName}")
        Settings.Secure.putInt(activity.contentResolver, "spell_checker_enabled", 1)
        active = isActive()
    }

    private fun isActive(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return activity.getSystemService(TextServicesManager::class.java)?.currentSpellCheckerInfo?.packageName == activity.packageName
        }
        return Settings.Secure.getString(activity.contentResolver, SPELL_CHECKER_SETTING)?.startsWith("${activity.packageName}/") == true
    }

    // How long ago something happened, to go in the middle of a sentence.
    fun ago(at: Long): String {
        val now = System.currentTimeMillis()
        if (now - at < DateUtils.MINUTE_IN_MILLIS) return activity.getString(R.string.health_just_now)
        return DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString().replaceFirstChar { it.lowercase() }
    }
}

// Keeps only the origin of an address the app may reach: HTTPS, or the loopback in debug builds for tests through adb reverse.
fun originOf(value: String): String? {
    val uri = runCatching { URI(value.trim()) }.getOrNull() ?: return null
    val host = uri.host ?: return null
    val allowed = uri.scheme == "https" || (BuildConfig.DEBUG && uri.scheme == "http" && host == "127.0.0.1")
    if (!allowed) return null
    return if (uri.port == -1) "${uri.scheme}://$host" else "${uri.scheme}://$host:${uri.port}"
}
