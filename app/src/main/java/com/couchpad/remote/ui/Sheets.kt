package com.couchpad.remote.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.couchpad.remote.InputPath
import com.couchpad.remote.bt.Host
import com.couchpad.remote.ui.theme.SeedHues
import com.couchpad.remote.wifi.PcInfo
import kotlinx.coroutines.launch

@Composable
private fun SheetTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.headlineSmallEmphasized, modifier = modifier.padding(start = 8.dp, bottom = 8.dp))
}

/** A rounded list row; [first]/[last] give a grouped list its larger outer corners. */
@Composable
private fun SheetRow(
    tag: String, icon: ImageVector, title: String, supporting: String?, first: Boolean, last: Boolean,
    selected: Boolean = false, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val big = 24.dp; val small = 6.dp
    ListItem(
        headlineContent = { Text(title, style = MaterialTheme.typography.titleSmall) },
        supportingContent = supporting?.let { { Text(it) } },
        leadingContent = {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(if (selected) cs.primary else cs.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = if (selected) cs.onPrimary else cs.onSecondaryContainer, modifier = Modifier.size(20.dp)) }
        },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = if (selected) cs.primaryContainer else cs.surfaceContainerHigh),
        modifier = Modifier
            .clip(RoundedCornerShape(if (first) big else small, if (first) big else small, if (last) big else small, if (last) big else small))
            .clickable(onClick = onClick)
            .testTag(tag),
    )
}

// ---------------------------------------------------------------- power

/** What the power sheet can do right now. */
data class PowerCaps(val viaAgent: Boolean, val canWake: Boolean, val pcAwake: Boolean)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PowerSheet(pcName: String, caps: PowerCaps, onAction: (String) -> Unit, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    fun closeThen(action: String) {
        onAction(action)
        scope.launch { state.hide() }.invokeOnCompletion { onDismiss() }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SheetTitle(pcName)
            if (!caps.pcAwake && caps.canWake) {
                SheetRow("opt_wake", Icons.Rounded.PowerSettingsNew, "Wake up", "Sends Wake-on-LAN", first = true, last = true) { closeThen("wake") }
            } else {
                SheetRow("opt_lock", Icons.Rounded.Lock, "Lock", null, first = true, last = false) { closeThen("lock") }
                SheetRow("opt_sleep", Icons.Rounded.Bedtime, "Sleep", if (caps.canWake) "Wake it from here later" else null, first = false, last = false) { closeThen("sleep") }
                SheetRow(
                    "opt_restart", Icons.Rounded.RestartAlt, "Restart", if (caps.viaAgent) null else "Needs the PC app",
                    first = false, last = true,
                ) { if (caps.viaAgent) closeThen("restart") }
                Spacer(Modifier.height(12.dp))
                HoldToShutDown { closeThen("shutdown") }
            }
            if (!caps.viaAgent) {
                Text(
                    "Install the Couchpad PC app for reliable sleep, restart and shut down. Over Bluetooth alone, Windows decides what the power keys do.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp, top = 12.dp),
                )
            }
        }
    }
}

