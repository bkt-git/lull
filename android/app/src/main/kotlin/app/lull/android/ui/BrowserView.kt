package app.lull.android.ui

import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.lull.android.AppModel
import app.lull.android.WebSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun BrowserView(model: AppModel, session: WebSession, isOpen: Boolean, goHome: () -> Unit, switchSite: () -> Unit) {
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val top = insets.calculateTopPadding()
    val isSideways = session.isFull
    val color by animateColorAsState(if (isSideways) Color.Black else session.pageColor, tween(300), label = "page")

    BackHandler(isOpen) {
        when {
            session.overlay != null -> session.hideOverlay()
            session.isLocked -> session.leaveReel()
            session.canGoBack && !model.isOutOfTime -> session.goBack()
            else -> goHome()
        }
    }
    LaunchedEffect(session) {
        // Never hide a slow page for long.
        delay(7000)
        session.uncover()
    }

    Box(Modifier.fillMaxSize().background(color)) {
        AndroidView({ session.webView.detached() }, Modifier.fillMaxSize().padding(top = if (isSideways) 0.dp else top).imePadding())
        AnimatedVisibility(!session.isReady, enter = fadeIn(), exit = fadeOut(tween(400))) { Cover(session) }

        if (!isSideways) Progress(session, Modifier.padding(top = top))
        AnimatedVisibility(
            session.tabs.isNotEmpty() && !isSideways && !session.isBarTucked,
            Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(glide()) { it * 2 },
            exit = slideOutVertically(glide()) { it * 2 },
        ) { TabStrip(session, Modifier.padding(bottom = insets.calculateBottomPadding() + 10.dp)) }

        Box(Modifier.align(Alignment.TopCenter).padding(top = top + 14.dp)) {
            Note(session.heldSwipes.takeIf { it > 0 }, Glyphs.waves, "Just this reel. The feed stays closed.")
            val skip = session.skip
            Note(skip, Glyphs.skip, "Skipped ${skip?.seconds} s of ${if (skip?.kind == "selfpromo") "self-promotion" else "sponsor"}")
        }
        if (!isSideways) Puck(model, session, goHome, switchSite)

        val notice = noticeFor(model, session)
        AnimatedVisibility(notice != null, enter = fadeIn() + scaleIn(glide(), 1.05f), exit = fadeOut() + scaleOut(glide(), 1.05f)) {
            // Keeps its words while it fades out.
            val last = remember { mutableStateOf(notice) }
            if (notice != null) last.value = notice
            last.value?.let { NoticeView(it, goHome) }
        }
        session.overlay?.let { overlay -> AndroidView({ overlay.detached() }, Modifier.fillMaxSize().background(Color.Black)) }
    }
}

/** A view can only hang in one place. */
private fun View.detached() = apply { (parent as? ViewGroup)?.removeView(this) }

@Composable
private fun Progress(session: WebSession, modifier: Modifier) {
    val share by animateFloatAsState(session.progress / 100f, tween(250), label = "progress")
    val presence by animateFloatAsState(if (session.progress in 1..99) 1f else 0f, tween(350), label = "loading")
    Box(modifier.fillMaxWidth(share).height(3.dp).alpha(presence).background(Palette.sun, CircleShape))
}

/** The site's tabs as the app's own bar. */
@Composable
private fun TabStrip(session: WebSession, modifier: Modifier) {
    val count = session.tabs.size.coerceAtLeast(1)
    val active = session.tabs.indexOf(session.activeTab)
    BoxWithConstraints(modifier.padding(horizontal = 20.dp).widthIn(max = (count * 78).dp).glass(CircleShape, 0.86f).padding(5.dp)) {
        val width = maxWidth / count
        val x by animateDpAsState(width * active.coerceAtLeast(0), pop(), label = "tab")
        if (active >= 0) Box(Modifier.offset(x = x).size(width, 48.dp).background(Palette.foam.copy(alpha = 0.16f), CircleShape))
        Row {
            for (tab in session.tabs) {
                val isActive = tab == session.activeTab
                Box(Modifier.weight(1f).height(48.dp).semantics { selected = isActive }.press { session.go(tab) }, Alignment.Center) {
                    Glyph(tab.glyph, tab.name, color = Palette.foam.copy(alpha = if (isActive) 1f else 0.72f))
                }
            }
        }
    }
}

