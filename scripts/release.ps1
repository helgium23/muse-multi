<#
.SYNOPSIS
Build, sign and publish a Muse Multi release to GitHub Releases.

.DESCRIPTION
One-command release pipeline:
  1. Bumps versionCode/versionName in app/build.gradle.kts
  2. Runs the JVM test suites and builds the signed release APK (R8)
  3. Signs update.json with the Ed25519 update key in kunci/
  4. Verifies the APK signature and the signed manifest
  5. Commits + pushes the version bump and creates GitHub Release v<VersionName>
     with assets app-release.apk and update.json

Installed apps read the manifest from:
  https://github.com/<owner>/<repo>/releases/latest/download/update.json
so every release MUST contain both assets and be marked as Latest (not draft/prerelease).

.PREREQUISITES
  - Clean git working tree, gh CLI authenticated with push access to the repo
  - kunci/keystore.properties + kunci/muse-multi-release.jks (APK signing)
  - kunci/muse-update-private.key + kunci/muse-update-public.key (update signing)
  - JDK 21 (JAVA_HOME or C:\Users\helgi\.jdks\jbr-21.0.11)

.EXAMPLE
  .\scripts\release.ps1 -VersionName 1.1.0 -Changelog "Fitur baru A", "Perbaikan B" -Notes "Catatan rilis"

.EXAMPLE
  .\scripts\release.ps1 -VersionName 2.0.0 -MinSupported 2 -Changelog "Wajib update" -DryRun
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$VersionName,
    [int]$VersionCode = 0,
    [int]$MinSupported = 1,
    [switch]$Mandatory,
    [string[]]$Changelog = @(),
    [string]$Notes = "",
    [switch]$SkipTests,
    [switch]$DryRun
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
Set-Location $Root

function Fail([string]$Message) {
    Write-Host ""
    Write-Host "ERROR: $Message" -ForegroundColor Red
    exit 1
}

function Step([string]$Message) {
    Write-Host ""
    Write-Host "==> $Message" -ForegroundColor Cyan
}

function Invoke-Native {
    param([string]$Exe, [string[]]$ArgList)
    # Windows PowerShell 5.1 turns native stderr (e.g. harmless git CRLF warnings,
    # gh progress) into terminating errors when $ErrorActionPreference is Stop.
    # Run native tools with Continue and decide success solely from the exit code.
    $prev = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        & $Exe @ArgList
        $exitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prev
    }
    if ($exitCode -ne 0) {
        throw "Command failed (exit $exitCode): $Exe $($ArgList -join ' ')"
    }
}

# --- basic validations ---------------------------------------------------------
if ($VersionName.Length -gt 24 -or $VersionName -notmatch '^[0-9A-Za-z][0-9A-Za-z._-]*$') {
    Fail "VersionName must be 1..24 chars of letters, digits, dot, underscore or dash"
}
if ($MinSupported -lt 1) { Fail "MinSupported must be >= 1" }

# --- JAVA_HOME (JDK 21) ----------------------------------------------------------
if (-not $env:JAVA_HOME -or -not (Test-Path (Join-Path $env:JAVA_HOME "bin\java.exe"))) {
    $candidates = @("C:\Users\helgi\.jdks\jbr-21.0.11")
    $jdkRoot = Join-Path $env:USERPROFILE ".jdks"
    if (Test-Path $jdkRoot) {
        $candidates += Get-ChildItem $jdkRoot -Directory | Where-Object { $_.Name -match '21' } | ForEach-Object { $_.FullName }
    }
    $jdk = $candidates | Where-Object { Test-Path (Join-Path $_ "bin\java.exe") } | Select-Object -First 1
    if (-not $jdk) { Fail "JDK 21 not found. Set JAVA_HOME first." }
    $env:JAVA_HOME = $jdk
}
$javaExe = Join-Path $env:JAVA_HOME "bin\java.exe"
$env:Path = (Join-Path $env:JAVA_HOME "bin") + ";" + $env:Path
Write-Host "JAVA_HOME = $env:JAVA_HOME"

