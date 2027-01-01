package app.lull.android

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate

class AppModel(private val activity: MainActivity, private val scope: CoroutineScope) {
    val context: Context get() = activity
    private val store = activity.getSharedPreferences("lull", Context.MODE_PRIVATE)
    private val updates = Updates(activity.filesDir)

    /** The site on screen, or null on the home screen. */
    var current by mutableStateOf<Site?>(null)
        private set
    val sessions = mutableStateMapOf<Site, WebSession>()
    var ledger by mutableStateOf(
        store.getString("ledger", null)?.let { runCatching { Ledger.fromJson(it, LocalDate.now().minusDays(60)) }.getOrNull() } ?: Ledger(),
    )
        private set
    var settings by mutableStateOf<Settings>(
        // Settings that are newer than what was saved start at their defaults.
        Engine.defaults + (store.getString("settings", null)?.let { JSONObject(it).toMap() } ?: emptyMap()),
    )
        private set

    /** Minutes a day, or 0 for no limit. */
    var dailyLimit by mutableStateOf(store.getInt("dailyLimit", 0))
        private set

    private var pack = updates.storedFilters()
    private var appliedSettings = settings
    private var clock: Job? = null

    var filtersVersion by mutableStateOf(Engine.bundle(Site.Youtube, settings, pack).filtersVersion)
        private set
    var newApp by mutableStateOf<String?>(null)
        private set
    var isChecking by mutableStateOf(false)
        private set

    // Moving around

    val lastSite get() = Site.entries.find { it.id == store.getString("lastSite", null) } ?: Site.Instagram

    /** Loads a site behind the home screen, so that opening it feels instant. */
    fun prepare(site: Site) {
        if (site in sessions) return
        sessions[site] = WebSession(activity, site, settings, pack, scope, ::record) { replace(site) }
    }

    /** Android ended the page, usually to get memory back. */
    private fun replace(site: Site) {
        sessions.remove(site)?.close()
        if (current == site) open(site)
    }

    fun open(site: Site) {
        prepare(site)
        current?.takeIf { it != site }?.let { sessions[it]?.sleep() }
        if (!isOutOfTime) sessions[site]?.wake()
        current = site
        store.edit { putString("lastSite", site.id) }
    }

    /** Opens a link from another app. False when there is nothing in it for us. */
    fun open(text: String): Boolean {
        val link = Engine.link(text) ?: return false
        prepare(link.site)
        sessions[link.site]?.visit(link.url)
        open(link.site)
        return true
    }

    fun goHome() {
        current?.let { sessions[it]?.sleep() }
        current = null
        saveLedger()
    }

    // Settings

    fun change(name: String, value: Any) {
        settings = settings + (name to value)
        store.edit { putString("settings", JSONObject(settings).toString()) }
    }

    fun limit(minutes: Int) {
        dailyLimit = minutes
        store.edit { putInt("dailyLimit", minutes) }
    }

    fun applySettings() {
        if (settings == appliedSettings) return
        appliedSettings = settings
        sessions.values.forEach { it.apply(settings, pack) }
    }

    fun signOutEverywhere() {
        goHome()
        sessions.values.forEach { it.close() }
        sessions.clear()
        CookieManager.getInstance().removeAllCookies(null)
        WebStorage.getInstance().deleteAllData()
    }

    // Updates

    /** Looks for new filters and a new app, at most every six hours unless asked. */
    suspend fun checkForUpdates(now: Boolean = false) {
        val time = System.currentTimeMillis()
        if (isChecking || (!now && time - store.getLong("lastUpdateCheck", 0) < 6 * 3_600_000)) return
        isChecking = true
        try {
            withContext(Dispatchers.IO) { updates.fetchFilters(filtersVersion) }?.let { text ->
                pack = text
                filtersVersion = Engine.packVersion(text) ?: filtersVersion
                // A page somebody is looking at is left alone: it gets them next time.
                for ((site, session) in sessions) if (site == current) session.applyLater(settings, text) else session.apply(settings, text)
            }
            newApp = withContext(Dispatchers.IO) { updates.newerApp() }
            store.edit { putLong("lastUpdateCheck", time) }
        } catch (_: java.io.IOException) {
            // No connection, or nothing published yet. The filters in use stay.
        } catch (_: org.json.JSONException) {
        } finally {
            isChecking = false
        }
    }

    // Time and counts

    val today get() = ledger[LocalDate.now()]
    val allowedSeconds get() = (dailyLimit + today.extraMinutes) * 60
    val isOutOfTime get() = dailyLimit > 0 && today.totalSeconds >= allowedSeconds

    /** How high the tide stands: 0 is a calm day, 1 is the limit, or an hour without one. */
    val tide: Float
        get() {
            val full = if (dailyLimit > 0) allowedSeconds else 3600
            return (today.totalSeconds.toFloat() / full.coerceAtLeast(1)).coerceAtMost(1f)
        }

    fun allowMore(minutes: Int) {
        // Counted from now, so that it is always worth the full amount.
        ledger = ledger.with(LocalDate.now()) { it.copy(extraMinutes = (it.totalSeconds + 59) / 60 - dailyLimit + minutes) }
        saveLedger()
        current?.let { sessions[it]?.wake() }
    }

    fun appeared() {
        scope.launch { checkForUpdates() }
        clock?.cancel()
        clock = scope.launch {
            while (isActive) {
                delay(1000)
                tick()
            }
        }
    }

    fun disappeared() {
        clock?.cancel()
        // Without background play, a video stops like everything else.
        current?.let { sessions[it] }?.leftScreen()
        saveLedger()
    }

    fun returned() { current?.let { sessions[it] }?.takeIf { !isOutOfTime }?.wake() }

    private fun tick() {
        val site = current ?: return
        if (isOutOfTime) return
        ledger = ledger.with(LocalDate.now()) { it.copy(seconds = it.seconds + (site.id to (it.seconds[site.id] ?: 0) + 1)) }
        if (today.totalSeconds % 20 == 0) saveLedger()
        if (isOutOfTime) sessions[site]?.sleep()
    }

    private fun record(counts: Map<String, Int>) {
        ledger = ledger.with(LocalDate.now()) { day -> day.copy(removed = day.removed + counts.map { (kind, n) -> kind to (day.removed[kind] ?: 0) + n }) }
    }

    private fun saveLedger() = store.edit { putString("ledger", ledger.toJson()) }

    /** A copied link is offered once. */
    fun isNewCopy(stamp: Long): Boolean {
        if (store.getLong("seenCopy", 0) == stamp) return false
        store.edit { putLong("seenCopy", stamp) }
        return true
    }

    var puckOnLeft by mutableStateOf(store.getBoolean("puckOnLeft", false))
        private set
    var puckHeight by mutableStateOf(store.getFloat("puckHeight", 0.66f))
        private set

    fun movePuck(onLeft: Boolean, height: Float) {
        puckOnLeft = onLeft
        puckHeight = height
        store.edit { putBoolean("puckOnLeft", onLeft).putFloat("puckHeight", height) }
    }

    /** An invented day, for the pictures in the README. */
    fun showSampleDay() {
        ledger = ledger.with(LocalDate.now()) { Day(mapOf("instagram" to 11 * 60, "youtube" to 16 * 60), mapOf("ads" to 34, "shorts" to 21, "ai" to 6)) }
    }

    fun close() = sessions.values.forEach { it.close() }
}
