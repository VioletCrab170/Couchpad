# Starts the PC-side recorder. Usage:
#   powershell -STA -File e2e\harness.ps1 -Log out\events.jsonl -StopFile out\stop.flag -TimeoutSec 240
param(
    [Parameter(Mandatory)] [string] $Log,
    [Parameter(Mandatory)] [string] $StopFile,
    [int] $TimeoutSec = 240,
    [switch] $NoClip
)
$ErrorActionPreference = 'Stop'
Add-Type -Path (Join-Path $PSScriptRoot 'Harness.cs') -ReferencedAssemblies System.Windows.Forms, System.Drawing
[CouchpadE2E.HarnessForm]::Run($Log, $StopFile, $TimeoutSec, -not $NoClip)
