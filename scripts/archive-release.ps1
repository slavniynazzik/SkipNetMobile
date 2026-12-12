<#
.SYNOPSIS
    Archive a SkipNetMobile release into the local release/ directory.

.DESCRIPTION
    Downloads (or copies) the signed APK, saves release notes, source archive,
    full git bundle and SHA-256 checksums. The archive is local-only and is
    ignored by git except for release/README.md.

.PARAMETER Version
    Release version, with or without the leading "v" (for example 1.1.0).

.PARAMETER Repo
    GitHub repository in owner/name form.

.PARAMETER OutDir
    Destination root. Defaults to <repo>/release.

.PARAMETER FromLocalApk
    Optional path to an already signed APK. When omitted the APK is downloaded
    from the matching GitHub release.

.PARAMETER ExpectedApkSha256
    Optional expected SHA-256 for the APK. The script fails when it differs.

.PARAMETER SkipGitHub
    Do not call the GitHub API for release notes; generate them from CHANGELOG.md.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$Version,
    [string]$Repo = 'slavniynazzik/SkipNetMobile',
    [string]$OutDir,
    [string]$FromLocalApk,
    [string]$ExpectedApkSha256,
    [switch]$SkipGitHub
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
if ($version -notmatch '^\d+\.\d+\.\d+([-.][0-9A-Za-z.-]+)?$') {
    throw "Invalid version '$Version'. Expected SemVer such as 1.1.0."
}
$tag = "v$version"
$apkName = "SkipNetMobile-$version.apk"

$commit = (git -C $repoRoot rev-parse "$tag^{commit}" 2>$null)
if (-not $commit) {
    throw "Tag '$tag' does not exist locally. Create and push the tag first."
}
$commit = $commit.Trim()

$target = Join-Path $OutDir $tag
New-Item -ItemType Directory -Force -Path $target | Out-Null
Write-Step "Archiving $tag ($commit) into $target"

# --- APK -------------------------------------------------------------------
$apkPath = Join-Path $target $apkName
if ($FromLocalApk) {
    if (-not (Test-Path -LiteralPath $FromLocalApk)) {
        throw "APK not found: $FromLocalApk"
    }
    Copy-Item -LiteralPath $FromLocalApk -Destination $apkPath -Force
    Write-Step "Copied APK from $FromLocalApk"
}
else {
    $url = "https://github.com/$Repo/releases/download/$tag/$apkName"
    Write-Step "Downloading $url"
    Invoke-WebRequest -Uri $url -OutFile $apkPath -UseBasicParsing -TimeoutSec 120
}

$apkSha = Get-Sha256 $apkPath
if ($ExpectedApkSha256) {
    $expected = $ExpectedApkSha256.Trim().ToLowerInvariant()
    if ($apkSha -ne $expected) {
        throw "APK SHA-256 mismatch. Expected $expected, got $apkSha."
    }
    Write-Step "APK SHA-256 matches the expected value"
}
Write-Step "APK SHA-256: $apkSha"

# --- Release notes ---------------------------------------------------------
$notesPath = Join-Path $target 'RELEASE_NOTES.md'
$notes = $null
if (-not $SkipGitHub) {
    try {
        $release = Invoke-RestMethod -Uri "https://api.github.com/repos/$Repo/releases/tags/$tag" `
            -Headers @{ 'User-Agent' = 'SkipNetMobile-archive'; 'Accept' = 'application/vnd.github+json' } `
            -TimeoutSec 30
        if ($release.body) { $notes = [string]$release.body }
    }
    catch {
        Write-Warning "Could not fetch GitHub release notes: $($_.Exception.Message)"
    }
}
if (-not $notes) {
    $changelog = Join-Path $repoRoot 'CHANGELOG.md'
    $notes = "# SkipNetMobile $version`n`nRelease notes were not available from GitHub. See CHANGELOG.md.`n"
    if (Test-Path -LiteralPath $changelog) {
        $lines = Get-Content -LiteralPath $changelog -Encoding UTF8
        $start = ($lines | Select-String -Pattern "^##\s*\[?$([regex]::Escape($version))\]?" | Select-Object -First 1).LineNumber
        if ($start) {
            $section = @()
            for ($i = $start; $i -lt $lines.Count; $i++) {
                if ($i -gt $start -and $lines[$i] -match '^##\s') { break }
                $section += $lines[$i]
            }
            $notes = ($section -join "`n").Trim() + "`n"
        }
    }
}
Set-Content -LiteralPath $notesPath -Value $notes -Encoding UTF8