# --- required files -------------------------------------------------------------
$GradleFile = Join-Path $Root "app\build.gradle.kts"
$KeyDir = Join-Path $Root "kunci"
$UpdatePrivateKey = Join-Path $KeyDir "muse-update-private.key"
$UpdatePublicKey = Join-Path $KeyDir "muse-update-public.key"
$required = @(
    $GradleFile,
    (Join-Path $KeyDir "keystore.properties"),
    (Join-Path $KeyDir "muse-multi-release.jks"),
    $UpdatePrivateKey,
    $UpdatePublicKey
)
foreach ($f in $required) {
    if (-not (Test-Path $f)) { Fail "Missing required file: $f" }
}

# --- repository slug --------------------------------------------------------------
$repoSlug = $null
$prevEap = $ErrorActionPreference
$ErrorActionPreference = "Continue"
$repoSlug = (& gh repo view --json nameWithOwner --jq .nameWithOwner 2>$null | Select-Object -First 1)
$ErrorActionPreference = $prevEap
if (-not $repoSlug) {
    $remoteUrl = (& git remote get-url origin 2>$null | Select-Object -First 1)
    if ($remoteUrl -match 'github\.com[:/]([^/]+)/([^/.]+?)(\.git)?$') { $repoSlug = "$($Matches[1])/$($Matches[2])" }
}
if (-not $repoSlug) { Fail "Cannot determine GitHub repo (run from the repo clone or check gh auth)" }
$repoSlug = $repoSlug.Trim()

# --- clean tree / branch / duplicate tag checks ------------------------------------
$branch = $null
if (-not $DryRun) {
    $dirty = @(git status --porcelain)
    if ($LASTEXITCODE -ne 0) { Fail "git status failed" }
    if ($dirty.Count -gt 0) {
        $dirty | ForEach-Object { Write-Host "  $_" }
        Fail "Working tree is not clean. Commit or stash changes first (or use -DryRun)."
    }
    $branch = (& git rev-parse --abbrev-ref HEAD).Trim()
    if ($LASTEXITCODE -ne 0 -or -not $branch -or $branch -eq "HEAD") { Fail "Detached HEAD is not supported" }
    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    $existingTag = @(& git ls-remote --tags origin "refs/tags/v$VersionName" 2>$null)
    $existingRelease = @(& gh release view "v$VersionName" --repo $repoSlug --json tagName 2>$null)
    $relExit = $LASTEXITCODE
    $ErrorActionPreference = $prevEap
    if ($existingTag.Count -gt 0 -and $existingTag[0]) { Fail "Tag v$VersionName already exists on origin" }
    if ($relExit -eq 0) { Fail "Release v$VersionName already exists on GitHub" }
}

# --- compute new version -----------------------------------------------------------
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
$content = [System.IO.File]::ReadAllText($GradleFile, [System.Text.Encoding]::UTF8)
$vcMatch = [regex]::Match($content, '(?m)^(\s*versionCode\s*=\s*)(\d+)(\s*)$')
$vnMatch = [regex]::Match($content, '(?m)^(\s*versionName\s*=\s*")([^"]+)(")')
if (-not $vcMatch.Success -or -not $vnMatch.Success) { Fail "Could not find versionCode/versionName in app/build.gradle.kts" }
$currentVc = [int]$vcMatch.Groups[2].Value
$currentVn = $vnMatch.Groups[2].Value
if ($VersionCode -eq 0) { $VersionCode = $currentVc + 1 }
if ($VersionCode -le $currentVc) { Fail "VersionCode $VersionCode must be greater than current $currentVc" }
if ($VersionCode -gt 2100000000) { Fail "VersionCode is too large" }
if ($MinSupported -gt $VersionCode) { Fail "MinSupported ($MinSupported) cannot exceed VersionCode ($VersionCode)" }
if ($MinSupported -lt 1) { Fail "MinSupported must be >= 1" }
if ($Changelog.Count -gt 20) { Fail "At most 20 changelog items are allowed" }
foreach ($item in $Changelog) {
    if ($item.Length -gt 200) { Fail "Changelog item exceeds 200 characters: $item" }
}
if ($Changelog.Count -eq 0) { $Changelog = @("Pembaruan versi $VersionName") }