/** A short word at the top of the screen each time `trigger` changes. */
@Composable
private fun Note(trigger: Any?, symbol: ImageVector, text: String) {
    var isShown by remember { mutableStateOf(false) }
    LaunchedEffect(trigger) {
        if (trigger == null) return@LaunchedEffect
        isShown = true
        delay(1800)
        isShown = false
    }
    AnimatedVisibility(isShown, enter = slideInVertically(pop()) { -it } + fadeIn(), exit = slideOutVertically(glide()) { -it } + fadeOut()) {
        Row(Modifier.glass(CircleShape, 0.86f).heightIn(min = 42.dp).padding(horizontal = 18.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Glyph(symbol, null, 18.dp)
            Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** What a site shows while its first page is on the way. */
@Composable
private fun Cover(session: WebSession) {
    val breath by rememberInfiniteTransition(label = "breath").animateFloat(0.96f, 1.06f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "breath")
    Box(Modifier.fillMaxSize().background(Palette.ink), Alignment.Center) {
        Box(Modifier.size(92.dp).scale(breath).background(session.site.color, RoundedCornerShape(28.dp)), Alignment.Center) {
            Glyph(session.site.glyph, "Loading ${session.site.title}", 36.dp, Palette.ink)
        }
    }
}

private class Notice(val symbol: ImageVector, val title: String, val detail: String, val action: String, val perform: () -> Unit)

private fun noticeFor(model: AppModel, session: WebSession): Notice? {
    val problem = session.problem
    return when {
        model.isOutOfTime -> Notice(Glyphs.moon, "That’s today’s time", "You’ve reached your ${model.dailyLimit} minutes.", "5 more minutes") { model.allowMore(5) }
        session.isLocked -> Notice(Glyphs.waves, "That was the one you came for", "The next reels are part of the feed, so they stay closed.", "Go back", session::leaveReel)
        problem != null -> Notice(Glyphs.offline, "${session.site.title} didn’t load", problem, "Try again", session::reload)
        else -> null
    }
}

@Composable
private fun NoticeView(notice: Notice, goHome: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Palette.ink).pointerInput(Unit) {}, Alignment.Center) {
        Column(Modifier.widthIn(max = 400.dp).padding(30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Glyph(notice.symbol, null, 54.dp, Palette.sun)
            Text(notice.title, Modifier.padding(top = 22.dp), fontSize = 23.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(notice.detail, Modifier.padding(top = 12.dp, bottom = 34.dp).alpha(0.75f), fontSize = 16.sp, textAlign = TextAlign.Center)
            Box(Modifier.fillMaxWidth().height(54.dp).press(action = goHome).background(Palette.foam, CircleShape), Alignment.Center) {
                Text("Home", color = Palette.ink, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(54.dp).press(action = notice.perform), Alignment.Center) { Text(notice.action, fontWeight = FontWeight.SemiBold) }
        }
    }
}

private class Item(val name: String, val symbol: ImageVector, val isEnabled: Boolean = true, val action: () -> Unit)

/**
 * The one floating control over a page. Drag it anywhere: it settles on the nearer side.
 * Tap it and the controls fan out.
 */
@Composable
private fun Puck(model: AppModel, session: WebSession, goHome: () -> Unit, switchSite: () -> Unit) {
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var isOpen by remember { mutableStateOf(false) }
    val items = listOf(
        Item("Home", Glyphs.home, action = goHome),
        Item("Open ${session.site.other.title}", session.site.other.glyph, action = switchSite),
        Item("Reload", Glyphs.reload, action = session::reload),
        Item("Back", Glyphs.back, session.canGoBack, session::goBack),
    )
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val size = 52.dp
        val step = 62.dp
        val highest = insets.calculateTopPadding() + 26.dp
        val lowest = (maxHeight - insets.calculateBottomPadding() - 156.dp).coerceAtLeast(highest + 1.dp)
        fun rest(onLeft: Boolean, height: Float) = with(density) {
            Offset((if (onLeft) 12.dp else maxWidth - size - 12.dp).toPx(), (highest + (lowest - highest) * height).toPx())
        }
        val place = remember { Animatable(rest(model.puckOnLeft, model.puckHeight), Offset.VectorConverter) }
        LaunchedEffect(maxWidth, maxHeight) { place.snapTo(rest(model.puckOnLeft, model.puckHeight)) }
        var isHeld by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (isHeld) 1.14f else 1f, pop(), label = "held")
        // Opens upwards, unless there is no room for it there.
        val direction = if (with(density) { place.value.y.toDp() } - step * items.size > insets.calculateTopPadding()) -1 else 1

        AnimatedVisibility(isOpen, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f)).pointerInput(Unit) { detectTapGestures { isOpen = false } })
        }
        items.forEachIndexed { index, item ->
            val reach by animateFloatAsState(if (isOpen) 1f else 0f, tween(260 + index * 45), label = "fan")
            if (reach > 0f) Box(
                Modifier.offset { place.value.round() + IntOffset(0, (direction * (index + 1) * step.toPx() * reach).roundToInt()) }
                    .size(size).scale(0.3f + 0.7f * reach).alpha(reach * if (item.isEnabled) 1f else 0.4f)
                    .press(isEnabled = item.isEnabled && isOpen) { isOpen = false; item.action() }.glass(CircleShape, 0.8f),
                Alignment.Center,
            ) { Glyph(item.symbol, item.name) }
        }
        Box(
            Modifier.offset { place.value.round() }.size(size).scale(scale)
                .semantics {
                    contentDescription = if (isOpen) "Close controls" else "Controls"
                    role = Role.Button
                    onClick { isOpen = !isOpen; true }
                }
                .pointerInput(Unit) { detectTapGestures { isOpen = !isOpen } }
                .pointerInput(maxWidth, maxHeight) {
                    val tracker = VelocityTracker()
                    detectDragGestures(
                        onDragStart = { isHeld = true; isOpen = false; tracker.resetTracking() },
                        onDragCancel = { isHeld = false; scope.launch { place.animateTo(rest(model.puckOnLeft, model.puckHeight), pop()) } },
                        onDragEnd = {
                            isHeld = false
                            // Where a flick would carry it, not just where it was let go.
                            val speed = tracker.calculateVelocity()
                            val end = place.value + Offset(speed.x, speed.y) * 0.16f
                            val onLeft = end.x + size.toPx() / 2 < maxWidth.toPx() / 2
                            val height = ((end.y - highest.toPx()) / (lowest - highest).toPx()).coerceIn(0f, 1f)
                            model.movePuck(onLeft, height)
                            scope.launch { place.animateTo(rest(onLeft, height), pop()) }
                        },
                    ) { change, amount ->
                        change.consume()
                        // Measured on the screen: the puck moves along with the finger.
                        tracker.addPosition(change.uptimeMillis, place.value + change.position)
                        scope.launch { place.snapTo(place.value + amount) }
                    }
                }
                .glass(CircleShape, 0.8f),
            Alignment.Center,
        ) { AnimatedContent(isOpen, label = "puck") { Glyph(if (it) Glyphs.close else Glyphs.waves, null) } }
    }
}

private fun Offset.round() = IntOffset(x.roundToInt(), y.roundToInt())
