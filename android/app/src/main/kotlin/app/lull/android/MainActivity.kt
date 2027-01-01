package app.lull.android

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import app.lull.android.ui.Root

class MainActivity : ComponentActivity() {
    lateinit var model: AppModel
        private set

    private var onFiles: ValueCallback<Array<Uri>>? = null
    private val files = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        onFiles?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data))
        onFiles = null
    }

    private var wanted: PermissionRequest? = null
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        wanted?.let(::answer)
        wanted = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        window.attributes = window.attributes.apply {
            // Sideways, a video goes around the camera. The page keeps its buttons clear of it.
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        model = AppModel(this, lifecycleScope)
        setContent { Root(model, startPage = if (BuildConfig.DEBUG) intent.getStringExtra("page") else null) }
        if (savedInstanceState == null) openFrom(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    /** A link that was tapped or shared in another app. */
    private fun openFrom(intent: Intent) {
        val text = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            else -> null
        }
        if (text != null) model.open(text)
    }

    override fun onStart() {
        super.onStart()
        model.returned()
    }

    override fun onResume() {
        super.onResume()
        model.appeared()
    }

    override fun onStop() {
        model.disappeared()
        super.onStop()
    }

    override fun onDestroy() {
        model.close()
        super.onDestroy()
    }

    /** Everything is upright except a video. */
    fun allowSideways(isAllowed: Boolean) {
        requestedOrientation = if (isAllowed) ActivityInfo.SCREEN_ORIENTATION_USER else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    fun showBars(areShown: Boolean) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (areShown) bars.show(WindowInsetsCompat.Type.systemBars()) else bars.hide(WindowInsetsCompat.Type.systemBars())
    }

    fun chooseFile(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
        onFiles?.onReceiveValue(null)
        onFiles = callback
        return try {
            files.launch(params.createIntent())
            true
        } catch (_: ActivityNotFoundException) {
            onFiles = null
            false
        }
    }

    private fun isAllowed(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** The camera and microphone, for a page that asks. Only Instagram gets them. */
    fun askFor(request: PermissionRequest) {
        if (request.origin.host?.endsWith(".instagram.com") != true) return request.deny()
        val missing = request.resources.mapNotNull(NEEDS::get).filterNot(::isAllowed)
        if (missing.isEmpty()) return answer(request)
        wanted?.deny()
        wanted = request
        permissions.launch(missing.toTypedArray())
    }

    private fun answer(request: PermissionRequest) {
        val granted = request.resources.filter { NEEDS[it]?.let(::isAllowed) == true }
        if (granted.isEmpty()) request.deny() else request.grant(granted.toTypedArray())
    }

    private companion object {
        val NEEDS = mapOf(
            PermissionRequest.RESOURCE_AUDIO_CAPTURE to Manifest.permission.RECORD_AUDIO,
            PermissionRequest.RESOURCE_VIDEO_CAPTURE to Manifest.permission.CAMERA,
        )
    }
}
