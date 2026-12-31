# Checks every pinned Maven artifact against the OSV advisory database.
# The artifact names come from fetch-libs.ps1, so a new pin without a coordinate here
# fails the check instead of being skipped. Exits 1 when an advisory is found.
#
# Usage:
#   ./check-advisories.ps1

param(
    [string]$ProjectDir = $PSScriptRoot
)

$ErrorActionPreference = "Stop"
$root = (Resolve-Path $ProjectDir).Path
$libsText = Get-Content (Join-Path $root "fetch-libs.ps1") -Raw
$pins = @{}
foreach ($m in [regex]::Matches($libsText, '"([A-Za-z0-9._-]+\.(?:jar|aar))"\s*=\s*"([0-9a-fA-F]{64})"')) {
    $pins[$m.Groups[1].Value] = $m.Groups[2].Value
}
if ($pins.Count -lt 20) {
    throw "Could not read the pins table from fetch-libs.ps1"
}

# artifact file -> Maven coordinate and version. AndroidX artifacts use Google's Maven,
# which OSV indexes under the same Maven ecosystem names.
$coordinates = @{
    "annotation-jvm-1.11.0.jar" = "androidx.annotation:annotation-jvm@1.11.0"
    "collection-jvm-1.7.0.jar" = "androidx.collection:collection-jvm@1.7.0"
    "core-1.20.0.aar" = "androidx.core:core@1.20.0"
    "exifinterface-1.4.2.aar" = "androidx.exifinterface:exifinterface@1.4.2"
    "media3-common-1.11.1.aar" = "androidx.media3:media3-common@1.11.1"
    "media3-container-1.11.1.aar" = "androidx.media3:media3-container@1.11.1"
    "media3-database-1.11.1.aar" = "androidx.media3:media3-database@1.11.1"
    "media3-datasource-1.11.1.aar" = "androidx.media3:media3-datasource@1.11.1"
    "media3-decoder-1.11.1.aar" = "androidx.media3:media3-decoder@1.11.1"
    "media3-exoplayer-1.11.1.aar" = "androidx.media3:media3-exoplayer@1.11.1"
    "media3-extractor-1.11.1.aar" = "androidx.media3:media3-extractor@1.11.1"
    "media3-ui-1.11.1.aar" = "androidx.media3:media3-ui@1.11.1"
    "smart-exception-common-0.2.1.jar" = "com.arthenica:smart-exception-common@0.2.1"
    "smart-exception-java-0.2.1.jar" = "com.arthenica:smart-exception-java@0.2.1"
    "guava-33.8.0-android.jar" = "com.google.guava:guava@33.8.0-android"
    "tunnel-1.0.20230706.aar" = "com.wireguard.android:tunnel@1.0.20230706"
    "junrar-8.1.2.jar" = "com.github.junrar:junrar@8.1.2"
    "slf4j-api-2.0.17.jar" = "org.slf4j:slf4j-api@2.0.17"
    "slf4j-nop-2.0.17.jar" = "org.slf4j:slf4j-nop@2.0.17"
    "commons-compress-1.28.0.jar" = "org.apache.commons:commons-compress@1.28.0"
    "commons-io-2.22.0.jar" = "commons-io:commons-io@2.22.0"
    "commons-lang3-3.22.0.jar" = "org.apache.commons:commons-lang3@3.22.0"
    "commons-codec-1.19.0.jar" = "commons-codec:commons-codec@1.19.0"
    "xz-1.13.jar" = "org.tukaani:xz@1.13"
    "pdfbox-android-2.0.27.0.aar" = "com.tom-roush:pdfbox-android@2.0.27.0"
    # Published as core-3.5.3.jar on Maven Central; fetch-libs.ps1 keeps it as zxing-core-3.5.3.jar.
    "zxing-core-3.5.3.jar" = "com.google.zxing:core@3.5.3"
    "bundletool-all-1.18.1.jar" = "com.android.tools.build:bundletool@1.18.1"
}
# The native FFmpeg AAR is pinned in fetch-native.ps1, not fetch-libs.ps1.
$nativePath = Join-Path $root "fetch-native.ps1"
if (Test-Path $nativePath) {
    $coordinates["ffmpeg-kit-full-8.1.7.aar"] = "dev.ffmpegkit-maintained:ffmpeg-kit-full@8.1.7"
}

foreach ($name in ($pins.Keys | Sort-Object)) {
    if (-not $coordinates.ContainsKey($name)) {
        throw "No Maven coordinate for pinned artifact $name in check-advisories.ps1"
    }
}

$queries = @()
$ordered = @()
foreach ($name in ($coordinates.Keys | Sort-Object)) {
    $raw = $coordinates[$name]
    $at = $raw.LastIndexOf("@")
    $version = $raw.Substring($at + 1)
    $coordinate = $raw.Substring(0, $at)
    $queries += @{ package = @{ ecosystem = "Maven"; name = $coordinate }; version = $version }
    $ordered += @{ name = $name; coordinate = $coordinate; version = $version }
}

$body = @{ queries = $queries } | ConvertTo-Json -Depth 6 -Compress
$response = Invoke-RestMethod -Method Post -Uri "https://api.osv.dev/v1/querybatch" `
    -ContentType "application/json" -Body $body -TimeoutSec 60
$results = @($response.results)
if ($results.Count -ne $ordered.Count) {
    throw "OSV returned $($results.Count) results for $($ordered.Count) queries"
}

$bad = 0
for ($i = 0; $i -lt $ordered.Count; $i++) {
    $item = $ordered[$i]
    $vulns = @()
    if ($results[$i].vulns) { $vulns = @($results[$i].vulns) }
    if ($vulns.Count -eq 0) {
        Write-Host "ok    $($item.coordinate) $($item.version)"
    } else {
        $ids = @($vulns | ForEach-Object { $_.id }) -join ", "
        Write-Host "ADVISORY $($item.coordinate) $($item.version): $ids" -ForegroundColor Red
        $bad++
    }
}
if ($bad -gt 0) {
    Write-Host "$bad pinned artifact(s) have advisories" -ForegroundColor Red
    exit 1
}
Write-Host "No advisories found for $($ordered.Count) pinned artifacts" -ForegroundColor Green
