package com.couchpad.remote.ui

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.Morph
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Endless ambient animations; UI tests switch them off because they never let Compose go idle. */
object AmbientMotion {
    @Volatile var enabled = true
}

/**
 * Turns a Material component's press events into a real key press and release, so
 * Material 3 Expressive buttons (with their shape morphs and ripples) can act as held
 * keyboard/mouse keys.
 *
 * - [onDown]/[onUp]: called on press and release (a held arrow then auto-repeats on the PC).
 * - [repeat]: re-fires [onDown] every 110 ms while held (volume).
 * - [onLongPress]: if set, a hold longer than 500 ms calls it instead of [onTap] on release.
 */
@Composable
fun PressBridge(
    source: InteractionSource,
    onDown: (() -> Unit)? = null,
    onUp: (() -> Unit)? = null,
    onTap: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    repeat: Boolean = false,
) {
    val view = LocalView.current
    val down by rememberUpdatedState(onDown)
    val up by rememberUpdatedState(onUp)
    val tap by rememberUpdatedState(onTap)
    val long by rememberUpdatedState(onLongPress)
    LaunchedEffect(source, repeat) {
        var holdJob: Job? = null
        var longFired = false
        source.interactions.collect { i ->
            when (i) {
                is PressInteraction.Press -> {
                    tick(view)
                    longFired = false
                    down?.invoke()
                    holdJob?.cancel()
                    holdJob = launch {
                        if (repeat) {
                            delay(380)
                            while (true) { up?.invoke(); down?.invoke(); clock(view); delay(110) }
                        } else if (long != null) {
                            delay(500)
                            longFired = true
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        }
                    }
                }
                is PressInteraction.Release, is PressInteraction.Cancel -> {
                    holdJob?.cancel()
                    up?.invoke()
                    if (i is PressInteraction.Release) {
                        if (longFired) long?.invoke() else tap?.invoke()
                    }
                }
            }
        }
    }
}

private fun tick(view: View) { view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }
private fun clock(view: View) { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }

/**
 * A shape that blends between two Material 3 Expressive shapes (e.g. a circle and a
 * 9-sided cookie). Progress is clamped, so a springy animation that overshoots can
 * never produce an invalid outline.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class MorphShape(private val morph: Morph, progress: Float, private val rotation: Float = 0f) : Shape {
    private val p = progress.coerceIn(0f, 1f)

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        if (size.minDimension <= 0f) return Outline.Rectangle(androidx.compose.ui.geometry.Rect.Zero)
        val path: Path = morph.toPath(progress = p, path = Path())
        val m = Matrix().apply { scale(x = size.width, y = size.height) }
        path.transform(m)
        if (rotation != 0f) {
            val c = path.getBounds().center
            path.transform(Matrix().apply { translate(c.x, c.y); rotateZ(rotation); translate(-c.x, -c.y) })
        }
        path.translate(size.center - path.getBounds().center)
        return Outline.Generic(path)
    }

    override fun equals(other: Any?) = other is MorphShape && other.morph === morph && other.p == p && other.rotation == rotation
    override fun hashCode() = 31 * (31 * morph.hashCode() + p.hashCode()) + rotation.hashCode()
}
