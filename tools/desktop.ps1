param([switch]$SkipJava, [string]$Notes = '')
# Builds the StatsRader desktop app (Rust/Tauri) with the in-game Java part embedded:
#   1. Java in-game part: build and full test suite (tools\build.ps1), unless -SkipJava
#   2. Embed its four jars into the Rust app
#   3. Rust tests, then the signed per-user installer
#   4. publish\: installer, its SHA-256 and latest.json for the in-app updater
# The updater signing key stays outside the project: %USERPROFILE%\.tauri\statsrader-updater.key
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
. (Join-Path $PSScriptRoot 'paths.ps1')
$cargoBin = Join-Path $env:USERPROFILE '.cargo\bin'
if (!(Test-Path -LiteralPath (Join-Path $cargoBin 'cargo.exe'))) { throw 'Rust fehlt. Einmalig installieren: winget install Rustlang.Rustup' }
$env:Path = "$cargoBin;$env:Path"
$signingKey = Join-Path $env:USERPROFILE '.tauri\statsrader-updater.key'
if (!(Test-Path -LiteralPath $signingKey)) { throw "Update-Signaturschluessel fehlt: $signingKey" }
$config = Get-Content -LiteralPath (Join-Path $projectRoot 'desktop\src-tauri\tauri.conf.json') -Raw | ConvertFrom-Json
$version = $config.version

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
    # Signing reads the key from the file; the key itself is never printed or copied.
    $env:TAURI_SIGNING_PRIVATE_KEY = $signingKey
    $env:TAURI_SIGNING_PRIVATE_KEY_PASSWORD = ''
    try { & npx tauri build } finally { Remove-Item Env:TAURI_SIGNING_PRIVATE_KEY, Env:TAURI_SIGNING_PRIVATE_KEY_PASSWORD -ErrorAction SilentlyContinue }
    if ($LASTEXITCODE -ne 0) { throw 'Tauri build failed' }
} finally { Pop-Location }

$nsis = Join-Path $projectRoot 'desktop\src-tauri\target\release\bundle\nsis'
$setupName = "StatsRader_${version}_x64-setup.exe"
$setup = Join-Path $nsis $setupName
if (!(Test-Path -LiteralPath $setup) -or !(Test-Path -LiteralPath "$setup.sig")) { throw "Signierter Installer fehlt: $setup" }
$publish = Join-Path $projectRoot 'publish'
New-Item -ItemType Directory -Path $publish -Force | Out-Null
Copy-Item -LiteralPath $setup -Destination (Join-Path $publish $setupName) -Force
$sha = (Get-FileHash -LiteralPath $setup -Algorithm SHA256).Hash.ToLowerInvariant()
($sha + '  ' + $setupName) | Set-Content -LiteralPath (Join-Path $publish "$setupName.sha256") -Encoding ascii

# Update manifest read by the app from the latest GitHub release.
$latest = [ordered]@{
    version = $version
    notes = $Notes
    pub_date = (Get-Date).ToUniversalTime().ToString('yyyy-MM-ddTHH:mm:ssZ')
    platforms = [ordered]@{
        'windows-x86_64' = [ordered]@{
            signature = (Get-Content -LiteralPath "$setup.sig" -Raw).Trim()
            url = "https://github.com/CeliacCompass/StatsRader/releases/download/v$version/$setupName"
        }
    }
}
[IO.File]::WriteAllText((Join-Path $publish 'latest.json'), ($latest | ConvertTo-Json -Depth 5), (New-Object Text.UTF8Encoding($false)))
# Never publish an installer that installed copies would reject: check it against the built-in public key.
Push-Location (Join-Path $projectRoot 'desktop\src-tauri')
try {
    & cargo test --quiet published_installer_matches_the_built_in_public_key -- --ignored
    if ($LASTEXITCODE -ne 0) { throw 'Installer-Signatur passt nicht zum oeffentlichen Schluessel der App' }
} finally { Pop-Location }
Write-Output "PASS: StatsRader $version"
Write-Output "Installer: $(Join-Path $publish $setupName)"
Write-Output "Size MiB: $([Math]::Round((Get-Item -LiteralPath $setup).Length / 1MB, 1))"
Write-Output "SHA256: $sha"
