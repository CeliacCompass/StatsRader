param([switch]$SkipJava)
# Builds the StatsRader desktop app (Rust/Tauri) with the in-game Java part embedded:
#   1. Java in-game part: build and full test suite (tools\build.ps1), unless -SkipJava
#   2. Embed its four jars into the Rust app
#   3. Rust tests, then the release EXE
#   4. publish\StatsRader-Portable.exe (+ versioned copy and SHA-256)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
. (Join-Path $PSScriptRoot 'paths.ps1')
$version = '0.4.0-beta.1'
$cargoBin = Join-Path $env:USERPROFILE '.cargo\bin'
if (!(Test-Path -LiteralPath (Join-Path $cargoBin 'cargo.exe'))) { throw 'Rust fehlt. Einmalig installieren: winget install Rustlang.Rustup' }
$env:Path = "$cargoBin;$env:Path"

if (!$SkipJava) { & (Join-Path $PSScriptRoot 'build.ps1') -Candidate }
$release = Get-BedwarsAppRoot $projectRoot
$payload = Join-Path $projectRoot 'desktop\src-tauri\payload'
New-Item -ItemType Directory -Path $payload -Force | Out-Null
foreach ($jar in @('agent.jar','bridge.jar','core.jar','screens.jar')) {
    Copy-Item -LiteralPath (Join-Path $release "dist\$jar") -Destination (Join-Path $payload $jar) -Force
}
Write-Output "In-game part from $(Split-Path $release -Leaf) embedded."

Push-Location (Join-Path $projectRoot 'desktop\src-tauri')
try {
    & cargo test --quiet
    if ($LASTEXITCODE -ne 0) { throw 'Rust tests failed' }
} finally { Pop-Location }

Push-Location (Join-Path $projectRoot 'desktop')
try {
    if (!(Test-Path -LiteralPath 'node_modules\@tauri-apps\cli')) { & npm ci --no-fund --no-audit; if ($LASTEXITCODE -ne 0) { throw 'npm ci failed' } }
    & npx tauri build --no-bundle
    if ($LASTEXITCODE -ne 0) { throw 'Tauri build failed' }
} finally { Pop-Location }

$exe = Join-Path $projectRoot 'desktop\src-tauri\target\release\statsrader.exe'
$publish = Join-Path $projectRoot 'publish'
New-Item -ItemType Directory -Path $publish -Force | Out-Null
$versioned = Join-Path $publish "StatsRader-$version-win-x64.exe"
Copy-Item -LiteralPath $exe -Destination $versioned -Force
# Same name as before: links, a pinned taskbar icon and the Start menu shortcut keep working.
$share = Join-Path $publish 'StatsRader-Portable.exe'
Copy-Item -LiteralPath $exe -Destination $share -Force
$sha = (Get-FileHash -LiteralPath $share -Algorithm SHA256).Hash.ToLowerInvariant()
($sha + '  StatsRader-Portable.exe') | Set-Content -LiteralPath ($share + '.sha256') -Encoding ascii
($sha + '  ' + (Split-Path $versioned -Leaf)) | Set-Content -LiteralPath ($versioned + '.sha256') -Encoding ascii
$versioned | Set-Content -LiteralPath (Join-Path $publish 'latest.txt') -Encoding utf8
Write-Output "PASS: StatsRader $version"
Write-Output "Portable file: $share"
Write-Output "Size MiB: $([Math]::Round((Get-Item -LiteralPath $share).Length / 1MB, 1))"
Write-Output "SHA256: $sha"
