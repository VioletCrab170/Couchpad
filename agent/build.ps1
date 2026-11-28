# Builds CouchpadAgent.exe with the C# compiler that ships with Windows (.NET Framework 4.8).
# No SDK or packages needed.
#   build.ps1                 -> agent\bin\CouchpadAgent.exe
#   build.ps1 -Out some.exe   -> somewhere else (e.g. while the installed agent is running and locks bin\)
param([string] $Out = (Join-Path $PSScriptRoot 'bin\CouchpadAgent.exe'))
$ErrorActionPreference = 'Stop'
$csc = "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
$gac = "$env:WINDIR\Microsoft.NET\assembly\GAC_MSIL"
$meta = "$env:WINDIR\System32\WinMetadata"
New-Item -ItemType Directory -Force (Split-Path $Out) | Out-Null
$refs = @(
    "$meta\Windows.Media.winmd", "$meta\Windows.Foundation.winmd", "$meta\Windows.Storage.winmd",
    (Get-ChildItem "$gac\System.Runtime\*\System.Runtime.dll").FullName,
    'System.Web.Extensions.dll', 'System.Windows.Forms.dll', 'System.Drawing.dll', 'System.Core.dll'
) | ForEach-Object { "/r:$_" }
$src = Get-ChildItem (Join-Path $PSScriptRoot 'src\*.cs') | ForEach-Object { $_.FullName }
& $csc /nologo /target:winexe /platform:anycpu /optimize+ "/out:$Out" @refs @src
if ($LASTEXITCODE -ne 0) { throw "Agent build failed (is $Out running?)" }
Write-Host "Built $Out"
