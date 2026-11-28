package com.couchpad.remote.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeMute
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ButtonGroupScope
import androidx.compose.material3.ButtonShapes
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButtonDefaults.IconButtonWidthOption
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.core.content.ContextCompat
import androidx.graphics.shapes.Morph
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.couchpad.remote.hid.Consumer
import com.couchpad.remote.hid.Key
import com.couchpad.remote.hid.Mod
import com.couchpad.remote.hid.RemoteController
import com.couchpad.remote.ui.theme.LocalPalette
import com.couchpad.remote.voice.VoiceInput
import com.couchpad.remote.wifi.MediaInfo
import kotlinx.coroutines.launch
import kotlin.math.sin

/** What the header shows about the PC. */
data class PcHeader(val name: String, val status: String, val connected: Boolean)

/** Everything the remote screen needs from the PC agent (all optional). */
data class PcLive(
    val volume: Int?,           // null: unknown (no PC app)
    val muted: Boolean,
    val media: MediaInfo?,
    val art: Pair<String, ByteArray>?,
    val emptyHint: String,
    val onSetVolume: ((Int) -> Unit)?,
    val onMute: (() -> Unit)?,  // exact mute via the PC app; otherwise the media key
)

@Composable
fun RemoteScreen(
    controller: RemoteController,
    header: PcHeader,
    live: PcLive,
    onHostClick: () -> Unit,
    onPowerClick: () -> Unit,
    notify: (String) -> Unit,
) {
    val context = LocalContext.current
    var showKeyboard by remember { mutableStateOf(false) }

    val voice = remember {
        VoiceInput(context) { text ->
            val skipped = controller.typeText(text)
            notify(if (skipped.isEmpty()) "Typed “$text”" else "Typed “$text”, skipped $skipped")
        }
    }
    DisposableEffect(Unit) { onDispose { voice.release() } }
    val voiceState by voice.state.collectAsStateWithLifecycle()
    LaunchedEffect(voiceState.error) { voiceState.error?.let(notify) }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) voice.start() else notify("Allow microphone access to use voice.")
    }
    val toggleVoice = {
        when {
            voiceState.listening -> voice.stop()
            !voice.isAvailable -> notify("No speech recognizer on this phone. Install or enable Google voice typing.")
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> voice.start()
            else -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TopBar(header, onHostClick, onPowerClick)
        NowPlaying(live)
        ActionRow(
            listening = voiceState.listening, level = voiceState.level, partial = voiceState.partial,
            muted = live.muted,
            onVoice = toggleVoice,
            onMute = { live.onMute?.invoke() ?: controller.tapConsumer(Consumer.MUTE) },
            onKeyboard = { showKeyboard = true },
        )
        // The d-pad takes whatever height is left, so nothing ever needs scrolling.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            DPad(controller, size = min(min(maxWidth * 0.78f, maxHeight), 280.dp))
        }
        NavRow(controller)
        MediaRow(controller, live.media?.playing)
        VolumeRow(controller, live)
    }

    if (showKeyboard) {
        TypeDialog(
            onSend = { text ->
                val skipped = controller.typeText(text)
                if (skipped.isNotEmpty()) notify("Skipped characters a keyboard can't type: $skipped")
            },
            onDismiss = { showKeyboard = false },
        )
    }
}

// ---------------------------------------------------------------- top bar

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TopBar(header: PcHeader, onHostClick: () -> Unit, onPowerClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            onClick = onHostClick,
            shape = CircleShape,
            color = cs.surfaceContainerHigh,
            modifier = Modifier.weight(1f).height(56.dp).testTag("host_chip"),
        ) {
            Row(Modifier.padding(start = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(MaterialShapes.Cookie6Sided.toShape()).background(cs.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.DesktopWindows, null, tint = cs.onPrimaryContainer, modifier = Modifier.size(20.dp)) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(header.name, style = MaterialTheme.typography.titleSmallEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(header.connected)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            header.status, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant,
                            maxLines = 1, modifier = Modifier.testTag("link_status"),
                        )
                    }
                }
                Icon(Icons.Rounded.UnfoldMore, null, tint = cs.onSurfaceVariant)
            }
        }
        FilledTonalIconButton(
            onClick = onPowerClick,
            shapes = IconButtonDefaults.shapes(),
            colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = cs.errorContainer, contentColor = cs.onErrorContainer),
            modifier = Modifier.size(IconButtonDefaults.mediumContainerSize()).testTag("btn_power"),
        ) { Icon(Icons.Rounded.PowerSettingsNew, "Power options") }
    }
}

