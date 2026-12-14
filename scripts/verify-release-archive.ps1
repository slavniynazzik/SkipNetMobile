<#
.SYNOPSIS
    Verify a locally archived SkipNetMobile release.

.DESCRIPTION
    Checks SHA256SUMS.txt, the APK signature (when apksigner is available),
    the git bundle and the source zip. Also confirms that no secret material
    leaked into the archive.

.PARAMETER Version
    Release version, with or without the leading "v".
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$Version,
    [string]$OutDir
)

$ErrorActionPreference = 'Stop'

function Write-Step([string]$Message) {
    Write-Host "==> $Message"
}

function Get-Sha256([string]$Path) {
    return (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
}

$repoRoot = Split-Path -Parent $PSScriptRoot
if (-not $OutDir) {
    $OutDir = Join-Path $repoRoot 'release'
}

$version = $Version.Trim()
if ($version.StartsWith('v') -or $version.StartsWith('V')) {
    $version = $version.Substring(1)
}
$tag = "v$version"
$target = Join-Path $OutDir $tag
if (-not (Test-Path -LiteralPath $target)) {
    throw "Archive not found: $target"
}

Write-Step "Verifying $target"

$failures = New-Object System.Collections.Generic.List[string]

# --- Checksums -------------------------------------------------------------
$sumFile = Join-Path $target 'SHA256SUMS.txt'
if (-not (Test-Path -LiteralPath $sumFile)) {
    throw "Missing SHA256SUMS.txt in $target"
}
foreach ($line in Get-Content -LiteralPath $sumFile -Encoding ASCII) {
    if (-not $line.Trim()) { continue }
    if ($line -notmatch '^([0-9a-fA-F]{64})\s\s(.+)$') {
        $failures.Add("Malformed checksum line: $line")
        continue
    }
    $expected = $Matches[1].ToLowerInvariant()
    $rel = $Matches[2]
    $path = Join-Path $target ($rel -replace '/', '\')
    if (-not (Test-Path -LiteralPath $path)) {
        $failures.Add("Missing file: $rel")
        continue
    }
    $actual = Get-Sha256 $path
    if ($actual -ne $expected) {
        $failures.Add("Checksum mismatch: $rel")
    }
}
Write-Step "Checksums checked"

# --- Secret scan -----------------------------------------------------------
$forbidden = Get-ChildItem -LiteralPath $target -Recurse -File | Where-Object {
    $_.Name -match '(?i)(\.jks$|\.keystore$|keystore\.properties$|^\.env$|\.pfx$|\.p12$)'
}
if ($forbidden) {
    $failures.Add("Secret-like files present: $($forbidden.Name -join ', ')")
}

# --- APK signature ---------------------------------------------------------
$apk = Join-Path $target "SkipNetMobile-$version.apk"
if (-not (Test-Path -LiteralPath $apk)) {
    $failures.Add("Missing APK: SkipNetMobile-$version.apk")
}
else {
    $sdkRoot = $env:ANDROID_HOME
    if (-not $sdkRoot) { $sdkRoot = $env:ANDROID_SDK_ROOT }
    if (-not $sdkRoot) { $sdkRoot = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
    $apksigner = Get-ChildItem -Path (Join-Path $sdkRoot 'build-tools') -Recurse `
        -Filter 'apksigner.bat' -ErrorAction SilentlyContinue |
        Sort-Object FullName -Descending | Select-Object -First 1
    if ($apksigner) {
        & $apksigner.FullName verify --print-certs $apk | Out-Host
        if ($LASTEXITCODE -ne 0) { $failures.Add('APK signature verification failed') }
    }
    else {
        Write-Warning 'apksigner not found; skipping APK signature verification'
    }
}

# --- Git bundle ------------------------------------------------------------
$bundle = Join-Path $target "SkipNetMobile-v$version.bundle"
if (-not (Test-Path -LiteralPath $bundle)) {
    $failures.Add("Missing bundle: SkipNetMobile-v$version.bundle")
}
else {
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'SilentlyContinue'
    & git -C $repoRoot bundle verify $bundle 2>&1 | Out-Null
    $bundleExit = $LASTEXITCODE
    $ErrorActionPreference = $previous
    if ($bundleExit -ne 0) { $failures.Add('git bundle verify failed') }
    else { Write-Step 'Git bundle verified' }
}

# --- Manifest --------------------------------------------------------------
$manifestPath = Join-Path $target 'manifest.json'
$manifest = $null
if (Test-Path -LiteralPath $manifestPath) {
    $manifest = Get-Content -LiteralPath $manifestPath -Raw -Encoding UTF8 | ConvertFrom-Json
}
else {
    $failures.Add('Missing manifest.json')
}

# --- Source zip ------------------------------------------------------------
$source = Join-Path $target "source-$tag.zip"
if (-not (Test-Path -LiteralPath $source)) {
    $failures.Add("Missing source archive: source-$tag.zip")
}
else {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    try {
        $zip = [System.IO.Compression.ZipFile]::OpenRead($source)
        try {
            $names = @($zip.Entries | ForEach-Object { $_.FullName })
        }
        finally {
            $zip.Dispose()
        }
        $required = @('app/build.gradle.kts')
        $previousEap = $ErrorActionPreference
        $ErrorActionPreference = 'SilentlyContinue'
        & git -C $repoRoot cat-file -e "${tag}:app/src/main/cpp/Android.mk" 2>&1 | Out-Null
        $hasNative = ($LASTEXITCODE -eq 0)
        $ErrorActionPreference = $previousEap
        if ($hasNative) { $required += 'app/src/main/cpp/Android.mk' }
        if ($manifest -and @($manifest.submodules | Where-Object { $_ }).Count -gt 0) {
            $required += @(
                'third_party/byedpi/src/main.c',
                'third_party/byedpi/LICENSE',
                'third_party/hev-socks5-tunnel/src/hev-main.c',
                'third_party/hev-socks5-tunnel/third-part/hev-task-system/Makefile'
            )
        }
        foreach ($entry in $required) {
            if (-not ($names | Where-Object { $_ -like "*/$entry" })) {
                $failures.Add("Source zip is missing $entry")
            }
        }
        Write-Step 'Source zip verified'
    }
    catch {
        $failures.Add("Source zip is corrupt: $($_.Exception.Message)")
    }
}

# --- Submodule pins --------------------------------------------------------
if ($manifest) {
    $current = @{}
    foreach ($line in (& git -C $repoRoot submodule status --recursive 2>$null)) {
        if ($line -match '^\s*([0-9a-f]{40})\s+(\S+)') {
            $current[$Matches[2] -replace '\\', '/'] = $Matches[1]
        }
    }
    foreach ($sub in @($manifest.submodules)) {
        if (-not $sub) { continue }
        if (-not $current.ContainsKey($sub.path)) {
            $failures.Add("Submodule not present in checkout: $($sub.path)")
        }
        elseif ($current[$sub.path] -ne $sub.commit) {
            $failures.Add("Submodule pin mismatch: $($sub.path)")
        }
    }
    Write-Step 'Submodule pins checked'
}

if ($failures.Count -gt 0) {
    Write-Host ''
    $failures | ForEach-Object { Write-Host "FAIL: $_" -ForegroundColor Red }
    exit 1
}

Write-Step 'All checks passed'
