# Couchpad

Couchpad turns an Android phone into a remote, trackpad and keyboard for a Windows PC.

It has two parts:

| Part | What it is | Where |
|---|---|---|
| **Phone app** | Android app (Kotlin, Jetpack Compose, Material 3 Expressive) | [`app/`](app) |
| **PC app** | Small Windows tray app called *Couchpad agent* (`CouchpadAgent.exe`) | [`agent/`](agent) |

The phone can reach the PC two ways, and you can use either or both:

- **Bluetooth.** The phone acts as a Bluetooth keyboard, mouse and media remote. Nothing has to be installed on the PC, and it works everywhere, including the Windows sign-in screen.
- **Wi-Fi + PC app.** The phone talks to `CouchpadAgent.exe` over your local network. This adds reliable lock, sleep, restart and shut down, the real volume level, what's playing (with album art), typing in any language, and the PC's screen size.

## Download

Ready-to-use builds are in [`dist/`](dist) and on the [Releases](../../releases) page:

| File | For |
|---|---|
| `CouchpadAgent.exe` | Windows 10 or 11 (64-bit). No installer, no extra runtime. |
| `Couchpad.apk` | Android 9 or newer. Debug-signed build for sideloading. |

## Features

- D-pad and OK (arrow keys and Enter; hold to auto-repeat)
- Back (Alt+Left; hold for Esc), Home (show desktop; hold for Start), Menu (context-menu key)
- Play/pause, next, previous, volume up/down, mute
- Exact volume slider and now-playing card with album art (PC app)
- Trackpad: drag to move, tap to click, two-finger tap to right-click, two-finger scroll, scroll strip, left/right buttons you can hold to drag
- Voice typing (the phone's speech recognizer) and a text box that types on the PC
- Power menu: lock, sleep, restart, hold-to-shut-down, and Wake-on-LAN
- Material 3 Expressive design with five accent colours, light and dark

## Setup

### 1. Install the phone app

1. Copy `dist/Couchpad.apk` to the phone and open it. Allow installing from this source when Android asks.
2. Open Couchpad and allow **Nearby devices** (Bluetooth) and notifications.

### 2. Set up the PC app (Wi-Fi)

1. Download `CouchpadAgent.exe` and put it somewhere permanent, for example `C:\Program Files\Couchpad\` or your Documents folder.
2. Double-click it.
   - If Windows shows **"Windows protected your PC"**, click **More info → Run anyway**. Windows shows this for apps it hasn't seen before.
   - If **Windows Firewall** asks, allow it on the network your phone uses. Without this the phone can't reach the PC.
3. A **Pair your phone** window shows a 6-digit code. There's no other window: the app lives in the system tray (a teal circle near the clock; it may be under the **^** arrow).
4. On the phone, tap the PC name at the top, choose your PC under **On your Wi-Fi**, and enter the code.

To start it automatically, right-click the tray icon and tick **Start with Windows**.

The phone and PC must be on the same network. The PC app listens on TCP port 48520 and answers discovery on UDP port 48521.

### 3. Pair over Bluetooth (optional)

1. On the phone, tap the PC name, then **Make phone visible to pair**.
2. On the PC, open **Settings → Bluetooth & devices → Add device → Bluetooth**, pick the phone, and confirm the code on both screens.

If keys come out wrong or the power keys do nothing, Windows has an old copy of the phone's layout from an earlier pairing. Remove the phone in **Settings → Bluetooth & devices**, then pair again. Removing and re-pairing from the phone side isn't enough.

### Choosing Wi-Fi or Bluetooth

In the PC sheet, **Send input over** has three options:

- **Auto:** Wi-Fi when the PC app is connected, otherwise Bluetooth.
- **Wi-Fi:** types in any language; can't reach the Windows sign-in screen or windows running as administrator.
- **Bluetooth:** works everywhere; types US-keyboard characters.

## Tray menu

| Item | Does |
|---|---|
| Pairing code | Shows the code again |
| Pair a new phone… | Opens the pairing window |
| Forget paired phones | Makes a new code; every phone must pair again |
| Start with Windows | Starts quietly at sign-in |
| Quit | Stops the PC app |

Settings and the log are in `%APPDATA%\Couchpad\` (`agent.json`, `agent.log`).

## Troubleshooting

| Problem | Try |
|---|---|
| Phone can't find the PC | Check both are on the same Wi-Fi, and that Windows Firewall allows *couchpadagent* on that network. |
| "Wrong pairing code" | Read the code from the tray icon again. After 5 wrong tries, pairing is locked for a minute. |
| Nothing happens in an admin window | Windows blocks input from normal apps there. Use Bluetooth, or run the PC app as administrator. |
| Keys wrong over Bluetooth | Remove the phone on the PC and pair again (see above). |
| Wake-on-LAN doesn't wake the PC | It's reliable over Ethernet and only works on some PCs over Wi-Fi. Enable it in the BIOS and the network adapter settings. |
| Voice says no recognizer | Install or enable Google voice typing on the phone. |

## Security

The PC app can type and click, so it only accepts phones that know its pairing code. A phone proves it knows the code with an HMAC-SHA256 of a random challenge, so the code itself never crosses the network. Five wrong attempts lock pairing for a minute. **Forget paired phones** changes the code.

Traffic after pairing isn't encrypted, so use it on networks you trust.

## Building from source

### Phone app

Requires JDK 17 and the Android SDK (platform 37; the build downloads it if missing).

```bash
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest    # unit tests
```

### PC app

Builds with the C# compiler that ships with Windows (.NET Framework 4.8). No SDK needed.

```powershell
powershell -ExecutionPolicy Bypass -File agent\build.ps1                 # agent\bin\CouchpadAgent.exe
python agent\test_agent.py                                              # protocol tests
```

Command-line options: `--dry-run` (log power actions instead of doing them), `--port <n>`, `--code <123456>` (this run only), `--no-tray`, `--console`, `--quiet`, `--loopback`.

## Tests

| Suite | Runs | Command |
|---|---|---|
| Unit tests | JVM: HID descriptor, report encoding, typing, pointer maths, agent protocol | `./gradlew testDebugUnitTest` |
| Agent tests | The real `CouchpadAgent.exe` on test ports, in dry-run mode | `python agent/test_agent.py` |
| UI smoke test | Presses every control on a phone; blocks all output so no PC is touched | `adb shell am instrument -w -e class com.couchpad.remote.UiSmokeTest com.couchpad.remote.test/androidx.test.runner.AndroidJUnitRunner` |
| End to end | Phone UI → Bluetooth or Wi-Fi → Windows, checked against what Windows actually receives | `e2e\run-e2e.ps1 -Mode wifi` or `-Mode bluetooth` |

The end-to-end test takes over the PC for about a minute: a test window grabs focus, it shows the desktop twice, moves the volume and restores it, and toggles play/pause. Keep the phone unlocked and on USB debugging.

## How it works

```
Phone app ──Bluetooth HID──────────────────────▶ Windows (built-in keyboard/mouse drivers)
    │
    └──Wi-Fi: JSON lines over TCP 48520──▶ CouchpadAgent.exe ──▶ SendInput, Core Audio,
              (discovery on UDP 48521)                           media sessions, shutdown API
```

- The phone builds standard HID reports (keyboard, mouse, consumer control, system control). Over Bluetooth they go straight to Windows; over Wi-Fi the same bytes go to the PC app, which replays them with `SendInput`.
- The PC app pushes volume, mute and now-playing state to the phone and answers pings for the latency shown in the header.

## Project layout

```
app/                 Android app
  src/main/java/com/couchpad/remote/
    hid/             HID descriptor, report encoding, RemoteController
    bt/              Bluetooth HID device (HidPeripheral)
    wifi/            PC app link: protocol, client, discovery, Wake-on-LAN
    ui/              Compose UI (Material 3 Expressive)
    voice/           Speech-to-text
  src/test/          Unit tests
  src/androidTest/   UI smoke test and end-to-end tests
agent/               Windows PC app (C#, .NET Framework 4.8)
  src/               Server, input, audio, media, power, tray UI
  build.ps1          Build script
  test_agent.py      Protocol tests
e2e/                 End-to-end harness (records what Windows receives)
dist/                Release builds (exe and apk)
```

## Credits

Roboto Flex font by The Roboto Flex Project Authors, under the SIL Open Font License 1.1 (see [`app/src/main/assets/fonts/OFL.txt`](app/src/main/assets/fonts/OFL.txt)).