@Composable
private fun StatusDot(on: Boolean) {
    val color = if (on) LocalPalette.current.good else MaterialTheme.colorScheme.outline
    Box(Modifier.size(8.dp), contentAlignment = Alignment.Center) {
        if (on && AmbientMotion.enabled) {
            val t = rememberInfiniteTransition(label = "ping")
            val k by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2000)), label = "ping-k")
            Box(Modifier.size(8.dp).graphicsLayer { scaleX = 1f + 1.6f * k; scaleY = 1f + 1.6f * k; alpha = 0.5f * (1f - k) }.background(color, CircleShape))
        }
        Box(Modifier.size(8.dp).background(color, CircleShape))
    }
}

// ---------------------------------------------------------------- now playing

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NowPlaying(live: PcLive) {
    val cs = MaterialTheme.colorScheme
    val media = live.media
    val playing = media?.playing == true
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(playing, media) {
        while (playing && AmbientMotion.enabled) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(500) }
    }
    val progress = media?.progress(now) ?: 0f

    Surface(shape = RoundedCornerShape(28.dp), color = cs.surfaceContainerLow, modifier = Modifier.fillMaxWidth().testTag("now_playing")) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            AlbumArt(media, live.art, playing)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    media?.title ?: "Nothing playing", style = MaterialTheme.typography.titleMediumEmphasized,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("np_title"),
                )
                Text(
                    media?.let { listOf(it.artist, it.app).filter(String::isNotBlank).joinToString(" · ") } ?: live.emptyHint,
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (media != null) {
                    // Expressive wavy progress: waves while playing, flattens when paused.
                    val amp by animateFloatAsState(if (playing) 1f else 0f, MaterialTheme.motionScheme.slowEffectsSpec(), label = "amp")
                    LinearWavyProgressIndicator(
                        progress = { progress },
                        amplitude = { amp },
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AlbumArt(media: MediaInfo?, art: Pair<String, ByteArray>?, playing: Boolean) {
    val cs = MaterialTheme.colorScheme
    val spin = if (playing && AmbientMotion.enabled) {
        val t = rememberInfiniteTransition(label = "spin")
        t.animateFloat(0f, 360f, infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "spin-a").value
    } else 0f
    val bitmap = remember(art?.first, media?.artKey) {
        if (art != null && media?.artKey == art.first) runCatching { BitmapFactory.decodeByteArray(art.second, 0, art.second.size)?.asImageBitmap() }.getOrNull() else null
    }
    Box(
        Modifier.size(60.dp).graphicsLayer { rotationZ = spin }.clip(MaterialShapes.Cookie9Sided.toShape())
            .background(Brush.linearGradient(listOf(cs.primaryContainer, cs.tertiaryContainer))),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(bitmap, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer { rotationZ = -spin })
        } else {
            Icon(Icons.Rounded.MusicNote, null, tint = cs.onPrimaryContainer, modifier = Modifier.graphicsLayer { rotationZ = -spin })
        }
    }
}

// ---------------------------------------------------------------- voice · mute · keyboard

/** A [ButtonGroup] item whose content can use the group's `animateWidth`/`weight` modifiers. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun ButtonGroupScope.item(content: @Composable ButtonGroupScope.() -> Unit) {
    val scope = this
    customItem(buttonGroupContent = { scope.content() }, menuContent = { })
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActionRow(
    listening: Boolean, level: Float, partial: String, muted: Boolean,
    onVoice: () -> Unit, onMute: () -> Unit, onKeyboard: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val voiceSrc = remember { MutableInteractionSource() }
    val muteSrc = remember { MutableInteractionSource() }
    val kbSrc = remember { MutableInteractionSource() }
    val container by animateColorAsState(if (listening) cs.tertiaryContainer else cs.primaryContainer, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "voice-c")
    val content by animateColorAsState(if (listening) cs.onTertiaryContainer else cs.onPrimaryContainer, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "voice-f")

    ButtonGroup(
        overflowIndicator = { },
        modifier = Modifier.fillMaxWidth().height(56.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Button(
                onClick = onVoice,
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
                interactionSource = voiceSrc,
                contentPadding = ButtonDefaults.contentPaddingFor(56.dp),
                modifier = Modifier.weight(1f).height(56.dp).animateWidth(voiceSrc).testTag("btn_voice"),
            ) {
                Icon(Icons.Rounded.Mic, null)
                Spacer(Modifier.width(10.dp))
                Text(
                    when { !listening -> "Voice"; partial.isNotEmpty() -> partial; else -> "Listening…" },
                    style = MaterialTheme.typography.labelLargeEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (listening) { Spacer(Modifier.weight(1f)); Waveform(level, content) }
            }
        }
        item {
            FilledTonalIconToggleButton(
                checked = muted,
                onCheckedChange = { onMute() },
                shapes = IconButtonDefaults.toggleableShapes(),
                interactionSource = muteSrc,
                modifier = Modifier.size(56.dp).animateWidth(muteSrc).testTag("btn_mute"),
            ) { Icon(if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, if (muted) "Unmute" else "Mute") }
        }
        item {
            FilledTonalIconButton(
                onClick = onKeyboard,
                shapes = IconButtonDefaults.shapes(),
                interactionSource = kbSrc,
                modifier = Modifier.size(56.dp).animateWidth(kbSrc).testTag("btn_keyboard"),
            ) { Icon(Icons.Rounded.Keyboard, "Type text") }
        }
    }
}

@Composable
private fun Waveform(level: Float, color: Color) {
    val phase = if (AmbientMotion.enabled) {
        val t = rememberInfiniteTransition(label = "wave")
        t.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(900, easing = LinearEasing)), label = "phase").value
    } else 0f
    Canvas(Modifier.size(width = 30.dp, height = 20.dp)) {
        val step = size.width / 5
        for (i in 0 until 5) {
            val wobble = (sin(phase + i * 1.3f) + 1f) / 2f
            val h = size.height * (0.25f + 0.75f * (0.4f * wobble + 0.6f * level)).coerceAtMost(1f)
            val x = step * i + step / 2
            drawLine(color, Offset(x, (size.height - h) / 2), Offset(x, (size.height + h) / 2), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

// ---------------------------------------------------------------- d-pad

private enum class Dir(val tag: String, val label: String, val key: Int, val icon: ImageVector, val angle: Float, val dx: Float, val dy: Float, val align: Alignment) {
    Up("up", "Up", Key.UP, Icons.Rounded.KeyboardArrowUp, 270f, 0f, -1f, Alignment.TopCenter),
    Right("right", "Right", Key.RIGHT, Icons.AutoMirrored.Rounded.KeyboardArrowRight, 0f, 1f, 0f, Alignment.CenterEnd),
    Down("down", "Down", Key.DOWN, Icons.Rounded.KeyboardArrowDown, 90f, 0f, 1f, Alignment.BottomCenter),
    Left("left", "Left", Key.LEFT, Icons.AutoMirrored.Rounded.KeyboardArrowLeft, 180f, -1f, 0f, Alignment.CenterStart),
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DPad(controller: RemoteController, size: Dp) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val glow = remember { Animatable(0f) }
    var lastDir by remember { mutableStateOf(Dir.Up) }
    val okSize = size * 0.38f
    val zone = size * 0.32f
    val glowSpec = MaterialTheme.motionScheme.slowEffectsSpec<Float>()

    Box(Modifier.size(size)) {
        Canvas(Modifier.fillMaxSize()) {
            val r = this.size.minDimension / 2
            drawCircle(cs.surfaceContainerHigh)
            if (glow.value > 0f) {
                // A soft band of colour on the side being pressed.
                val inner = okSize.toPx() / 2 + 6.dp.toPx()
                val w = r - inner
                drawArc(
                    color = cs.secondaryContainer.copy(alpha = glow.value),
                    startAngle = lastDir.angle - 40f, sweepAngle = 80f, useCenter = false,
                    topLeft = Offset(w / 2, w / 2), size = Size(this.size.width - w, this.size.height - w),
                    style = Stroke(w, cap = StrokeCap.Round),
                )
            }
        }
        Dir.entries.forEach { d ->
            val src = remember { MutableInteractionSource() }
            val pressed by src.collectIsPressedAsState()
            PressBridge(
                src,
                onDown = {
                    controller.keyDown(d.key)
                    lastDir = d
                    scope.launch { glow.snapTo(1f) }
                },
                onUp = {
                    controller.keyUp()
                    scope.launch { glow.animateTo(0f, glowSpec) }
                },
            )
            val push by animateDpAsState(if (pressed) 6.dp else 0.dp, MaterialTheme.motionScheme.fastSpatialSpec(), label = "chev")
            val tint by animateColorAsState(if (pressed) cs.onSecondaryContainer else cs.onSurfaceVariant, MaterialTheme.motionScheme.fastEffectsSpec(), label = "chev-c")
            Box(
                Modifier.align(d.align).size(zone)
                    .clip(CircleShape)
                    .clickable(interactionSource = src, indication = ripple(bounded = true), role = Role.Button, onClick = {})
                    .semantics { contentDescription = d.label }
                    .testTag("dpad_${d.tag}"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(d.icon, null, tint = tint, modifier = Modifier.size(32.dp).offset(x = push * d.dx, y = push * d.dy))
            }
        }
        OkButton(controller, okSize, Modifier.align(Alignment.Center))
    }
}

/** OK: a clean circle that morphs into a soft 9-sided "cookie" while held. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OkButton(controller: RemoteController, size: Dp, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided) }
    val progress by animateFloatAsState(if (pressed) 1f else 0f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "ok-morph")
    val scale by animateFloatAsState(if (pressed) 0.94f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "ok-scale")
    PressBridge(src, onDown = { controller.keyDown(Key.ENTER) }, onUp = { controller.keyUp() })
    val shape = MorphShape(morph, progress, rotation = progress * 20f)
    Box(
        modifier.size(size)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape)
            .background(cs.primary)
            .clickable(interactionSource = src, indication = ripple(color = cs.onPrimary), role = Role.Button, onClick = {})
            .semantics { contentDescription = "OK" }
            .testTag("dpad_ok"),
        contentAlignment = Alignment.Center,
    ) {
        Text("OK", style = MaterialTheme.typography.titleLargeEmphasized, color = cs.onPrimary)
    }
}

// ---------------------------------------------------------------- back · home · menu

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NavRow(controller: RemoteController) {
    val lead = ButtonGroupDefaults.connectedLeadingButtonShapes()
    val mid = ButtonGroupDefaults.connectedMiddleButtonShapes()
    val trail = ButtonGroupDefaults.connectedTrailingButtonShapes()
    ButtonGroup(
        overflowIndicator = { },
        modifier = Modifier.fillMaxWidth().height(56.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        item {
            HoldTonalButton(
                "btn_back", "Back. Hold for Escape", Icons.AutoMirrored.Rounded.ArrowBack, ButtonShapes(lead.shape, lead.pressedShape),
                onTap = { controller.tapKey(Key.LEFT, Mod.ALT) }, onLong = { controller.tapKey(Key.ESC) },
            )
        }
        item {
            HoldTonalButton(
                "btn_home", "Show desktop. Hold for Start", Icons.Rounded.Home, ButtonShapes(mid.shape, mid.pressedShape),
                onTap = { controller.tapKey(Key.D, Mod.GUI) }, onLong = { controller.tapModifier(Mod.GUI) },
            )
        }
        item {
            HoldTonalButton(
                "btn_menu", "Menu", Icons.Rounded.Menu, ButtonShapes(trail.shape, trail.pressedShape),
                onTap = { controller.tapKey(Key.APPLICATION) }, onLong = null,
            )
        }
    }
}

/** A connected tonal button with tap / hold actions (hold = long press). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ButtonGroupScope.HoldTonalButton(
    tag: String, label: String, icon: ImageVector, shapes: ButtonShapes,
    onTap: () -> Unit, onLong: (() -> Unit)?,
) {
    val src = remember { MutableInteractionSource() }
    PressBridge(src, onTap = onTap, onLongPress = onLong)
    FilledTonalButton(
        onClick = { },
        shapes = shapes,
        interactionSource = src,
        modifier = Modifier.weight(1f).height(56.dp).animateWidth(src).semantics { contentDescription = label }.testTag(tag),
    ) { Icon(icon, null) }
}

// ---------------------------------------------------------------- media

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MediaRow(controller: RemoteController, pcPlaying: Boolean?) {
    var localPlaying by remember { mutableStateOf(false) }
    val playing = pcPlaying ?: localPlaying
    val prev = remember { MutableInteractionSource() }
    val play = remember { MutableInteractionSource() }
    val next = remember { MutableInteractionSource() }
    ButtonGroup(
        overflowIndicator = { },
        modifier = Modifier.fillMaxWidth().height(72.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item {
            FilledTonalIconButton(
                onClick = { controller.tapConsumer(Consumer.PREVIOUS) }, shapes = IconButtonDefaults.shapes(), interactionSource = prev,
                modifier = Modifier.size(IconButtonDefaults.mediumContainerSize(IconButtonWidthOption.Wide)).animateWidth(prev).testTag("btn_prev"),
            ) { Icon(Icons.Rounded.SkipPrevious, "Previous track") }
        }
        item {
            // Square while paused, round while playing (Expressive toggle shape morph).
            FilledIconToggleButton(
                checked = playing,
                onCheckedChange = { controller.tapConsumer(Consumer.PLAY_PAUSE); localPlaying = !playing },
                shapes = IconButtonDefaults.toggleableShapes(),
                // Always filled: only the shape changes between paused and playing.
                colors = IconButtonDefaults.filledIconToggleButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
                    checkedContainerColor = MaterialTheme.colorScheme.primary, checkedContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                interactionSource = play,
                modifier = Modifier.size(IconButtonDefaults.largeContainerSize(IconButtonWidthOption.Wide)).animateWidth(play).testTag("btn_play"),
            ) {
                AnimatedContent(
                    targetState = playing,
                    transitionSpec = { (scaleIn(initialScale = 0.6f) + fadeIn()).togetherWith(scaleOut(targetScale = 0.6f) + fadeOut()) },
                    label = "pp",
                ) { on -> Icon(if (on) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play or pause", Modifier.size(IconButtonDefaults.largeIconSize)) }
            }
        }
        item {
            FilledTonalIconButton(
                onClick = { controller.tapConsumer(Consumer.NEXT) }, shapes = IconButtonDefaults.shapes(), interactionSource = next,
                modifier = Modifier.size(IconButtonDefaults.mediumContainerSize(IconButtonWidthOption.Wide)).animateWidth(next).testTag("btn_next"),
            ) { Icon(Icons.Rounded.SkipNext, "Next track") }
        }
    }
}

// ---------------------------------------------------------------- volume

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun VolumeRow(controller: RemoteController, live: PcLive) {
    val cs = MaterialTheme.colorScheme
    val down = remember { MutableInteractionSource() }
    val up = remember { MutableInteractionSource() }
    PressBridge(down, onDown = { controller.tapConsumer(Consumer.VOLUME_DOWN) }, repeat = true)
    PressBridge(up, onDown = { controller.tapConsumer(Consumer.VOLUME_UP) }, repeat = true)
    var dragging by remember { mutableStateOf<Float?>(null) }
    val level = live.volume
    val shown = dragging?.let { (it * 100).toInt() } ?: level
    val icon = when {
        live.muted -> Icons.AutoMirrored.Rounded.VolumeOff
        shown == null -> Icons.AutoMirrored.Rounded.VolumeUp
        shown == 0 -> Icons.AutoMirrored.Rounded.VolumeMute
        shown < 50 -> Icons.AutoMirrored.Rounded.VolumeDown
        else -> Icons.AutoMirrored.Rounded.VolumeUp
    }

    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalIconButton(
            onClick = { }, shapes = IconButtonDefaults.shapes(), interactionSource = down,
            modifier = Modifier.size(56.dp).testTag("btn_vol_down"),
        ) { Icon(Icons.Rounded.Remove, "Volume down") }
        Surface(shape = CircleShape, color = cs.surfaceContainerHigh, modifier = Modifier.weight(1f).height(56.dp)) {
            Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = if (live.muted) cs.error else cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                if (level != null && live.onSetVolume != null) {
                    Slider(
                        value = dragging ?: (level / 100f),
                        onValueChange = { v -> dragging = v; live.onSetVolume.invoke((v * 100).toInt()) },
                        onValueChangeFinished = { dragging = null },
                        modifier = Modifier.weight(1f).testTag("vol_track"),
                    )
                    Spacer(Modifier.width(8.dp))
                } else {
                    Text("Volume", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant, modifier = Modifier.weight(1f))
                }
                Text(
                    when { live.muted -> "Muted"; shown == null -> ""; else -> shown.toString() },
                    style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFeatureSettings = "tnum"),
                    modifier = Modifier.width(44.dp).testTag("vol_label"),
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                )
            }
        }
        FilledTonalIconButton(
            onClick = { }, shapes = IconButtonDefaults.shapes(), interactionSource = up,
            modifier = Modifier.size(56.dp).testTag("btn_vol_up"),
        ) { Icon(Icons.Rounded.Add, "Volume up") }
    }
}

// ---------------------------------------------------------------- typing

@Composable
private fun TypeDialog(onSend: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var pressEnter by remember { mutableStateOf(true) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val send = {
        if (text.isNotEmpty()) onSend(text + if (pressEnter) "\n" else "")
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Type on your PC") },
        text = {
            Column {
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    placeholder = { Text("Search, URL, message…") },
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("type_field"),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = pressEnter, onCheckedChange = { pressEnter = it })
                    Text("Press Enter after", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(onClick = send, modifier = Modifier.testTag("type_send")) { Text("Send") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
