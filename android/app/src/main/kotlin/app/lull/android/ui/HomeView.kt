package app.lull.android.ui

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import app.lull.android.AppModel
import app.lull.android.Day
import app.lull.android.Site
import app.lull.android.Updates
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun HomeView(model: AppModel, cards: SnapshotStateMap<Site, Rect>, open: (Site) -> Unit, openSettings: () -> Unit) {
    val context = LocalContext.current
    Box(Modifier.fillMaxSize().safeDrawingPadding(), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxSize().padding(horizontal = 22.dp).padding(top = 6.dp, bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth().arrive(0), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("Lull", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Box(Modifier.size(48.dp).press(action = openSettings).glass(CircleShape, 0.25f), Alignment.Center) { Glyph(Glyphs.settings, "Settings") }
            }
            Spacer(Modifier.height(28.dp))
            Time(model, Modifier.arrive(1))
            Spacer(Modifier.weight(1f).heightIn(min = 24.dp))
            Removed(model.today, Modifier.arrive(2))

            AnimatedVisibility(model.newApp != null) {
                Row(
                    Modifier.padding(bottom = 12.dp).fillMaxWidth().heightIn(min = 52.dp)
                        .press { context.startActivity(Intent(Intent.ACTION_VIEW, Updates.APP.toUri())) }
                        .glass(CircleShape, 0.3f).padding(horizontal = 18.dp),
                    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
                ) {
                    Glyph(Glyphs.download, null)
                    Text("Download Lull ${model.newApp.orEmpty()}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            CopiedLink(model)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Site.entries.forEachIndexed { index, site ->
                    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
                    SiteCard(site, model.today.seconds[site.id] ?: 0, Modifier.arrive(3 + index).onPlaced { place[0] = it }) {
                        // Measured when it is tapped, so the page grows from where the card is right now.
                        place[0]?.takeIf { it.isAttached }?.let { cards[site] = it.boundsInRoot() }
                        open(site)
                    }
                }
            }
        }
    }
}

@Composable
private fun Time(model: AppModel, modifier: Modifier) {
    var showsWeek by remember { mutableStateOf(false) }
    val size by animateFloatAsState(if (showsWeek) 56f else 104f, glide(), label = "time")
    Column(modifier.press(if (showsWeek) "Hide the week" else "Show the week") { showsWeek = !showsWeek }) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AnimatedContent(
                model.today.totalSeconds / 60, Modifier.alignByBaseline(), label = "minutes",
                transitionSpec = { (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { -it / 2 } + fadeOut()) using SizeTransform(clip = false) },
            ) { Text("$it", fontSize = size.sp, lineHeight = size.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.03 * size).sp) }
            Text("min", Modifier.alignByBaseline().alpha(0.75f), fontSize = 22.sp, fontWeight = FontWeight.Medium)
        }
        val left = (model.allowedSeconds - model.today.totalSeconds).coerceAtLeast(0)
        Text(
            when {
                model.dailyLimit == 0 -> "today"
                left == 0 -> "today. That’s your limit."
                else -> "today, ${(left + 59) / 60} left"
            },
            Modifier.alpha(0.75f), fontSize = 16.sp,
        )
        AnimatedVisibility(showsWeek, enter = expandVertically(glide()) + fadeIn(), exit = shrinkVertically(glide()) + fadeOut()) {
            Week(model.ledger.week(LocalDate.now()), model.dailyLimit)
        }
    }
}