$newContent = $content.Replace($vcMatch.Value, $vcMatch.Groups[1].Value + $VersionCode + $vcMatch.Groups[3].Value)
$newContent = $newContent.Replace($vnMatch.Value, $vnMatch.Groups[1].Value + $VersionName + $vnMatch.Groups[3].Value)
if ($newContent -eq $content -and $VersionName -eq $currentVn -and $VersionCode -eq $currentVc) {
    Fail "Nothing to change"
}

$tag = "v$VersionName"
$apkUrl = "https://github.com/$repoSlug/releases/download/$tag/app-release.apk"
$manifestUrl = "https://github.com/$repoSlug/releases/latest/download/update.json"
$distDir = Join-Path $Root "dist"
$archiveDir = Join-Path $distDir $tag
$distApk = Join-Path $distDir "app-release.apk"
$distManifest = Join-Path $distDir "update.json"
$notesFile = Join-Path $distDir "RELEASE_NOTES-$tag.md"
$builtApk = Join-Path $Root "app\build\outputs\apk\release\app-release.apk"
$publishClasspath = Join-Path $Root "tools\publish\build\install\publish\lib\*"
$mainClass = "id.musemulti.publish.MainKt"

Write-Host ""
Write-Host "Repo        : https://github.com/$repoSlug"
Write-Host "Version     : $currentVn ($currentVc) -> $VersionName ($VersionCode)"
Write-Host "MinSupported: $MinSupported   Mandatory: $([bool]$Mandatory)   Tests: $(if ($SkipTests) { 'skipped' } else { 'run' })"
Write-Host "APK URL     : $apkUrl"
Write-Host "Manifest URL: $manifestUrl"
Write-Host "Changelog   : $($Changelog -join ' | ')"

if ($DryRun) {
    Write-Host ""
    Write-Host "DryRun: no files were changed and nothing was published."
    exit 0
}

