package com.couchpad.remote.ui

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SettingsRemote
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.couchpad.remote.App
import com.couchpad.remote.Route
import com.couchpad.remote.bt.LinkState
import com.couchpad.remote.hid.Key
import com.couchpad.remote.hid.Mod
import com.couchpad.remote.hid.SystemKey
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import com.couchpad.remote.ui.theme.LocalPalette
import com.couchpad.remote.wifi.AgentLink
import com.couchpad.remote.wifi.PcInfo
import kotlinx.coroutines.launch

private val Emph = CubicBezierEasing(0.2f, 0f, 0f, 1f)

@Composable
fun CouchpadApp(app: App, onRequestPermissions: () -> Unit) {
    val p = LocalPalette.current
    val bt by app.peripheral.state.collectAsStateWithLifecycle()
    val agentLink by app.agent.link.collectAsStateWithLifecycle()
    val pc by app.agent.state.collectAsStateWithLifecycle()
    val art by app.agent.art.collectAsStateWithLifecycle()
    val path by app.router.path.collectAsStateWithLifecycle()
    val hue by app.hue.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showHosts by remember { mutableStateOf(false) }
    var showPower by remember { mutableStateOf(false) }
    var pairing by remember { mutableStateOf<PcInfo?>(null) }
    var found by remember { mutableStateOf<List<PcInfo>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val notify: (String) -> Unit = { msg -> scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(msg) } }
    val makeVisible = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    val agentOn = agentLink as? AgentLink.Connected
    val btOn = bt as? LinkState.Connected
    val needsCode = agentLink as? AgentLink.NeedsCode

    val header = PcHeader(
        name = agentOn?.info?.name ?: btOn?.host?.name
            ?: (agentLink as? AgentLink.Connecting)?.pc?.name ?: (agentLink as? AgentLink.Offline)?.pc?.name
            ?: (bt as? LinkState.Connecting)?.host?.name ?: "No PC connected",
        status = when {
            agentOn != null -> agentOn.latencyMs?.let { "Connected · $it ms" } ?: "Connected"
            btOn != null -> "Connected · Bluetooth"
            agentLink is AgentLink.Connecting || bt is LinkState.Connecting -> "Connecting…"
            agentLink is AgentLink.Offline -> "PC app offline · retrying"
            needsCode != null -> "Enter the pairing code"
            bt is LinkState.NeedsPermission -> "Needs Bluetooth permission"
            bt is LinkState.BluetoothOff -> "Bluetooth is off"
            else -> "Tap to connect"
        },
        connected = agentOn != null || btOn != null,
    )
    val live = PcLive(
        volume = if (agentOn != null) pc?.volume?.takeIf { it >= 0 } else null,
        muted = agentOn != null && pc?.muted == true,
        media = if (agentOn != null) pc?.media else null,
        art = art,
        emptyHint = when {
            agentOn != null -> "Nothing is playing on the PC"
            agentLink is AgentLink.Offline -> "PC app offline"
            else -> "Install the PC app to see what's playing"
        },
        onSetVolume = if (agentOn != null) { lv -> app.agent.setVolume(lv) } else null,
        onMute = if (agentOn != null) { { app.agent.setMute(pc?.muted != true) } } else null,
    )
    val padChip = when {
        agentOn != null && agentOn.info.screenW > 0 -> "${agentOn.info.screenW}×${agentOn.info.screenH} · ${agentOn.info.hz} Hz"
        app.router.route() == Route.Bluetooth -> "Bluetooth mouse"
        else -> "Not connected"
    }

    fun search() {
        if (searching) return
        scope.launch { searching = true; found = app.agent.discover(); searching = false }
    }

    fun pickWifi(target: PcInfo) {
        val code = app.agent.savedCode(target.id)
        if (code != null) app.agent.connect(target, code) else pairing = target
    }

    fun power(action: String) {
        if (action == "wake") {
            scope.launch { notify(if (app.agent.wake()) "Sent Wake-on-LAN" else "Couldn't send Wake-on-LAN") }
            return
        }
        if (agentOn != null) {
            app.agent.power(action)
            notify(when (action) { "lock" -> "Locking"; "sleep" -> "Putting the PC to sleep"; "restart" -> "Restarting"; else -> "Shutting down" } + (if (agentOn.info.dryRun) " (test mode)" else ""))
            return
        }
        when (action) {
            "lock" -> controller(app).tapKey(Key.L, Mod.GUI)
            "sleep" -> controller(app).tapSystem(SystemKey.SLEEP)
            "shutdown" -> controller(app).tapSystem(SystemKey.POWER_DOWN)
        }
        notify("Sent over Bluetooth")
    }

    // A Material surface, so every text/icon gets the theme's on-surface colour by default.
    androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).statusBarsPadding()) {
                // Shared-axis slide using the Expressive motion scheme.
                val slide = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
                val fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
                val fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                AnimatedContent(
                    targetState = tab,
                    transitionSpec = {
                        val dir = if (targetState > initialState) 1 else -1
                        (slideInHorizontally(slide) { dir * it / 8 } + fadeIn(fadeInSpec))
                            .togetherWith(slideOutHorizontally(slide) { -dir * it / 8 } + fadeOut(fadeOutSpec))
                    },
                    label = "tabs",
                ) { t ->
                    if (t == 0) RemoteScreen(
                        controller = app.controller, header = header, live = live,
                        onHostClick = { showHosts = true },
                        onPowerClick = { showPower = true },
                        notify = notify,
                    ) else TrackpadScreen(controller = app.controller, chip = padChip)
                }
            }
            NavBar(tab) { tab = it }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 84.dp, start = 16.dp, end = 16.dp)) { data ->
            Snackbar(data, shape = RoundedCornerShape(16.dp))
        }
    } }

    if (showHosts) {
        HostSheet(
            s = HostSheetState(
                wifiPcs = (found + listOfNotNull(agentOn?.pc ?: app.agent.savedPc())).distinctBy { it.id },
                searching = searching,
                connectedWifiId = agentOn?.pc?.id,
                connectingWifiId = (agentLink as? AgentLink.Connecting)?.pc?.id,
                btHosts = remember(bt) { app.peripheral.pairedHosts() },
                connectedBt = btOn?.host?.address,
                inputPath = path,
                hue = hue,
            ),
            onSearch = ::search,
            onPickWifi = ::pickWifi,
            onPickBt = { app.peripheral.connect(it.address) },
            onMakeVisible = {
                makeVisible.launch(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 180))
            },
            onInputPath = app.router::setPath,
            onHue = app::setHue,
            onDismiss = { showHosts = false },
        )
    }
    if (showPower) {
        PowerSheet(
            pcName = header.name.takeIf { it != "No PC connected" } ?: "Your PC",
            caps = PowerCaps(viaAgent = agentOn != null, canWake = app.agent.knownMac != null, pcAwake = header.connected),
            onAction = ::power,
            onDismiss = { showPower = false },
        )
    }
    val askCode = pairing ?: needsCode?.pc
    if (askCode != null) {
        CodeDialog(
            pcName = askCode.name,
            error = needsCode?.reason,
            onSubmit = { code -> app.agent.connect(askCode, code); pairing = null },
            onDismiss = { pairing = null; if (needsCode != null) app.agent.forget() },
        )
    }
}

private fun controller(app: App) = app.controller

// ---------------------------------------------------------------- navigation

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NavBar(selected: Int, onSelect: (Int) -> Unit) {
    ShortNavigationBar {
        ShortNavigationBarItem(
            selected = selected == 0, onClick = { onSelect(0) },
            icon = { Icon(if (selected == 0) Icons.Rounded.SettingsRemote else Icons.Outlined.SettingsRemote, null) },
            label = { Text("Remote") },
            modifier = Modifier.testTag("tab_remote"),
        )
        ShortNavigationBarItem(
            selected = selected == 1, onClick = { onSelect(1) },
            icon = { Icon(if (selected == 1) Icons.Rounded.TouchApp else Icons.Outlined.TouchApp, null) },
            label = { Text("Trackpad") },
            modifier = Modifier.testTag("tab_trackpad"),
        )
    }
}