@Composable
private fun Week(week: List<Pair<LocalDate, Day>>, limit: Int) {
    val most = maxOf(week.maxOf { it.second.totalSeconds }, limit * 60, 60)
    Row(Modifier.padding(top = 20.dp).fillMaxWidth().height(150.dp), Arrangement.spacedBy(10.dp)) {
        week.forEachIndexed { index, (date, day) ->
            val growth = remember { Animatable(0f) }
            LaunchedEffect(Unit) {
                delay(index * 35L)
                growth.animateTo(1f, glide())
            }
            val name = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "$name, ${day.totalSeconds / 60} minutes" }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.weight(1f).fillMaxWidth(), Alignment.BottomCenter) {
                    val isOver = limit > 0 && day.totalSeconds > limit * 60
                    Box(
                        Modifier.fillMaxWidth().heightIn(min = 5.dp).fillMaxHeight((day.totalSeconds.toFloat() / most * growth.value).coerceIn(0f, 1f))
                            .background(if (isOver) Palette.sun else Palette.foam.copy(alpha = if (index == 6) 1f else 0.5f), RoundedCornerShape(7.dp)),
                    )
                }
                Text(date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()), Modifier.padding(top = 8.dp).alpha(0.7f), fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun Removed(day: Day, modifier: Modifier) {
    val parts = listOf("ads" to "ads", "shorts" to "Shorts and Reels", "ai" to "AI posts", "suggested" to "suggestions", "sponsor" to "sponsor breaks")
        .mapNotNull { (kind, name) -> day.removed[kind]?.let { "$it $name" } }
    if (parts.isEmpty()) return
    val list = if (parts.size == 1) parts[0] else parts.dropLast(1).joinToString(", ") + " and " + parts.last()
    Text("Kept out today: $list", modifier.padding(bottom = 18.dp).alpha(0.8f).animateContentSize(), fontSize = 13.sp)
}

/** Offers to open a link that was copied in another app. It is only read when tapped. */
@Composable
private fun CopiedLink(model: AppModel) {
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    var isOffered by remember { mutableStateOf(false) }
    var isUnknown by remember { mutableStateOf(false) }
    val isFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(isFocused) {
        // Android tells us about the clipboard only while the app has the focus.
        val about = clipboard.primaryClipDescription.takeIf { isFocused } ?: return@LaunchedEffect
        if (!about.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) && !about.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)) return@LaunchedEffect
        if (!model.isNewCopy(about.timestamp)) return@LaunchedEffect
        isOffered = true
        isUnknown = false
    }
    AnimatedVisibility(isOffered, enter = scaleIn(glide(), 0.92f) + fadeIn() + expandVertically(), exit = scaleOut(glide(), 0.92f) + fadeOut() + shrinkVertically()) {
        Row(
            Modifier.padding(bottom = 12.dp).fillMaxWidth().heightIn(min = 52.dp).press(isEnabled = !isUnknown) {
                val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(model.context)?.toString().orEmpty()
                if (model.open(text)) isOffered = false else isUnknown = true
            }.glass(CircleShape, 0.3f).padding(horizontal = 18.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            Glyph(Glyphs.link, null)
            Text(if (isUnknown) "Not an Instagram or YouTube link" else "Open the link you copied", fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun SiteCard(site: Site, seconds: Int, modifier: Modifier, action: () -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 84.dp).press(action = action).glass(RoundedCornerShape(28.dp), 0.35f).padding(16.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        Box(Modifier.size(50.dp).background(site.color, RoundedCornerShape(16.dp)), Alignment.Center) { Glyph(site.glyph, null, color = Palette.ink) }
        Column(Modifier.weight(1f)) {
            Text(site.title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(
                when {
                    seconds == 0 -> "Not opened today"
                    seconds < 60 -> "Under a minute today"
                    else -> "${seconds / 60} min today"
                },
                Modifier.alpha(0.7f), fontSize = 13.sp,
            )
        }
        Box(Modifier.alpha(0.6f)) { Glyph(Glyphs.open, null) }
    }
}

/** Rises into place once, one row after another. */
private fun Modifier.arrive(order: Int) = composed {
    val presence = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(50 + order * 60L)
        presence.animateTo(1f, glide())
    }
    graphicsLayer {
        translationY = (1 - presence.value) * 26 * density
        alpha = presence.value.coerceIn(0f, 1f)
    }
}