/** A red button that fills while held; shuts down after 0.9 s. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HoldToShutDown(onConfirmed: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val progress = remember { Animatable(0f) }
    LaunchedEffect(pressed) {
        if (pressed) {
            progress.animateTo(1f, tween(900, easing = LinearEasing))
            onConfirmed()
        } else progress.animateTo(0f, tween(200))
    }
    Button(
        onClick = { },
        shapes = ButtonDefaults.shapes(),
        colors = ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError),
        interactionSource = src,
        modifier = Modifier.fillMaxWidth().height(64.dp)
            .drawBehind { drawRect(cs.onError.copy(alpha = 0.22f), size = size.copy(width = size.width * progress.value)) }
            .testTag("btn_shutdown"),
    ) {
        Icon(Icons.Rounded.PowerSettingsNew, null)
        Spacer(Modifier.width(10.dp))
        Text(if (pressed) "Keep holding…" else "Hold to shut down", style = MaterialTheme.typography.titleSmallEmphasized)
    }
}

// ---------------------------------------------------------------- your PC

data class HostSheetState(
    val wifiPcs: List<PcInfo>,
    val searching: Boolean,
    val connectedWifiId: String?,
    val connectingWifiId: String?,
    val btHosts: List<Host>,
    val connectedBt: String?,
    val inputPath: InputPath,
    val hue: Float,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HostSheet(
    s: HostSheetState,
    onSearch: () -> Unit,
    onPickWifi: (PcInfo) -> Unit,
    onPickBt: (Host) -> Unit,
    onMakeVisible: () -> Unit,
    onInputPath: (InputPath) -> Unit,
    onHue: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    LaunchedEffect(Unit) { onSearch() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            SheetTitle("Your PC")

            Section("On your Wi-Fi") {
                if (s.searching) LoadingIndicator(Modifier.size(28.dp))
                else IconButton(onClick = onSearch) { Icon(Icons.Rounded.Refresh, "Search again") }
            }
            if (s.wifiPcs.isEmpty() && !s.searching) Note("No PC found. Run the Couchpad PC app on your computer, on the same Wi-Fi.")
            s.wifiPcs.forEachIndexed { i, pc ->
                val state = when (pc.id) { s.connectedWifiId -> "Connected"; s.connectingWifiId -> "Connecting…"; else -> "Tap to connect" }
                SheetRow(
                    "wifi_${pc.id}", Icons.Rounded.Wifi, pc.name, state, first = i == 0, last = i == s.wifiPcs.lastIndex,
                    selected = pc.id == s.connectedWifiId,
                    trailing = if (pc.id == s.connectedWifiId) { { Icon(Icons.Rounded.CheckCircle, null, tint = cs.primary) } } else null,
                ) { onPickWifi(pc) }
            }

            Section("Bluetooth")
            val computers = s.btHosts.filter { it.isComputer }
            computers.forEachIndexed { i, h ->
                SheetRow(
                    "bt_${h.address}", Icons.Rounded.Bluetooth, h.name, if (h.address == s.connectedBt) "Connected" else "Tap to connect",
                    first = i == 0, last = i == computers.lastIndex, selected = h.address == s.connectedBt,
                    trailing = if (h.address == s.connectedBt) { { Icon(Icons.Rounded.CheckCircle, null, tint = cs.primary) } } else null,
                ) { onPickBt(h) }
            }
            Spacer(Modifier.height(8.dp))
            FilledTonalButton(onClick = onMakeVisible, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth().height(48.dp).testTag("make_visible")) {
                Icon(Icons.Rounded.Visibility, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Make phone visible to pair")
            }
            Note("Then on the PC: Settings › Bluetooth & devices › Add device. If keys come out wrong, remove the phone on the PC and pair again.")

            Section("Send input over")
            // Connected button group of toggle buttons (Material 3 Expressive).
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                val paths = InputPath.entries
                paths.forEachIndexed { i, p ->
                    ToggleButton(
                        checked = s.inputPath == p,
                        onCheckedChange = { onInputPath(p) },
                        shapes = when (i) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            paths.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                        modifier = Modifier.weight(1f).testTag("path_${p.label}"),
                    ) { Text(p.label) }
                }
            }
            Note(
                when (s.inputPath) {
                    InputPath.Auto -> "Wi-Fi when the PC app is connected, otherwise Bluetooth."
                    InputPath.WiFi -> "Types in any language. Doesn't reach the Windows sign-in screen."
                    InputPath.Bluetooth -> "Works everywhere, even the sign-in screen. Types US keyboard characters."
                },
            )

            Section("Accent colour")
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(start = 8.dp, top = 4.dp)) {
                SeedHues.forEach { (h, name) ->
                    val on = h == s.hue
                    val grow by animateFloatAsState(if (on) 1.15f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "seed")
                    val shape = if (on) MaterialShapes.Cookie9Sided.toShape() else CircleShape
                    Box(
                        Modifier.size(40.dp).graphicsLayer { scaleX = grow; scaleY = grow }
                            .clip(shape).background(Color.hsl(h, 0.55f, 0.45f))
                            .clickable { onHue(h) }.testTag("seed_$name"),
                    )
                }
            }
        }
    }
}

@Composable
private fun Section(text: String, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, top = 16.dp, bottom = 6.dp).height(32.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.labelLargeEmphasized, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
}

// ---------------------------------------------------------------- pairing code

@Composable
fun CodeDialog(pcName: String, error: String?, onSubmit: (String) -> Unit, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var code by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.clip(RoundedCornerShape(28.dp)).background(cs.surfaceContainerHigh).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Pair with $pcName", style = MaterialTheme.typography.headlineSmallEmphasized)
            Text("Enter the 6-digit code shown on the PC.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
            BasicTextField(
                value = code,
                onValueChange = { v -> code = v.filter(Char::isDigit).take(6); if (code.length == 6) onSubmit(code) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                singleLine = true,
                textStyle = TextStyle(color = Color.Transparent),
                modifier = Modifier.focusRequester(focus).testTag("code_field"),
                decorationBox = { inner ->
                    Box {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            repeat(6) { i ->
                                val filled = i < code.length
                                Box(
                                    Modifier.size(width = 40.dp, height = 52.dp).clip(RoundedCornerShape(14.dp))
                                        .background(if (filled) cs.primaryContainer else cs.surfaceContainerHighest)
                                        .border(2.dp, if (i == code.length) cs.primary else Color.Transparent, RoundedCornerShape(14.dp)),
                                    contentAlignment = Alignment.Center,
                                ) { Text(code.getOrNull(i)?.toString() ?: "", style = MaterialTheme.typography.headlineSmallEmphasized, color = cs.onPrimaryContainer) }
                                if (i == 2) Spacer(Modifier.width(4.dp))
                            }
                        }
                        Box(Modifier.size(1.dp)) { inner() }
                    }
                },
            )
            if (error != null) Text(error, style = MaterialTheme.typography.bodyMedium, color = cs.error, textAlign = TextAlign.Center)
            Text("Find the code in the Couchpad icon in the PC's taskbar tray.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

