# Couchpad end-to-end test: phone UI -> (Bluetooth | Wi-Fi agent) -> Windows.
#
#   powershell -ExecutionPolicy Bypass -File e2e\run-e2e.ps1 -Mode wifi        [-SkipBuild]
#   powershell -ExecutionPolicy Bypass -File e2e\run-e2e.ps1 -Mode bluetooth   [-SkipBuild]
#
# Needs the phone on USB (adb). Wi-Fi mode needs phone and PC on the same network;
# Bluetooth mode needs the phone paired with this PC.
#
# While it runs, a "Couchpad E2E target" window takes focus and keeps the mouse inside
# it. It briefly shows the desktop (Win+D) twice, nudges the volume, mutes/unmutes and
# presses play/pause twice. Power actions go to a test agent that only logs them.
param(
    [ValidateSet('wifi', 'bluetooth')] [string] $Mode = 'wifi',
    [switch] $SkipBuild,
    [switch] $VerifyOnly
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$out = Join-Path $PSScriptRoot "out\$Mode"
$log = Join-Path $out 'events.jsonl'
$stop = Join-Path $out 'stop.flag'
$agentLog = Join-Path $out 'agent.log'
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
$agentExe = Join-Path $PSScriptRoot 'out\CouchpadAgent-test.exe'  # own copy: the installed agent locks agent\bin
$testPort = 48530
$testCode = '135790'
New-Item -ItemType Directory -Force $out | Out-Null

function PcAddressFor($phoneIp) {
    $prefix = ($phoneIp -split '\.')[0..2] -join '.'
    (Get-NetIPAddress -AddressFamily IPv4 | Where-Object { $_.IPAddress -like "$prefix.*" } | Select-Object -First 1).IPAddress
}

if (-not $VerifyOnly) {
    if (-not $SkipBuild) {
        Push-Location $root
        & .\gradlew.bat assembleDebug assembleDebugAndroidTest --console=plain -q
        if ($LASTEXITCODE -ne 0) { throw 'App build failed' }
        Pop-Location
        & powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $root 'agent\build.ps1') -Out $agentExe | Out-Null
    }
    Write-Host 'Installing on phone...'
    & $adb install -r "$root\app\build\outputs\apk\debug\app-debug.apk" | Out-Null
    & $adb install -r -t "$root\app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk" | Out-Null

    # The UI test needs the phone awake and unlocked; HyperOS freezes apps behind the lock screen.
    $t0 = Get-Date
    while ($true) {
        $st = (& $adb shell "dumpsys power | grep mWakefulness=; dumpsys window | grep isKeyguardShowing") -join ' '
        if ($st -match 'mWakefulness=Awake' -and $st -match 'isKeyguardShowing=false') { break }
        if (((Get-Date) - $t0).TotalSeconds -gt 90) { throw 'Phone stayed locked. Unlock it and run again.' }
        Write-Host 'Waiting for you to unlock the phone...'
        Start-Sleep -Seconds 3
    }

    $agent = $null
    $extra = @()
    if ($Mode -eq 'wifi') {
        $phoneIp = ((& $adb shell "ip -4 addr show wlan0") -join ' ') -replace '.*inet ([0-9.]+)/.*', '$1'
        $pcIp = PcAddressFor $phoneIp
        if (-not $pcIp) { throw "Phone ($phoneIp) and PC aren't on the same network" }
        Write-Host "Starting test agent on ${pcIp}:$testPort (dry run)..."
        $agent = Start-Process $agentExe -PassThru -ArgumentList '--no-tray', '--dry-run', '--console', '--port', $testPort, '--code', $testCode `
            -RedirectStandardOutput $agentLog -WindowStyle Hidden
        Start-Sleep -Milliseconds 800
        $extra = @('-e', 'pcHost', $pcIp, '-e', 'pcPort', "$testPort", '-e', 'pcCode', $testCode)
    }

    Remove-Item $stop, $log -ErrorAction SilentlyContinue
    Write-Host 'Starting PC recorder...'
    $harness = Start-Process powershell -PassThru -ArgumentList @(
        '-STA', '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', "`"$PSScriptRoot\harness.ps1`"",
        '-Log', "`"$log`"", '-StopFile', "`"$stop`"", '-TimeoutSec', '300')
    $t0 = Get-Date
    while (-not ((Test-Path $log) -and (Select-String -Path $log -Pattern '"ready"' -Quiet))) {
        if ($harness.HasExited) { throw 'Recorder exited early' }
        if (((Get-Date) - $t0).TotalSeconds -gt 30) { throw 'Recorder did not start' }
        Start-Sleep -Milliseconds 200
    }

    $class = if ($Mode -eq 'wifi') { 'com.couchpad.remote.CouchpadWifiE2ETest' } else { 'com.couchpad.remote.CouchpadE2ETest' }
    Write-Host "Running phone test ($class)..."
    & $adb logcat -c
    $inst = & $adb shell am instrument -w -r -e class $class @extra com.couchpad.remote.test/androidx.test.runner.AndroidJUnitRunner 2>&1 | Out-String
    Start-Sleep -Seconds 2
    New-Item -ItemType File $stop -Force | Out-Null
    $harness.WaitForExit(15000) | Out-Null
    if ($agent) { Stop-Process -Id $agent.Id -ErrorAction SilentlyContinue }
    $inst | Set-Content (Join-Path $out 'instrument.txt')
    & $adb logcat -d -s CouchpadE2E:* Couchpad:* CouchpadAgent:* TestRunner:* | Set-Content (Join-Path $out 'logcat.txt')
    $phoneOk = $inst -match 'OK \(1 test\)'
    if (-not $phoneOk) {
        Write-Host '--- phone test output ---'
        Write-Host (($inst.Trim() -split "`n" | Where-Object { $_.Trim() } | Select-Object -Last 30) -join "`n")
    }
}

# ------------------------------------------------------------------ verify
$events = Get-Content $log | ForEach-Object { $_ | ConvertFrom-Json }
$isSource = if ($Mode -eq 'wifi') { { param($e) $e.dev -eq '(injected)' } } else { { param($e) $e.dev -match '00001124' } }
$fromPhone = @($events | Where-Object { $_.kind -in 'key', 'mouse', 'hid' -and (& $isSource $_) })
$other = @($events | Where-Object { $_.kind -in 'key', 'mouse' -and -not (& $isSource $_) })
$results = New-Object System.Collections.ArrayList
function Check($name, $ok, $detail) { [void]$results.Add([pscustomobject]@{ Check = $name; Result = $(if ($ok) { 'PASS' } else { 'FAIL' }); Detail = $detail }) }

# Keyboard presses in order (auto-repeat ignored; left/right modifier variants folded together).
$norm = @{ 0xA0 = 0x10; 0xA1 = 0x10; 0xA2 = 0x11; 0xA3 = 0x11; 0xA4 = 0x12; 0xA5 = 0x12; 0x5C = 0x5B }
$downs = New-Object System.Collections.ArrayList
$held = @{}
foreach ($e in $fromPhone | Where-Object kind -eq 'key') {
    $vk = [int]$e.vk; if ($norm.ContainsKey($vk)) { $vk = $norm[$vk] }
    if ($e.up) { $held.Remove($vk) } elseif (-not $held.ContainsKey($vk)) { $held[$vk] = 1; [void]$downs.Add($vk) }
}
$vkName = @{ 0x26 = 'Up'; 0x28 = 'Down'; 0x25 = 'Left'; 0x27 = 'Right'; 0x0D = 'Enter'; 0x12 = 'Alt'; 0x5D = 'Menu'; 0x10 = 'Shift'; 0x5B = 'Win'; 0x44 = 'D'; 0x1B = 'Esc'
    0x48 = 'H'; 0x49 = 'I'; 0x20 = 'Space'; 0x34 = '4'; 0x32 = '2'; 0x31 = '1'; 0xB3 = 'Play'; 0xB0 = 'Next'; 0xB1 = 'Prev'; 0xAF = 'Vol+'; 0xAE = 'Vol-'; 0xAD = 'Mute'; 0xE7 = 'Char' }
$names = { param($list) (@($list) | Where-Object { $null -ne $_ } | ForEach-Object { if ($vkName.ContainsKey($_)) { $vkName[$_] } else { '0x{0:X2}' -f $_ } }) -join ' ' }

$nav = 0x26, 0x28, 0x25, 0x27, 0x0D, 0x12, 0x25, 0x5D
$homeKeys = 0x5B, 0x44, 0x5B, 0x44, 0x1B
if ($Mode -eq 'wifi') {
    $media = 0xB3, 0xB3, 0xB0, 0xB1, 0xAF, 0xAE   # media + volume keys arrive as Windows media keys
    $typing = @(0xE7) * 9                          # "HÃ©llo 42!" typed as Unicode characters
    $expect = $nav + $media + $typing + $homeKeys
} else {
    $typing = 0x10, 0x48, 0x49, 0x20, 0x34, 0x32, 0x10, 0x31
    $expect = $nav + $typing + $homeKeys
}
Check 'D-pad, OK, Back (Alt+Left), Menu' ((($downs | Select-Object -First 8) -join ',') -eq ($nav -join ',')) (& $names ($downs | Select-Object -First 8))
Check 'Home (Win+D twice), Back long-press (Esc)' ((($downs | Select-Object -Last 5) -join ',') -eq ($homeKeys -join ',')) (& $names ($downs | Select-Object -Last 5))
Check 'Whole key sequence, in order' (($downs -join ',') -eq ($expect -join ',')) (& $names $downs)
Check 'No keys left held down' ($held.Count -eq 0) $(if ($held.Count) { 'held: ' + (& $names @($held.Keys)) } else { 'all released' })

$typed = -join ($events | Where-Object kind -eq 'char' | ForEach-Object { [char][int]$_.code } | Where-Object { [int]$_ -ge 32 })
$want = if ($Mode -eq 'wifi') { "H$([char]0xE9)llo 42!" } else { 'Hi 42!' }   # 0xE9 = Ã©
Check "Typed text arrives as `"$want`"" ($typed.Contains($want)) "window received: `"$typed`""

if ($Mode -eq 'bluetooth') {
    $usages = @($fromPhone | Where-Object { $_.kind -eq 'hid' -and $_.bytes.StartsWith('03') } | ForEach-Object { [Convert]::ToInt32($_.bytes.Substring(4, 2) + $_.bytes.Substring(2, 2), 16) } | Where-Object { $_ -ne 0 })
    Check 'Media + volume keys (consumer reports), in order' (($usages -join ',') -eq ((0xCD, 0xCD, 0xB5, 0xB6, 0xE9, 0xEA, 0xE2, 0xE2) -join ',')) (($usages | ForEach-Object { '0x{0:X}' -f $_ }) -join ' ')
}

$vol = @($events | Where-Object kind -eq 'volume')
if ($vol.Count -gt 0) {
    $levels = @($vol | ForEach-Object { [double]$_.level })
    $mutes = ($vol | ForEach-Object { "$($_.mute)".ToLower() }) -join ','
    $m = @($vol | ForEach-Object { [bool]$_.mute })
    $flips = 0; for ($i = 1; $i -lt $m.Count; $i++) { if ($m[$i] -ne $m[$i - 1]) { $flips++ } }
    Check 'Windows mute toggled, then back' ($flips -ge 2 -and $m[-1] -eq $m[0]) "mute states: $mutes"
    if ($Mode -eq 'wifi') {
        $hitQuarter = @($levels | Where-Object { $_ -ge 0.225 -and $_ -le 0.275 }).Count -gt 0
        Check 'Tapping the volume bar set Windows to ~25%' $hitQuarter (($levels | ForEach-Object { '{0:P0}' -f $_ }) -join ' -> ')
        Check 'Volume restored afterwards' ([math]::Abs($levels[-1] - $levels[0]) -lt 0.011) ('{0:P0} -> {1:P0}' -f $levels[0], $levels[-1])
    } else {
        Check 'Windows volume moved' ($levels.Count -ge 2) (($levels | ForEach-Object { '{0:P0}' -f $_ }) -join ' -> ')
    }
} else { Check 'Windows volume' $false 'no volume readings' }

$mouse = @($fromPhone | Where-Object kind -eq 'mouse')
$right = ($mouse | Where-Object { $_.dx -gt 0 } | Measure-Object dx -Sum).Sum
$left = ($mouse | Where-Object { $_.dx -lt 0 } | Measure-Object dx -Sum).Sum
Check 'Trackpad moves the pointer right and left' ($right -gt 20 -and $left -lt -20) "right +$right, left $left"
$bf = $mouse | ForEach-Object { [int]$_.buttons }
$ld = @($bf | Where-Object { $_ -band 0x1 }).Count; $lu = @($bf | Where-Object { $_ -band 0x2 }).Count
$rd = @($bf | Where-Object { $_ -band 0x4 }).Count; $ru = @($bf | Where-Object { $_ -band 0x8 }).Count
Check 'Left click (tap + button)' ($ld -ge 2 -and $lu -ge 2) "down $ld, up $lu"
Check 'Right click (two-finger tap + button)' ($rd -ge 2 -and $ru -ge 2) "down $rd, up $ru"
$wheel = @($mouse | Where-Object { [int]$_.buttons -band 0x400 } | ForEach-Object { [int]$_.data })
Check 'Two-finger scroll down, then up' (@($wheel | Where-Object { $_ -lt 0 }).Count -ge 1 -and @($wheel | Where-Object { $_ -gt 0 }).Count -ge 1) "wheel: $($wheel -join ' ')"

if ($Mode -eq 'wifi' -and (Test-Path $agentLog)) {
    $power = @(Select-String -Path $agentLog -Pattern 'power \(dry run\): (\w+)' | ForEach-Object { $_.Matches[0].Groups[1].Value })
    Check 'Power sheet: lock, sleep, restart, shut down reach the PC' (($power -join ',') -eq 'lock,sleep,restart,shutdown') ("agent received: " + ($power -join ', '))
}
if (-not $VerifyOnly) { Check 'Phone-side test (UI assertions, nothing refused)' $phoneOk "see e2e/out/$Mode/instrument.txt" }

$results | Format-Table -AutoSize -Wrap | Out-String -Width 170 | Write-Host
if ($other.Count -gt 0) { Write-Host "Ignored $($other.Count) input events from other devices (your own keyboard/mouse)." }
$failed = @($results | Where-Object Result -eq 'FAIL').Count
if ($failed -gt 0) { Write-Host "$failed of $($results.Count) checks failed." -ForegroundColor Red; exit 1 }
Write-Host "All $($results.Count) checks passed." -ForegroundColor Green


