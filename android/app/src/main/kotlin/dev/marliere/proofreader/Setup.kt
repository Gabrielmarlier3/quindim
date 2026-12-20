package dev.marliere.proofreader

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import dev.marliere.proofreader.check.CheckClient
import dev.marliere.proofreader.check.CheckResult
import dev.marliere.proofreader.check.DEFAULT_PAUSE
import dev.marliere.proofreader.check.Issue
import dev.marliere.proofreader.check.Kind
import dev.marliere.proofreader.check.Shared
import dev.marliere.proofreader.check.pauseOf
import dev.marliere.proofreader.ui.Look
import dev.marliere.proofreader.words.Everything
import dev.marliere.proofreader.words.Lists
import dev.marliere.proofreader.words.doubts
import dev.marliere.proofreader.words.readNever
import dev.marliere.proofreader.words.sure
import dev.marliere.proofreader.words.writesNever
import java.util.Locale
import java.util.concurrent.Executors

// The server address and access key, kept in the app's private preferences.
class Setup(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("setup", Context.MODE_PRIVATE)

    val serverUrl: String get() = prefs.getString("server_url", "").orEmpty()
    val accessKey: String get() = prefs.getString("access_key", "").orEmpty()
    val ready: Boolean get() = serverUrl.isNotEmpty() && accessKey.isNotEmpty()

    var enabled: Boolean
        get() = prefs.getBoolean("enabled", true)
        set(value) = prefs.edit().putBoolean("enabled", value).apply()
    var autoFix: Boolean
        get() = prefs.getBoolean("auto_fix", false)
        set(value) = prefs.edit().putBoolean("auto_fix", value).apply()
    var typingPause: Int
        get() = pauseOf(prefs.getInt("typing_pause", DEFAULT_PAUSE))
        set(value) = prefs.edit().putInt("typing_pause", pauseOf(value)).apply()
    var look: Look
        get() = Look.entries.find { it.name == prefs.getString("look", null) } ?: Look.AUTO
        set(value) = prefs.edit().putString("look", value.name).apply()

    // Whether the person already saw how to turn the bubble on.
    var welcomed: Boolean
        get() = prefs.getBoolean("welcomed", false)
        set(value) = prefs.edit().putBoolean("welcomed", value).apply()
    var words: Set<String>
        get() = prefs.getStringSet("words", null).orEmpty().toSet()
        set(value) = prefs.edit().putStringSet("words", value).apply()
    var offApps: Set<String>
        get() = prefs.getStringSet("off_apps", null).orEmpty().toSet()
        set(value) = prefs.edit().putStringSet("off_apps", value).apply()

    // Drops the list an older version kept of the fixes turned down, and has the fixes on from the start for who has no server.
    fun tidy() {
        if (prefs.contains("declined")) prefs.edit().remove("declined").apply()
        if (!prefs.contains("auto_fix")) autoFix = !ready
    }

    fun save(serverUrl: String, accessKey: String) {
        prefs.edit().putString("server_url", serverUrl).putString("access_key", accessKey).apply()
    }
}

// The checks of the whole app: one cache and one pair of threads for the spell checker and the text menu.
object Proofreader {
    @Volatile
    private var shared: Shared? = null

    fun shared(context: Context): Shared {
        val app = context.applicationContext
        return shared ?: synchronized(this) { shared ?: Shared({ sentences -> fetch(app, sentences) }).also { shared = it } }
    }

    @Volatile
    private var here: Shared? = null

    // The checks the phone makes alone, for who has no server or while it does not answer.
    fun here(context: Context): Shared {
        val app = context.applicationContext
        return here ?: synchronized(this) {
            here ?: Shared({ sentences -> CheckResult.Ok(sentences.map { words(app, it) + doubtful(app, it) }) }, workers = Executors.newSingleThreadExecutor()).also { here = it }
        }
    }

    @Volatile
    private var lists: Lists? = null

    @Volatile
    private var everything: Everything? = null

    @Volatile
    private var never: Set<String>? = null

    // The word lists that come with the app, read the first time they are needed.
    fun lists(context: Context): Lists {
        val assets = context.applicationContext.assets
        return lists ?: synchronized(this) { lists ?: Lists.read(never(context)) { assets.open("data/$it") }.also { lists = it } }
    }

    private fun never(context: Context): Set<String> =
        never ?: readNever(context.applicationContext.assets.open("data/never.txt")).also { never = it }

    // Forgets, here and on the server, a sentence whose fix the person turned down, so the next check asks the AI again.
    fun forget(context: Context, sentence: String, original: String) {
        shared(context).checks.remove(sentence)
        val setup = Setup(context)
        if (!setup.ready) return
        kotlin.concurrent.thread { CheckClient(setup.serverUrl, setup.accessKey).forget(sentence, reasonLocale(), original) }
    }

    // Fixes, on the phone alone, the words of a piece of text that were all but surely meant to be another.
    fun words(context: Context, text: String): List<Issue> =
        sure(lists(context), text, reasonLocale(), emptySet()).map {
            Issue(it.start, it.end, it.original, it.suggestion, Kind.SPELLING, context.getString(if (it.typo) R.string.reason_typo else R.string.reason_word))
        }

    // Every word of each language, read the first time a word in doubt has to be told from one.
    fun everything(context: Context): Everything {
        val assets = context.applicationContext.assets
        return everything ?: synchronized(this) { everything ?: Everything { assets.open("full/$it") }.also { everything = it } }
    }

    // The words of a piece of text in no list, with what each may have been meant to be, for the person to choose.
    private fun doubtful(context: Context, text: String): List<Issue> =
        doubts(lists(context), everything(context), text, reasonLocale(), emptySet()).map {
            Issue(it.start, it.end, it.original, it.options.first(), Kind.SPELLING, context.getString(R.string.reason_doubt), ask = true, options = it.options)
        }

    // The language the reasons are written in: Portuguese on a Portuguese phone, English otherwise.
    fun reasonLocale(): String = if (Locale.getDefault().language == "pt") "pt-BR" else "en"

    private fun fetch(context: Context, sentences: List<String>): CheckResult {
        val setup = Setup(context)
        if (!setup.ready) return CheckResult.Failed("not_configured")
        val checked = CheckClient(setup.serverUrl, setup.accessKey).check(sentences, reasonLocale())
        val result = if (checked is CheckResult.Failed && (checked.error == "offline" || checked.error == "dns") && blocked(context)) CheckResult.Failed("blocked") else checked
        Health(context).answered(if (result is CheckResult.Failed) result.error else "ok", vpnOn(context))
        return if (result is CheckResult.Ok) CheckResult.Ok(result.sentences.map { issues -> issues.map { guard(context, it) } }) else result
    }

    // Marks a suggestion that would write a word only the person may write, so that nothing applies it without asking.
    private fun guard(context: Context, issue: Issue): Issue = if (writesNever(never(context), issue.original, issue.suggestion)) issue.copy(ask = true) else issue

    // Takes in the answer to a test the person asked for, as that of any check.
    fun tested(context: Context, answer: CheckResult) {
        Health(context).answered(if (answer is CheckResult.Failed) answer.error else "ok", vpnOn(context))
        shared(context).heard(answer)
    }

    private fun vpnOn(context: Context): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return connectivity.getNetworkCapabilities(connectivity.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    }

    // Says whether Android is keeping this app off the network, as it may do to apps in the background or under Data Saver.
    @Suppress("DEPRECATION")
    private fun blocked(context: Context): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
        if (connectivity.activeNetworkInfo?.detailedState == NetworkInfo.DetailedState.BLOCKED) return true
        return connectivity.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
    }
}
