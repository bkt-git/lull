package app.lull.android.ui

import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import kotlin.math.PI
import kotlin.math.sin

/** True when the person has turned animations off. */
@Composable
fun isMotionReduced(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

private class Wave(val offset: Float, val height: Float, val length: Float, val speed: Float, val color: androidx.compose.ui.graphics.Color)

// Back to front: slower and paler far away, quicker and darker close by.
private val waves = listOf(
    Wave(0f, 9f, 1.15f, 0.32f, Palette.shallow.copy(alpha = 0.72f)),
    Wave(34f, 12f, 0.85f, -0.45f, Palette.deep.copy(alpha = 0.88f)),
    Wave(84f, 15f, 0.70f, 0.62f, Palette.ink),
)

/** The sea behind the home screen. It rises as the day's time is used, until it covers the sun. */
@Composable
fun Tide(level: Float, isStill: Boolean) {
    val shownLevel by animateFloatAsState(level, tween(1600), label = "tide")
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isStill) {
        var last = 0L
        while (!isStill) withFrameNanos { now ->
            if (last != 0L) time += (now - last) / 1e9f
            last = now
        }
    }
    val path = remember { Path() }
    Canvas(Modifier.fillMaxSize().background(Palette.ink).background(Brush.verticalGradient(listOf(Palette.ink, Palette.dusk, Palette.sun.copy(alpha = 0.55f))))) {
        val water = size.height * (0.66f - 0.40f * shownLevel)
        val radius = size.width * 0.23f
        val center = Offset(size.width * 0.70f, size.height * 0.40f + sin(time * 0.35f) * 5 * density)
        drawCircle(Brush.radialGradient(listOf(Palette.sun.copy(alpha = 0.5f), Palette.sun.copy(alpha = 0f)), center, radius * 1.8f), radius * 1.8f, center)
        drawCircle(Brush.verticalGradient(listOf(Palette.sand, Palette.sun), center.y - radius, center.y + radius), radius, center)
        for (wave in waves) draw(path, wave, water + wave.offset * density, time * wave.speed)
    }
}

private fun DrawScope.draw(path: Path, wave: Wave, y: Float, phase: Float) {
    val turns = 2 * PI.toFloat() / (size.width * wave.length)
    val step = 6 * density
    path.rewind()
    path.moveTo(0f, size.height)
    var x = 0f
    while (x <= size.width + step) {
        path.lineTo(x, y + (sin(x * turns + phase) + sin(x * turns * 2.3f - phase * 1.4f) * 0.3f) * wave.height * density)
        x += step
    }
    path.lineTo(size.width + step, size.height)
    path.close()
    drawPath(path, wave.color)
}
