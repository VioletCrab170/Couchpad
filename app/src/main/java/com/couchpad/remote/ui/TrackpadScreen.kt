package com.couchpad.remote.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ButtonShapes
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.couchpad.remote.hid.MouseButton
import com.couchpad.remote.hid.PointerAccumulator
import com.couchpad.remote.hid.RemoteController

private class TrailPoint(val pos: Offset, val time: Long)
private class TapRing(val pos: Offset, val time: Long)
private fun nowMs() = System.nanoTime() / 1_000_000
private const val TRAIL_MS = 400L
private const val TAP_MS = 500L

/** [chip] is e.g. "2560×1440 · 120 Hz" from the PC app, or the link in use. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TrackpadScreen(controller: RemoteController, chip: String) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    var speed by rememberSaveable { mutableFloatStateOf(1.6f) }
    val acc = remember { PointerAccumulator(speed) }
    val trail = remember { mutableStateListOf<TrailPoint>() }
    val taps = remember { mutableStateListOf<TapRing>() }
    var frame by remember { mutableLongStateOf(0L) }
    var used by rememberSaveable { mutableStateOf(false) }
    val hintAlpha by animateFloatAsState(if (used) 0f else 1f, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "hint")

    val animating = trail.isNotEmpty() || taps.isNotEmpty()
    LaunchedEffect(animating) {
        while (animating) {
            withFrameMillis { }
            frame = nowMs()
            trail.removeAll { frame - it.time > TRAIL_MS }
            taps.removeAll { frame - it.time > TAP_MS }
            if (trail.isEmpty() && taps.isEmpty()) break
        }
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Trackpad", style = MaterialTheme.typography.titleLargeEmphasized, modifier = Modifier.padding(start = 4.dp))
            Spacer(Modifier.weight(1f))
            Surface(shape = CircleShape, color = cs.surfaceContainerHigh) {
                Text(
                    chip, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp).testTag("pad_chip"),
                )
            }
        }

        Surface(shape = RoundedCornerShape(32.dp), color = cs.surfaceContainerLow, modifier = Modifier.weight(1f).fillMaxWidth()) {
            Box(
                Modifier.fillMaxSize().testTag("trackpad").pointerInput(Unit) {
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val first = awaitFirstDown(requireUnconsumed = false)
                        if (first.position.x > size.width - 56.dp.toPx()) return@awaitEachGesture // scroll strip
                        used = true
                        val start = first.uptimeMillis
                        var travelled = 0f
                        var maxFingers = 1
                        var lastCentroid: Offset? = null
                        var end = start
                        trail += TrailPoint(first.position, nowMs())
                        while (true) {
                            val event = awaitPointerEvent()
                            val down = event.changes.filter { it.pressed }
                            end = event.changes.maxOf { it.uptimeMillis }
                            if (down.isEmpty()) break
                            maxFingers = maxOf(maxFingers, down.size)
                            if (down.size == 1 && maxFingers == 1) {
                                val c = down[0]
                                val d = c.position - c.previousPosition
                                travelled += d.getDistance()
                                val (mx, my) = acc.move(d.x, d.y, density)
                                controller.move(mx, my)
                                trail += TrailPoint(c.position, nowMs())
                            } else if (down.size >= 2) {
                                val centroid = Offset(down.map { it.position.x }.average().toFloat(), down.map { it.position.y }.average().toFloat())
                                lastCentroid?.let { last ->
                                    val d = centroid - last
                                    travelled += d.getDistance()
                                    // Natural scrolling: fingers up moves the page up.
                                    val (wheel, pan) = acc.scroll(d.y / density, -d.x / density)
                                    controller.scroll(wheel, pan)
                                }
                                lastCentroid = centroid
                                trail += TrailPoint(centroid, nowMs())
                            }
                            event.changes.forEach { it.consume() }
                        }
                        if (travelled < slop && end - start < 300) {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            taps += TapRing(first.position, nowMs())
                            controller.click(if (maxFingers >= 2) MouseButton.RIGHT else MouseButton.LEFT)
                        }
                    }
                },
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val step = 24.dp.toPx()
                    var y = step / 2
                    while (y < size.height) {
                        var x = step / 2
                        while (x < size.width - 48.dp.toPx()) { drawCircle(cs.outlineVariant, radius = 1.2.dp.toPx(), center = Offset(x, y)); x += step }
                        y += step
                    }
                    val now = frame
                    for (i in 1 until trail.size) {
                        val a = trail[i - 1]; val b = trail[i]
                        val life = 1f - ((now - b.time).toFloat() / TRAIL_MS).coerceIn(0f, 1f)
                        drawLine(cs.primary.copy(alpha = 0.6f * life), a.pos, b.pos, strokeWidth = (2f + 8f * life) * density, cap = StrokeCap.Round)
                    }
                    for (t in taps) {
                        val k = ((now - t.time).toFloat() / TAP_MS).coerceIn(0f, 1f)
                        drawCircle(cs.primary.copy(alpha = 1f - k), radius = 12.dp.toPx() * (1 + 2.5f * k), center = t.pos, style = Stroke(2.dp.toPx()))
                    }
                }
                Text(
                    "Drag to move · tap to click\nTwo fingers to scroll or right-click",
                    style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(end = 48.dp).alpha(hintAlpha),
                )
                ScrollStrip(controller, acc, Modifier.align(Alignment.CenterEnd).padding(end = 8.dp, top = 12.dp, bottom = 12.dp))
            }
        }

        MouseButtons(controller)

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(horizontal = 4.dp)) {
            Icon(Icons.Rounded.Speed, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Text("Speed", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
            Slider(
                value = speed, onValueChange = { speed = it; acc.speed = it }, valueRange = 0.5f..3f,
                modifier = Modifier.weight(1f).testTag("speed"),
            )
        }
    }
}

/** Left / right mouse buttons: a connected Expressive button group; each stays held while pressed. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MouseButtons(controller: RemoteController) {
    val left = remember { MutableInteractionSource() }
    val right = remember { MutableInteractionSource() }
    PressBridge(left, onDown = { controller.buttonDown(MouseButton.LEFT) }, onUp = { controller.buttonUp(MouseButton.LEFT) })
    PressBridge(right, onDown = { controller.buttonDown(MouseButton.RIGHT) }, onUp = { controller.buttonUp(MouseButton.RIGHT) })
    val lead = ButtonGroupDefaults.connectedLeadingButtonShapes()
    val trail = ButtonGroupDefaults.connectedTrailingButtonShapes()
    ButtonGroup(
        overflowIndicator = { },
        modifier = Modifier.fillMaxWidth().height(64.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        customItem(
            buttonGroupContent = {
                FilledTonalButton(
                    onClick = { }, shapes = ButtonShapes(lead.shape, lead.pressedShape), interactionSource = left,
                    modifier = Modifier.weight(1f).height(64.dp).animateWidth(left).semantics { contentDescription = "Left mouse button" }.testTag("btn_left_click"),
                ) { Text("Left", style = MaterialTheme.typography.labelLargeEmphasized) }
            },
            menuContent = { },
        )
        customItem(
            buttonGroupContent = {
                FilledTonalButton(
                    onClick = { }, shapes = ButtonShapes(trail.shape, trail.pressedShape), interactionSource = right,
                    modifier = Modifier.weight(1f).height(64.dp).animateWidth(right).semantics { contentDescription = "Right mouse button" }.testTag("btn_right_click"),
                ) { Text("Right", style = MaterialTheme.typography.labelLargeEmphasized) }
            },
            menuContent = { },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ScrollStrip(controller: RemoteController, acc: PointerAccumulator, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    var grip by remember { mutableFloatStateOf(0f) }
    val gripOffset by animateFloatAsState(grip, MaterialTheme.motionScheme.fastSpatialSpec(), label = "grip")
    Surface(shape = CircleShape, color = cs.surfaceContainerHigh, modifier = modifier.width(40.dp).fillMaxHeight()) {
        Column(
            Modifier.fillMaxSize().testTag("scroll_strip").pointerInput(Unit) {
                detectVerticalDragGestures(onDragEnd = { grip = 0f }, onDragCancel = { grip = 0f }) { change, dy ->
                    change.consume()
                    grip = (grip + dy / density).coerceIn(-60f, 60f)
                    val (wheel, _) = acc.scroll(-dy / density, 0f) // like a wheel: drag down scrolls down
                    controller.scroll(wheel)
                }
            }.padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Icon(Icons.Rounded.ExpandLess, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Box(Modifier.offset(y = gripOffset.dp).size(width = 4.dp, height = 40.dp).background(cs.outline, RoundedCornerShape(2.dp)))
            Icon(Icons.Rounded.ExpandMore, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
    }
}