# --- write version bump and run the pipeline ---------------------------------------
[System.IO.File]::WriteAllText($GradleFile, $newContent, $utf8NoBom)
$committed = $false
try {
    if (-not $SkipTests) {
        Step "Running tests (:app:testDebugUnitTest :tools:publish:test)"
        & (Join-Path $Root "gradlew.bat") :app:testDebugUnitTest :tools:publish:test --console=plain
        if ($LASTEXITCODE -ne 0) { throw "Tests failed" }
    }

    Step "Building signed release APK and publish CLI"
    & (Join-Path $Root "gradlew.bat") :app:assembleRelease :tools:publish:installDist --console=plain
    if ($LASTEXITCODE -ne 0) { throw "Release build failed" }
    if (-not (Test-Path $builtApk)) { throw "Built APK not found: $builtApk" }
    if (-not (Test-Path (Join-Path $Root "tools\publish\build\install\publish\lib\publish.jar"))) { throw "publish CLI was not installed" }

    Step "Verifying APK signature"
    $sdk = $env:ANDROID_HOME
    if (-not $sdk) { $sdk = $env:ANDROID_SDK_ROOT }
    if (-not $sdk) {
        $lp = Join-Path $Root "local.properties"
        if (Test-Path $lp) {
            $line = Get-Content $lp | Where-Object { $_ -match '^sdk\.dir=' } | Select-Object -First 1
            if ($line) { $sdk = $line.Substring(8).Replace('\:', ':').Replace('\\', '\') }
        }
    }
    if (-not $sdk) { $sdk = "C:\Users\helgi\AppData\Local\Android\Sdk" }
    $apksigner = $null
    $btRoot = Join-Path $sdk "build-tools"
    if (Test-Path $btRoot) {
        $bt = Get-ChildItem $btRoot -Directory | Sort-Object { try { [version]$_.Name } catch { [version]"0.0" } } -Descending |
            Where-Object { Test-Path (Join-Path $_.FullName "apksigner.bat") } | Select-Object -First 1
        if ($bt) { $apksigner = Join-Path $bt.FullName "apksigner.bat" }
    }
    if ($apksigner) {
        & $apksigner verify --verbose $builtApk
        if ($LASTEXITCODE -ne 0) { throw "APK is not signed correctly" }
        $certs = & $apksigner verify --print-certs $builtApk
        if ($LASTEXITCODE -ne 0) { throw "Cannot read APK certificate" }
        $certs | Where-Object { $_ -match 'certificate DN|certificate SHA-256' } | ForEach-Object { Write-Host "  $_" }
    } else {
        Write-Host "  WARN: apksigner not found, skipping signature check" -ForegroundColor Yellow
    }

    Step "Signing update manifest"
    New-Item -ItemType Directory -Force -Path $archiveDir | Out-Null
    Copy-Item $builtApk $distApk -Force
    $signArgs = @(
        "-cp", $publishClasspath, $mainClass, "sign",
        "--apk", $distApk,
        "--version-code", "$VersionCode",
        "--version-name", $VersionName,
        "--apk-url", $apkUrl,
        "--min-supported", "$MinSupported"
    )
    if ($Mandatory) { $signArgs += "--mandatory" }
    foreach ($item in $Changelog) { $signArgs += @("--changelog", $item) }
    $signArgs += @("--key", $UpdatePrivateKey, "--out", $distManifest)
    Invoke-Native $javaExe $signArgs

    Step "Verifying update manifest"
    Invoke-Native $javaExe @("-cp", $publishClasspath, $mainClass, "verify", "--manifest", $distManifest, "--apk", $distApk, "--pub", $UpdatePublicKey)

    Copy-Item $distApk (Join-Path $archiveDir "app-release.apk") -Force
    Copy-Item $distManifest (Join-Path $archiveDir "update.json") -Force

    Step "Committing and pushing version bump"
    Invoke-Native git @("add", "app/build.gradle.kts")
    Invoke-Native git @("commit", "-m", "Release $tag (versionCode $VersionCode)")
    $committed = $true
    Invoke-Native git @("push", "origin", $branch)

    Step "Creating GitHub Release $tag"
    $notesText = "Muse Multi $tag (versionCode $VersionCode)`n`n"
    if ($Notes) { $notesText += $Notes.Trim() + "`n`n" }
    $notesText += ($Changelog | ForEach-Object { "- $_" }) -join "`n"
    $notesText += "`n"
    [System.IO.File]::WriteAllText($notesFile, $notesText, $utf8NoBom)
    Copy-Item $notesFile (Join-Path $archiveDir "RELEASE_NOTES.md") -Force
    Invoke-Native gh @(
        "release", "create", $tag,
        $distApk, $distManifest,
        "--repo", $repoSlug,
        "--target", $branch,
        "--title", "Muse Multi $tag",
        "--notes-file", $notesFile,
        "--latest"
    )

    Write-Host ""
    Write-Host "Release published: https://github.com/$repoSlug/releases/tag/$tag" -ForegroundColor Green
    Write-Host "Manifest URL     : $manifestUrl"
    Write-Host "APK URL          : $apkUrl"
    Write-Host "Local archive    : $archiveDir"
    Write-Host ""
    Write-Host "Remember to back up kunci/ (keystore + update keys) offline." -ForegroundColor Yellow
} catch {
    if (-not $committed) {
        $ErrorActionPreference = "Continue"
        & git reset -q HEAD -- app/build.gradle.kts 2>$null | Out-Null
        & git checkout HEAD -- app/build.gradle.kts 2>$null | Out-Null
        $ErrorActionPreference = "Stop"
        Write-Host "Rolled back app/build.gradle.kts" -ForegroundColor Yellow
    }
    Fail $_.Exception.Message
}