# --- Project documents -----------------------------------------------------
foreach ($doc in @('CHANGELOG.md', 'LICENSE', 'NOTICE')) {
    $src = Join-Path $repoRoot $doc
    if (Test-Path -LiteralPath $src) {
        Copy-Item -LiteralPath $src -Destination (Join-Path $target $doc) -Force
    }
}

# --- Source archive and git bundle ----------------------------------------
$sourceName = "source-$tag.zip"
$sourcePath = Join-Path $target $sourceName
Write-Step "Creating $sourceName"
& git -C $repoRoot archive --format=zip --prefix="SkipNetMobile-$version/" --output="$sourcePath" $tag
if ($LASTEXITCODE -ne 0) { throw "git archive failed" }

$bundleName = "skipnetmobile-$version.bundle"
$bundlePath = Join-Path $target $bundleName
Write-Step "Creating $bundleName"
& git -C $repoRoot bundle create "$bundlePath" --all
if ($LASTEXITCODE -ne 0) { throw "git bundle failed" }

# --- Secret scan -----------------------------------------------------------
$forbidden = Get-ChildItem -LiteralPath $target -Recurse -File | Where-Object {
    $_.Name -match '(?i)(\.jks$|\.keystore$|keystore\.properties$|^\.env$|\.pfx$|\.p12$)'
}
if ($forbidden) {
    throw "Refusing to archive: secret-like files found: $($forbidden.Name -join ', ')"
}

# --- Manifest and checksums ------------------------------------------------
$files = Get-ChildItem -LiteralPath $target -Recurse -File |
    Where-Object { $_.Name -ne 'SHA256SUMS.txt' } |
    Sort-Object FullName

$manifest = [ordered]@{
    version    = $version
    tag        = $tag
    commit     = $commit
    repository = $Repo
    createdAt  = (Get-Date).ToUniversalTime().ToString('yyyy-MM-ddTHH:mm:ssZ')
    apk        = $apkName
    apkSha256  = $apkSha
    apkBytes   = (Get-Item -LiteralPath $apkPath).Length
    files      = @($files | ForEach-Object {
        [ordered]@{
            name   = $_.Name
            bytes  = $_.Length
            sha256 = (Get-Sha256 $_.FullName)
        }
    })
}
$manifestPath = Join-Path $target 'manifest.json'
$manifest | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath $manifestPath -Encoding UTF8

$sumLines = Get-ChildItem -LiteralPath $target -Recurse -File |
    Where-Object { $_.Name -ne 'SHA256SUMS.txt' } |
    Sort-Object FullName |
    ForEach-Object {
        $rel = $_.FullName.Substring($target.Length).TrimStart('\', '/') -replace '\\', '/'
        "$(Get-Sha256 $_.FullName)  $rel"
    }
Set-Content -LiteralPath (Join-Path $target 'SHA256SUMS.txt') -Value $sumLines -Encoding ASCII

$latestPath = Join-Path $OutDir 'LATEST.txt'
Set-Content -LiteralPath $latestPath -Value "$tag`n$commit`n$apkSha`n" -Encoding ASCII

Write-Step "Archive complete: $target"
Write-Host "APK:    $apkName ($apkSha)"
Write-Host "Commit: $commit"
