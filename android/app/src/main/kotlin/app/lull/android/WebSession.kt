package app.lull.android

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import androidx.compose.ui.graphics.Color as Paint

/** In the order they appear in the bar. */
enum class Tab { Home, Search, Create, Subscriptions, Messages, Profile, You }

/** A page that isn't told when it leaves the screen, so that a video can go on playing. */
private class Page(context: Context) : WebView(context) {
    var staysAwake = false

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(if (staysAwake) View.VISIBLE else visibility)
    }
}

/** One site, kept alive while the app runs. Owns the web view and applies the engine's decisions. */
@SuppressLint("SetJavaScriptEnabled", "RequiresFeature")
class WebSession(
    private val activity: MainActivity,
    val site: Site,
    private var settings: Settings,
    pack: String?,
    private val scope: CoroutineScope,
    private val onRemoved: (Map<String, Int>) -> Unit,
    private val onGone: () -> Unit,
) {
    class Skip(val kind: String, val seconds: Int)

    var progress by mutableIntStateOf(0)
        private set
    var canGoBack by mutableStateOf(false)
        private set
    /** A second reel was opened in a row. */
    var isLocked by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    /** Until then, a cover hides the page. */
    var isReady by mutableStateOf(false)
        private set
    /** The site's own tabs, drawn by the app. Empty where the site shows none, such as inside a chat. */
    var tabs by mutableStateOf<List<Tab>>(emptyList())
        private set
    var activeTab by mutableStateOf<Tab?>(null)
        private set
    var isBarTucked by mutableStateOf(false)
        private set
    /** Goes up each time a swipe to the next reel is held back. */
    var heldSwipes by mutableIntStateOf(0)
        private set
    /** The part of a video that was skipped last. */
    var skip by mutableStateOf<Skip?>(null)
        private set
    /** The phone is turned sideways and the video has the whole screen. */
    var isFull by mutableStateOf(false)
        private set
    var pageColor by mutableStateOf(Paint(0xFF091720))
        private set
    /** What a site puts over everything when its own full-screen button is pressed. */
    var overlay by mutableStateOf<View?>(null)
        private set

    private var closeOverlay: WebChromeClient.CustomViewCallback? = null
    private var isWatching = false
    private var isAwake = false
    private var shown: String? = null
    private var first: String? = null
    private var beforeReel: String? = null
    private var hasFilters = false
    private var waiting: Pair<Settings, String?>? = null
    private var filterJob: Job? = null
    private var handlers: List<ScriptHandler> = emptyList()
    private var fallbackScripts: List<String> = emptyList()
    private var lastScroll = 0
    @Volatile private var block: JSONObject? = null

    private val page = Page(activity)
    val webView: WebView get() = page

    init {
        page.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            // Both sites turn away browsers that say they are part of an app.
            userAgentString = userAgentString.replace("; wv", "").replace(Regex("Version/[\\d.]+ "), "")
        }
        page.setBackgroundColor(Color.TRANSPARENT)
        page.isVerticalScrollBarEnabled = false
        page.overScrollMode = View.OVER_SCROLL_NEVER
        CookieManager.getInstance().setAcceptThirdPartyCookies(page, true)
        page.webViewClient = Client()
        page.webChromeClient = Chrome()
        page.setOnScrollChangeListener { _, _, y, _, _ -> scrolled(y) }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(page, "lullApp", ORIGINS) { _, message, _, isMainFrame, reply ->
                val text = message.data
                if (isMainFrame && text != null) receive(JSONObject(text), reply)
            }
        }
        apply(settings, pack)
    }

    /** The bar tucks itself away while reading down and returns on the way up. */
    private fun scrolled(y: Int) {
        val step = y - lastScroll
        val density = activity.resources.displayMetrics.density
        if (kotlin.math.abs(step) < 6 * density) return
        lastScroll = y
        isBarTucked = y > 80 * density && step > 0
    }

    // Filters

    /** Installs the filters for `settings`, then loads the page again so that they take hold. */
    fun apply(settings: Settings, pack: String?) {
        this.settings = settings
        waiting = null
        filterJob?.cancel()
        filterJob = scope.launch {
            val bundle = withContext(Dispatchers.Default) { Engine.bundle(site, settings, pack) }
            block = bundle.block
            handlers.forEach { it.remove() }
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                handlers = bundle.scripts.map { WebViewCompat.addDocumentStartJavaScript(page, it, ORIGINS) }
            } else {
                fallbackScripts = bundle.scripts
            }
            hasFilters = true
            load(first ?: shown ?: site.start)
            first = null
        }
    }

    /** Waits until the page is out of sight. */
    fun applyLater(settings: Settings, pack: String?) { waiting = settings to pack }

    // Moving around

    private fun load(url: String) {
        problem = null
        page.loadUrl(url)
    }

    /** Goes straight to a page that was opened from outside. */
    fun visit(url: String) {
        isLocked = false
        shown = null
        beforeReel = null
        isReady = false
        // Nothing may load before the filters are in place.
        if (hasFilters) load(url) else first = url
    }

    /** Presses the site's own button, so the page changes without loading again. */
    fun go(tab: Tab) {
        activeTab = tab
        isBarTucked = false
        run("lullGo('${tab.name.lowercase()}')")
    }

    fun goBack() = page.goBack()

    fun reload() {
        problem = null
        if (page.url == null) load(shown ?: site.start) else page.reload()
    }

    fun leaveReel() {
        isLocked = false
        shown = null
        load(beforeReel ?: site.start)
    }

    fun uncover() { isReady = true }

    /** The page's structure, without any words or names, for fixing filters. */
    fun outline(done: (String) -> Unit) = page.evaluateJavascript("lullOutline()") { reply ->
        (org.json.JSONTokener(reply).nextValue() as? String)?.let(done)
    }

    fun media(action: String, seconds: Double = 0.0) = run("lullMedia('$action', $seconds)")

    /** Our functions exist only once the page has started. */
    private fun run(script: String) = page.evaluateJavascript("try { $script } catch {}", null)

    fun wake() {
        isAwake = true
        page.onResume()
        page.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        run("lullHush(false)")
        updateWatching()
    }

    fun sleep() {
        isAwake = false
        hideOverlay()
        run("lullHush(true)")
        page.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        updateWatching()
        PlaybackService.stop(activity)
        waiting?.let { (settings, pack) -> apply(settings, pack) }
    }

    fun leftScreen() {
        if (!page.staysAwake) run("lullHush(true)")
    }

    fun close() {
        filterJob?.cancel()
        if (isAwake) sleep()
        filterJob?.cancel()
        (page.parent as? android.view.ViewGroup)?.removeView(page)
        page.destroy()
    }

    /** A video may turn sideways, and go on when the app is left. */
    private fun updateWatching() {
        page.staysAwake = isAwake && isWatching && settings.isOn("backgroundPlay")
        activity.allowSideways(isAwake && isWatching)
    }

    private fun lock() {
        if (isLocked) return
        isLocked = true
        run("document.querySelectorAll('video').forEach((v) => v.pause())")
    }

    private fun addressChanged(url: String) {
        if (url == shown || isLocked || !url.startsWith("http")) return
        val (action, target) = Engine.decide(url, shown, settings)
        when (action) {
            "lock" -> lock()
            // `replace` keeps the page we are avoiding out of the back list.
            "redirect" -> if (target != null) run("location.replace(${JSONObject.quote(target)})")
            else -> {
                shown = url
                if ("/reel" !in url) beforeReel = url
            }
        }
    }

    // Messages from guard.js

    private fun receive(message: JSONObject, proxy: JavaScriptReplyProxy) {
        fun reply(value: Any?) = proxy.postMessage(JSONObject().put("id", message.getInt("id")).put("reply", value ?: JSONObject.NULL).toString())
        when (message.optString("type")) {
            "removed" -> message.optJSONObject("counts")?.let { counts -> onRemoved(counts.keys().asSequence().associateWith { counts.optInt(it) }) }
            "reelEnd" -> lock()
            "reelEdge" -> heldSwipes++
            "watch" -> {
                isWatching = message.optBoolean("on")
                if (isAwake) updateWatching()
                if (!isWatching) PlaybackService.stop(activity)
            }
            "full" -> isFull = message.optBoolean("on")
            "playing" -> if (isAwake && page.staysAwake) PlaybackService.show(activity, this, message)
            "skipped" -> skip = Skip(message.optString("kind"), message.optInt("seconds"))
            "bar" -> {
                val names = message.getJSONArray("tabs").let { list -> List(list.length()) { list.getString(it) } }
                tabs = Tab.entries.filter { it.name.lowercase() in names }
                activeTab = Tab.entries.find { it.name.lowercase() == message.optString("active") }
                if (tabs.isEmpty()) isBarTucked = false
            }
            "color" -> message.getJSONArray("rgb").let { pageColor = Paint(it.getDouble(0).toInt(), it.getDouble(1).toInt(), it.getDouble(2).toInt()) }
            "ready" -> {
                isReady = true
                if (!isAwake) run("lullHush(true)")
            }
            "score" -> scope.launch { reply(withContext(Dispatchers.Default) { Engine.looksAiMade(message.getJSONArray("texts"), settings) }) }
            "segments" -> scope.launch { reply(withContext(Dispatchers.IO) { sponsorSegments(message.getString("video"), settings) }) }
        }
    }

    fun hideOverlay() {
        if (overlay == null) return
        overlay = null
        closeOverlay?.onCustomViewHidden()
        closeOverlay = null
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            // Frames inside a page belong to the page; only whole-page moves are ours to judge.
            if (!request.isForMainFrame) return false
            val (action, target) = Engine.decide(request.url.toString(), shown, settings)
            when (action) {
                "allow" -> return false
                "lock" -> lock()
                "redirect" -> target?.let(::load)
                "external" -> if (isAwake && target != null) try {
                    activity.startActivity(Intent(Intent.ACTION_VIEW, target.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
                } catch (_: ActivityNotFoundException) {
                }
            }
            return true
        }

        // Runs on a thread of its own.
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val rules = block ?: return null
            if (request.isForMainFrame || !Engine.blocks(request.url.toString(), rules)) return null
            return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            lastScroll = 0
            fallbackScripts.forEach { view.evaluateJavascript(it, null) }
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            canGoBack = view.canGoBack()
            addressChanged(url)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            problem = error.description.toString()
            isReady = true
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            onGone()
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) { progress = newProgress }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            overlay = view
            closeOverlay = callback
        }

        override fun onHideCustomView() = hideOverlay()

        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams) = activity.chooseFile(callback, params)

        override fun onPermissionRequest(request: PermissionRequest) = activity.askFor(request)

        // Without this, a grey play button flashes up before each video.
        override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    }

    private companion object {
        val ORIGINS = setOf("https://*.instagram.com", "https://*.youtube.com")
    }
}
