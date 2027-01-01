package app.lull.android.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lull.android.Site
import app.lull.android.Tab

object Palette {
    val ink = Color(0xFF091720)
    val dusk = Color(0xFF264152)
    val deep = Color(0xFF0B343D)
    val shallow = Color(0xFF216669)
    val foam = Color(0xFFEDF4EC)
    val sun = Color(0xFFFF8257)
    val sand = Color(0xFFF6C98F)
}

/** Used for everything that moves across the screen, so the app feels like one object. */
fun <T> glide() = spring<T>(dampingRatio = 0.84f, stiffness = 150f)
fun <T> pop() = spring<T>(dampingRatio = 0.68f, stiffness = Spring.StiffnessMediumLow)

/** A dark pane with a light edge. */
fun Modifier.glass(shape: Shape, strength: Float = 0.5f) =
    clip(shape).background(Palette.ink.copy(alpha = strength)).background(Palette.foam.copy(alpha = 0.09f)).border(0.7.dp, Palette.foam.copy(alpha = 0.16f), shape)

/** Dips while held. */
fun Modifier.press(label: String? = null, isEnabled: Boolean = true, action: () -> Unit) = composed {
    val touches = remember { MutableInteractionSource() }
    val isPressed by touches.collectIsPressedAsState()
    val scale by animateFloatAsState(if (isPressed) 0.955f else 1f, pop(), label = "press")
    val haptics = LocalHapticFeedback.current
    graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(touches, indication = null, enabled = isEnabled, onClickLabel = label, role = Role.Button) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            action()
        }
}

@Composable
fun Glyph(icon: ImageVector, label: String?, size: Dp = 22.dp, color: Color = Palette.foam) =
    Icon(icon, label, Modifier.size(size), tint = color)

/** Icons by Lucide (https://lucide.dev), ISC licence. */
object Glyphs {
    private fun draw(path: String): ImageVector = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(addPathNodes(path), stroke = SolidColor(Color.White), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        .build()

    private fun circle(x: Float, y: Float, r: Float) = "M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0"

    val home = draw("M15 21v-8a1 1 0 0 0-1-1h-4a1 1 0 0 0-1 1v8M3 10a2 2 0 0 1 .709-1.528l7-6a2 2 0 0 1 2.582 0l7 6A2 2 0 0 1 21 10v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z")
    val search = draw("m21 21-4.34-4.34" + circle(11f, 11f, 8f))
    val create = draw("M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM8 12h8M12 8v8")
    val send = draw("M10.03 15.76a3 3 0 0 0-1.8-1.8l-5.71-2.08a1 1 0 0 1 .1-1.8l17-7a1 1 0 0 1 1.3 1.3l-7 17a1 1 0 0 1-1.86-.04zM20.7 3.3 9.34 14.66")
    val person = draw("M17.925 20.056a6 6 0 0 0-11.851.001" + circle(12f, 11f, 4f) + circle(12f, 12f, 10f))
    val video = draw("M15.033 9.44a.647.647 0 0 1 0 1.12l-4.065 2.352a.645.645 0 0 1-.968-.56V7.648a.645.645 0 0 1 .967-.56zM7 21h10M4 3h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z")
    val waves = draw("M2 12q2.5 2 5 0t5 0 5 0 5 0M2 19q2.5 2 5 0t5 0 5 0 5 0M2 5q2.5 2 5 0t5 0 5 0 5 0")
    val close = draw("M18 6 6 18M6 6l12 12")
    val back = draw("m15 18-6-6 6-6")
    val reload = draw("M21 12a9 9 0 1 1-9-9c2.52 0 4.93 1 6.74 2.74L21 8M21 3v5h-5")
    val settings = draw("M14 17H5M19 7h-9" + circle(17f, 17f, 3f) + circle(7f, 7f, 3f))
    val open = draw("M7 7h10v10M7 17 17 7")
    val link = draw("m11 6 1.5-1.5a5 5 0 0 1 8.415 3.51A5 5 0 0 1 19.5 11.5L18 13M13 18l-1.5 1.5a5 5 0 0 1-8.415-3.51A5 5 0 0 1 4.5 12.5L6 11M9 15l6-6")
    val camera = draw("M13.997 4a2 2 0 0 1 1.76 1.05l.486.9A2 2 0 0 0 18.003 7H20a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2h1.997a2 2 0 0 0 1.759-1.048l.489-.904A2 2 0 0 1 10.004 4z" + circle(12f, 13f, 3f))
    val play = draw("M5 5a2 2 0 0 1 3.008-1.728l11.997 6.998a2 2 0 0 1 .003 3.458l-12 7A2 2 0 0 1 5 19z")
    val moon = draw("M18 5h4M20 3v4M20.985 12.486a9 9 0 1 1-9.473-9.472c.405-.022.617.46.402.803a6 6 0 0 0 8.268 8.268c.344-.215.825-.004.803.401")
    val offline = draw("M12 20h.01M8.5 16.429a5 5 0 0 1 7 0M5 12.859a10 10 0 0 1 5.17-2.69M19 12.859a10 10 0 0 0-2.007-1.523M2 8.82a15 15 0 0 1 4.177-2.643M22 8.82a15 15 0 0 0-11.288-3.764M2 2l20 20")
    val download = draw(circle(12f, 12f, 10f) + "M12 8v8M8 12l4 4 4-4")
    val skip = draw("M12 6a2 2 0 0 1 3.414-1.414l6 6a2 2 0 0 1 0 2.828l-6 6A2 2 0 0 1 12 18zM2 6a2 2 0 0 1 3.414-1.414l6 6a2 2 0 0 1 0 2.828l-6 6A2 2 0 0 1 2 18z")
}

val Site.glyph get() = if (this == Site.Instagram) Glyphs.camera else Glyphs.play
val Site.color get() = if (this == Site.Instagram) Palette.sand else Palette.sun

val Tab.glyph
    get() = when (this) {
        Tab.Home -> Glyphs.home
        Tab.Search -> Glyphs.search
        Tab.Create -> Glyphs.create
        Tab.Subscriptions -> Glyphs.video
        Tab.Messages -> Glyphs.send
        Tab.Profile, Tab.You -> Glyphs.person
    }
