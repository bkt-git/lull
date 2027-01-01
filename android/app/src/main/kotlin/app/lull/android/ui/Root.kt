package app.lull.android.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.zIndex
import app.lull.android.AppModel
import app.lull.android.MainActivity
import app.lull.android.Site
import kotlinx.coroutines.delay

/** `startPage` is for the build's pictures. */
@Composable
fun Root(model: AppModel, startPage: String?) {
    val cards = remember { mutableStateMapOf<Site, Rect>() }
    var showsSettings by remember { mutableStateOf(startPage == "settings") }
    val isStill = isMotionReduced()
    val activity = LocalActivity.current as MainActivity

    val session = model.current?.let { model.sessions[it] }
    val isSideways = session != null && (session.isFull || session.overlay != null)
    LaunchedEffect(isSideways) { activity.showBars(!isSideways) }

    LaunchedEffect(Unit) {
        // Let the first frames through before starting a web view.
        delay(500)
        if (startPage == "sample") return@LaunchedEffect model.showSampleDay()
        if (startPage != null && model.open(startPage)) return@LaunchedEffect
        model.prepare(model.lastSite)
        // The other one follows once the first has had its turn.
        delay(4000)
        model.prepare(model.lastSite.other)
    }

    MaterialTheme(darkColorScheme(primary = Palette.sun, onPrimary = Palette.ink, surface = Palette.ink, onSurface = Palette.foam, background = Palette.ink)) {
        CompositionLocalProvider(LocalContentColor provides Palette.foam) {
            Box(Modifier.fillMaxSize().background(Palette.ink)) {
                // Swallows touches, which would otherwise reach the pages waiting underneath.
                Box(Modifier.fillMaxSize().zIndex(1f).pointerInput(Unit) {}) {
                    Tide(model.tide, isStill || model.current != null)
                    val presence by animateFloatAsState(if (model.current == null) 1f else 0f, glide(), label = "home")
                    Box(Modifier.graphicsLayer {
                        alpha = presence
                        if (!isStill) { scaleX = 0.93f + 0.07f * presence; scaleY = scaleX }
                    }) {
                        HomeView(model, cards, open = model::open, openSettings = { showsSettings = true })
                    }
                }

                for (site in Site.entries) {
                    val page = model.sessions[site] ?: continue
                    val isOpen = model.current == site
                    val growth by animateFloatAsState(if (isOpen) 1f else 0f, glide(), label = "window")
                    val isSeen = isOpen || growth > 0.01f
                    Box(
                        // A page out of sight lies under the sea: still alive, but invisible.
                        Modifier.fillMaxSize().zIndex(if (isOpen) 3f else if (isSeen) 2f else 0f).graphicsLayer {
                            val whole = Rect(0f, 0f, size.width, size.height)
                            // The page never changes size: only the window onto it grows out of its card.
                            if (isSeen && growth < 0.995f && !isStill) {
                                shape = Window(lerp(cards[site] ?: whole, whole, growth), 28 * density * (1 - growth).coerceIn(0f, 1f))
                                clip = true
                            }
                            alpha = if (isSeen) (growth * 4).coerceIn(0f, 1f) else 1f
                        },
                    ) {
                        BrowserView(model, page, isOpen, goHome = model::goHome, switchSite = { model.open(site.other) })
                    }
                }

                AnimatedVisibility(
                    showsSettings,
                    Modifier.zIndex(4f),
                    enter = slideInVertically(glide()) { it },
                    exit = slideOutVertically(glide()) { it },
                ) {
                    val close = {
                        showsSettings = false
                        model.applySettings()
                    }
                    BackHandler(onBack = close)
                    SettingsView(model, close)
                }
            }
        }
    }
}

private class Window(private val frame: Rect, private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Rounded(RoundRect(frame, CornerRadius(radius)))
}
