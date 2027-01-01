package app.lull.android.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import app.lull.android.AppModel
import app.lull.android.BuildConfig
import app.lull.android.Site
import app.lull.android.Updates
import app.lull.android.isOn
import kotlinx.coroutines.launch

@Composable
fun SettingsView(model: AppModel, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var hasCopied by remember { mutableStateOf(false) }
    var asksToSignOut by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(Palette.ink).pointerInput(Unit) {}.safeDrawingPadding(), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 30.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp, start = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("Settings", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Box(Modifier.size(48.dp).press(action = close).glass(CircleShape, 0.25f), Alignment.Center) { Glyph(Glyphs.close, "Done") }
            }
            Group("Keep out") {
                Toggle(model, "hideAds", "Ads")
                Toggle(model, "hideShortVideo", "Reels and Shorts")
                Toggle(model, "hideSuggested", "Suggested posts")
                Toggle(model, "hideComments", "Comments")
            }
            val strictness = model.settings["aiStrictness"]
            Group(
                "AI",
                when {
                    !model.settings.isOn("hideAi") -> "AI-made posts are shown like any other."
                    strictness == "labelled" -> "Hides posts that Instagram itself marks as AI."
                    strictness == "strict" -> "Also collapses posts that only mention an AI tool. Expect some mistakes."
                    else -> "Also collapses posts whose caption or title says they’re AI-made. Tap one to show it."
                },
            ) {
                Toggle(model, "hideAi", "AI-made posts")
                AnimatedVisibility(model.settings.isOn("hideAi")) {
                    Choice(listOf("labelled" to "Labelled", "balanced" to "Balanced", "strict" to "Strict"), strictness) { model.change("aiStrictness", it) }
                }
            }
            Group("Instagram") {
                Toggle(model, "messagesOnly", "Messages only")
                Toggle(model, "hideExplore", "Hide the Explore grid")
                Toggle(model, "hideStories", "Hide stories")
            }
            Group("YouTube") {
                Toggle(model, "subscriptionsFirst", "Start on subscriptions")
                Toggle(model, "hideRelated", "Hide related videos")
                Toggle(model, "backgroundPlay", "Keep playing in the background")
            }
            Group(null, "The times come from people who use SponsorBlock (sponsor.ajay.app). Lull sends a small fragment of the video’s fingerprint, never the video itself.") {
                Toggle(model, "skipSponsors", "Skip sponsors")
                Toggle(model, "skipSelfPromo", "Skip self-promotion")
            }
            Group("Your time") {
                Text("Daily limit", Modifier.padding(start = 18.dp, top = 14.dp))
                Choice(listOf(0 to "None") + listOf(15, 30, 45, 60, 90, 120).map { it to "$it min" }, model.dailyLimit, model::limit)
                Toggle(model, "grayscale", "Black and white pages")
            }
            if (Build.VERSION.SDK_INT >= 31) Group("Links from other apps", "On the next screen, tap Add link and choose the YouTube and Instagram addresses. Then a YouTube link in WhatsApp opens here. You can also share any link to Lull.") {
                Press("Open links in Lull") { context.startActivity(Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, "package:${context.packageName}".toUri())) }
            }
            Group(
                "Something slipped through?",
                if (hasCopied) "Copied. Paste it into an issue on GitHub." else "Leave the page as it is, go home and copy a report. It describes the page’s structure, without words, names or pictures.",
            ) {
                for (site in Site.entries) Press("Copy report for ${site.title}", model.sessions[site] != null) {
                    model.sessions[site]?.outline { outline ->
                        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Lull report", outline))
                        hasCopied = true
                    }
                }
            }
            Group("Updates", "Lull ${BuildConfig.VERSION_NAME}, filters ${model.filtersVersion}. New filters arrive by themselves.") {
                Press(if (model.isChecking) "Checking…" else "Check for updates", !model.isChecking) { scope.launch { model.checkForUpdates(now = true) } }
                model.newApp?.let { version -> Press("Download Lull $version") { context.startActivity(Intent(Intent.ACTION_VIEW, Updates.APP.toUri())) } }
            }
            Group(null, "Lull has no account and no server. Your sign-ins, times and counts stay on this phone.") {
                Press("Sign out of both sites", color = Palette.sun) { asksToSignOut = true }
            }
        }
    }
    if (asksToSignOut) AlertDialog(
        onDismissRequest = { asksToSignOut = false },
        title = { Text("Sign out of Instagram and YouTube?") },
        confirmButton = { TextButton({ asksToSignOut = false; model.signOutEverywhere(); close() }) { Text("Sign out") } },
        dismissButton = { TextButton({ asksToSignOut = false }) { Text("Cancel") } },
    )
}

@Composable
private fun Group(title: String?, note: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(top = if (title == null) 14.dp else 26.dp)) {
        if (title != null) Text(title, Modifier.padding(start = 18.dp, bottom = 8.dp).alpha(0.7f), fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Column(Modifier.fillMaxWidth().background(Palette.foam.copy(alpha = 0.07f), RoundedCornerShape(24.dp)).animateContentSize().padding(vertical = 4.dp), content = content)
        if (note != null) Text(note, Modifier.padding(horizontal = 18.dp, vertical = 8.dp).alpha(0.6f), fontSize = 13.sp, lineHeight = 18.sp)
    }
}

@Composable
private fun Toggle(model: AppModel, setting: String, name: String) {
    val isOn = model.settings.isOn(setting)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).toggleable(isOn, role = Role.Switch) { model.change(setting, it) }.padding(horizontal = 18.dp),
        Arrangement.SpaceBetween, Alignment.CenterVertically,
    ) {
        Text(name, Modifier.weight(1f), fontSize = 16.sp)
        Switch(isOn, onCheckedChange = null)
    }
}

@Composable
private fun <T> Choice(options: List<Pair<T, String>>, chosen: Any?, choose: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp)) {
        for ((value, name) in options) {
            val isChosen = value == chosen
            Box(
                Modifier.heightIn(min = 44.dp).semantics { selected = isChosen }.press { choose(value) }
                    .background(if (isChosen) Palette.sun else Palette.foam.copy(alpha = 0.1f), CircleShape).padding(horizontal = 18.dp),
                Alignment.Center,
            ) { Text(name, color = if (isChosen) Palette.ink else Palette.foam, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun Press(name: String, isEnabled: Boolean = true, color: Color = Palette.foam, action: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 54.dp).press(isEnabled = isEnabled, action = action).padding(horizontal = 18.dp), Alignment.CenterStart) {
        Text(name, Modifier.alpha(if (isEnabled) 1f else 0.4f), color = color, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}
