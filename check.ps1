# Fast project checks that do not need an Android device. Runs in CI before the build.
#
# Usage:
#   ./check.ps1

param(
    [string]$ProjectDir = $PSScriptRoot
)

$ErrorActionPreference = "Stop"
$root = (Resolve-Path $ProjectDir).Path
$repo = $root
$app = Join-Path $root "src/com/everythingmoe/app"
$failed = 0

function Fail([string]$Message) {
    Write-Host "FAIL  $Message" -ForegroundColor Red
    $script:failed++
}

function Pass([string]$Message) {
    Write-Host "ok    $Message"
}

function Assert-True([bool]$Condition, [string]$Message) {
    if ($Condition) { Pass $Message } else { Fail $Message }
}

# 1. PowerShell scripts parse cleanly.
foreach ($script in @("build.ps1", "fetch-libs.ps1", "fetch-native.ps1", "publish-pack.ps1", "check-libs.ps1", "check-advisories.ps1", "run-tests.ps1", "check.ps1")) {
    $path = Join-Path $root $script
    $tokens = $null
    $errors = $null
    [System.Management.Automation.Language.Parser]::ParseFile($path, [ref]$tokens, [ref]$errors) | Out-Null
    Assert-True ($errors.Count -eq 0) "$script parses"
}

# 2. Manifest and XML resources are valid and keep the hardening switches.
$manifestPath = Join-Path $root "AndroidManifest.xml"
[xml]$manifest = Get-Content $manifestPath -Raw
$xml = Get-Content $manifestPath -Raw
Assert-True ($xml -match 'usesCleartextTraffic="false"') "manifest blocks cleartext traffic"
Assert-True ($xml -notmatch 'RECEIVE_BOOT_COMPLETED') "manifest has no unused boot receiver permission"
Assert-True ($xml -match 'fullBackupContent="@xml/backup_rules"') "manifest excludes prefs from full backup"
Assert-True ($xml -match 'dataExtractionRules="@xml/data_extraction_rules"') "manifest excludes prefs from data extraction"
foreach ($res in @("res/xml/backup_rules.xml", "res/xml/data_extraction_rules.xml")) {
    try {
        [xml](Get-Content (Join-Path $root $res) -Raw) | Out-Null
        Pass "$res is valid XML"
    } catch {
        Fail "$res is not valid XML: $($_.Exception.Message)"
    }
}
$backupText = Get-Content (Join-Path $root "res/xml/backup_rules.xml") -Raw
foreach ($dom in @("sharedpref", "file", "database", "external")) {
    Assert-True ($backupText -match "domain=`"$dom`"\s+path=`"\.`"") "backup_rules.xml excludes $dom"
}
$extractionText = Get-Content (Join-Path $root "res/xml/data_extraction_rules.xml") -Raw
$cloudPart = [regex]::Match($extractionText, '(?s)<cloud-backup>(.*?)</cloud-backup>').Groups[1].Value
$transferPart = [regex]::Match($extractionText, '(?s)<device-transfer>(.*?)</device-transfer>').Groups[1].Value
foreach ($dom in @("sharedpref", "file", "database", "external")) {
    Assert-True ($cloudPart -match "domain=`"$dom`"\s+path=`"\.`"") "cloud backup excludes $dom"
    Assert-True ($transferPart -match "domain=`"$dom`"\s+path=`"\.`"") "device transfer excludes $dom"
}
if ($xml -match 'android:enableOnBackInvokedCallback="true"') {
    $bars = Get-Content (Join-Path $app "SystemBars.java") -Raw
    Assert-True ($bars -match 'installBack') "SystemBars bridges predictive back to onBackPressed"
}

# 3. No mixed content or cleartext left in WebView code.
$alwaysMixed = Get-ChildItem $app -Filter *.java |
    Select-String -Pattern 'MIXED_CONTENT_ALWAYS_ALLOW' -SimpleMatch
Assert-True ($alwaysMixed.Count -eq 0) "no WebView allows mixed content"
$userscripts = Get-Content (Join-Path $app "Userscripts.java") -Raw
Assert-True (-not ($userscripts -match 'EMApp\.download')) "userscripts do not call the EMApp download bridge"
Assert-True ($userscripts -match 'allowedRequireUrl') "userscript @require hosts are allowlisted"

# 4. Built-in userscript pins match the files shipped in the APK.
$builtinSource = Get-Content (Join-Path $app "BuiltinScripts.java") -Raw
$pairs = [regex]::Matches($builtinSource, '(?s)new Builtin\("[^"]+",\s*"([^"]+)",.*?"([0-9a-f]{64})"\)')
Assert-True ($pairs.Count -eq 6) "six built-in script hashes are pinned (found $($pairs.Count))"
foreach ($match in $pairs) {
    $asset = $match.Groups[1].Value
    $expected = $match.Groups[2].Value.ToLowerInvariant()
    $assetPath = Join-Path $root "assets/$asset"
    if (-not (Test-Path $assetPath)) {
        Fail "missing built-in script asset $asset"
        continue
    }
    $actual = (Get-FileHash -Algorithm SHA256 -Path $assetPath).Hash.ToLowerInvariant()
    Assert-True ($actual -eq $expected) "built-in hash matches $asset"
}

# 5. Library and native pins in the fetch scripts match their files.
$fetchLibs = Get-Content (Join-Path $root "fetch-libs.ps1") -Raw
$pins = [regex]::Matches($fetchLibs, '"([A-Za-z0-9_.\-]+\.(?:jar|aar))"\s*=\s*"([0-9a-f]{64})"')
Assert-True ($pins.Count -ge 15) "fetch-libs.ps1 pins every artifact (found $($pins.Count))"
foreach ($match in $pins) {
    $name = $match.Groups[1].Value
    $expected = $match.Groups[2].Value.ToLowerInvariant()
    $path = Join-Path $root "libs/$name"
    if (Test-Path $path) {
        $actual = (Get-FileHash -Algorithm SHA256 -Path $path).Hash.ToLowerInvariant()
        Assert-True ($actual -eq $expected) "library hash matches $name"
    }
}
$fetchNative = Get-Content (Join-Path $root "fetch-native.ps1") -Raw
Assert-True ($fetchNative -match 'aarSha256\s*=\s*"[0-9a-f]{64}"') "fetch-native.ps1 pins the FFmpeg AAR"
Assert-True ($fetchNative -match 'Assert-Hash') "fetch-native.ps1 verifies hashes"

# 6. Toolbox manifest, WebView gate and the shared PackInstaller.
$toolbox = Get-Content (Join-Path $app "OfflineToolbox.java") -Raw
$packPath = Join-Path $app "PackInstaller.java"
Assert-True (Test-Path $packPath) "PackInstaller.java exists"
Assert-True ($toolbox -match 'toolbox-manifest\.json') "toolbox reads a version/hash manifest"
Assert-True ($toolbox -match 'PackInstaller\.Pack') "toolbox installs through PackInstaller"
Assert-True ($toolbox -match 'webViewMajor') "toolbox checks the WebView Chromium version"
if (Test-Path $packPath) {
    $packInstaller = Get-Content $packPath -Raw
    Assert-True ($packInstaller -match 'installedMarker') "PackInstaller reads its .installed marker"
    Assert-True ($packInstaller -match 'freeBytes') "PackInstaller checks free space before download"
    Assert-True ($packInstaller -match '"Range"' -and $packInstaller -match '"bytes="') "PackInstaller resumes a partial download with a Range request"
    Assert-True ($packInstaller -match '\.part') "PackInstaller keeps a .part file for a resume"
    Assert-True ($packInstaller -match 'SHA-256') "PackInstaller verifies the SHA-256"
    Assert-True ($packInstaller -match '"files"' -and $packInstaller -match '"unpacked"') "PackInstaller reads the manifest files and unpacked fields"
    Assert-True ($packInstaller -match 'manifest\.files' -and $packInstaller -match 'manifest\.unpacked') "PackInstaller checks the file count and unpacked bytes against the manifest"
    Assert-True ($packInstaller -match 'staging' -and $packInstaller -match 'renameTo') "PackInstaller unpacks to staging and swaps the folder"
    Assert-True ($packInstaller -match '\.installed') "PackInstaller writes the .installed marker"
}

# 7. JSON assets parse.
try {
    Get-Content (Join-Path $root "assets/sites.json") -Raw | ConvertFrom-Json | Out-Null
    Pass "assets/sites.json parses"
} catch {
    Fail "assets/sites.json is invalid: $($_.Exception.Message)"
}

# 8. The signing keystore is not tracked by git.
if (Test-Path (Join-Path $repo ".git")) {
    $tracked = & git -C $repo ls-files "keystore/*.jks" 2>$null
    Assert-True ([string]::IsNullOrWhiteSpace(($tracked -join ""))) "no keystore is committed"
}

# 9. Shrinker, shared resources and the opt-in broad-storage gate.
$proguard = Join-Path $root "proguard-rules.pro"
Assert-True (Test-Path $proguard) "proguard-rules.pro exists"
if (Test-Path $proguard) {
    $rules = Get-Content $proguard -Raw
    # R8 tightening (v1.175): no blanket keep of every app class. Only the application
    # class, the JavaScript bridges, the enum helpers and the bundled libraries stay;
    # manifest components come from the keep rules build.ps1 writes per flavour.
    Assert-True ($rules -notmatch '(?m)^\s*-keep\s+class\s+com\.everythingmoe\.app\.\*\*') "proguard rules do not keep every app class"
    Assert-True ($rules -match '(?m)^-keep class com\.everythingmoe\.app\.MoeApp\s*$') "proguard rules keep the application class"
    Assert-True ($rules -match '(?ms)^-keepclasseswithmembers class \* \{\s*@android\.webkit\.JavascriptInterface <methods>;\s*\}') "proguard rules keep the WebView JavaScript bridges"
    foreach ($keep in @("com.wireguard.**", "com.arthenica.**", "androidx.media3.**", "org.tukaani.**", "org.apache.commons.compress.**", "com.github.junrar.**")) {
        Assert-True ($rules.Contains("-keep class $keep { *; }")) "proguard rules keep $keep"
    }
    Assert-True ($rules -match '(?m)^-keepclassmembers enum \* \{') "proguard rules keep enum helpers"
    Assert-True ($rules -match '(?m)^-allowaccessmodification\s*$') "proguard rules allow access modification"
    Assert-True ($rules -notmatch 'repackageclasses') "proguard rules skip repackageclasses"
}
$buildText = Get-Content (Join-Path $root "build.ps1") -Raw
Assert-True ($buildText -match 'com\.android\.tools\.r8\.R8') "build.ps1 runs R8"
Assert-True ($buildText -match 'proguard-rules\.pro') "build.ps1 passes proguard-rules.pro to R8"
Assert-True ($buildText -match 'manifest-rules\.pro') "build.ps1 writes manifest keep rules for R8"
Assert-True ($buildText -match 'activity-alias' -and $buildText -match 'targetActivity') "manifest keep rules cover activity, service, receiver, provider and alias"
Assert-True ($buildText -match '\{ <init>\(\); \}') "manifest keeps keep the no-arg constructor the framework calls"
Assert-True ($buildText -match '"--pg-conf", \(Join-Path \$OutDir "manifest-rules\.pro"\)') "build.ps1 passes the manifest keep rules to R8"

$stringsPath = Join-Path $root "res/values/strings.xml"
Assert-True (Test-Path $stringsPath) "res/values/strings.xml exists"
if (Test-Path $stringsPath) {
    [xml]$strings = Get-Content $stringsPath -Raw
    $names = @($strings.resources.string | ForEach-Object { $_.name })
    Assert-True ($names -contains "app_name") "strings.xml defines app_name"
    $uiText = Get-Content (Join-Path $app "Ui.java") -Raw
    $used = [regex]::Matches($uiText, 'R\.string\.([A-Za-z0-9_]+)') | ForEach-Object { $_.Groups[1].Value } | Select-Object -Unique
    $missing = @($used | Where-Object { $names -notcontains $_ })
    Assert-True ($missing.Count -eq 0) "every R.string key used by Ui.java exists (missing: $($missing -join ', '))"
    $allUsed = Get-ChildItem $app -Recurse -Filter *.java |
        Select-String -Pattern 'R\.string\.([A-Za-z0-9_]+)' -AllMatches |
        ForEach-Object { $_.Matches } | ForEach-Object { $_.Groups[1].Value } | Select-Object -Unique
    $allMissing = @($allUsed | Where-Object { $names -notcontains $_ })
    Assert-True ($allMissing.Count -eq 0) "every R.string key used in Java exists (missing: $($allMissing -join ', '))"
    $bnPath = Join-Path $root "res/values-bn/strings.xml"
    if (Test-Path $bnPath) {
        try {
            [xml]$bn = Get-Content $bnPath -Raw
            $bnNames = @($bn.resources.string | ForEach-Object { $_.name })
            $bnMissing = @($bnNames | Where-Object { $names -notcontains $_ })
            Assert-True ($bnMissing.Count -eq 0) "every Bangla string key exists in the default file (extra: $($bnMissing -join ', '))"
            Pass "res/values-bn/strings.xml has $($bnNames.Count) Bangla strings"
        } catch {
            Fail "values-bn/strings.xml is not valid XML: $($_.Exception.Message)"
        }
    }
}
Assert-True ($xml -match 'android:label="@string/app_name"') "manifest uses the app_name resource"
Assert-True ($xml -match 'android:supportsRtl="true"') "manifest declares RTL support"

# Raw worker threads stay in one factory so every worker is a named daemon.
$rawThreads = Get-ChildItem $app -Recurse -Filter *.java |
    Where-Object { $_.Name -ne "Bg.java" } |
    Select-String -Pattern 'new\s+Thread\s*\('
Assert-True ($rawThreads.Count -eq 0) "no raw new Thread() outside Bg.java (found $($rawThreads.Count))"
# All-files access is off by default and the folder screens respect the setting.
$extrasText = Get-Content (Join-Path $app "Extras.java") -Raw
Assert-True ($extrasText -match 'getBoolean\("allFilesEnabled",\s*false\)') "all-files browser defaults to off"
$folderText = Get-Content (Join-Path $app "FolderBrowser.java") -Raw
Assert-True (($folderText -match 'allFilesEnabled\(') -or ($fbViews -match 'allFilesEnabled\(')) "FolderBrowser respects the all-files setting"
$mediaFilesText = Get-Content (Join-Path $app "MediaFilesActivity.java") -Raw
Assert-True ($mediaFilesText -match 'allFilesEnabled\(') "MediaFilesActivity respects the all-files setting"
Assert-True ($mediaFilesText -match 'ACTION_OPEN_DOCUMENT_TREE') "MediaFilesActivity offers the system folder picker"

# 10. Updater: a missing digest blocks the update, versionName is compared, key change has a screen.
$updater = Get-Content (Join-Path $app "AppUpdater.java") -Raw
Assert-True ($updater -match 'VERIFY_DIGEST_MISSING') "updater blocks a release without a SHA-256 digest"
Assert-True ($updater -notmatch 'release\.digest != null && release\.digest\.startsWith') "updater does not skip a missing digest"
Assert-True ($updater -match 'archive\.versionName' -and $updater -match 'UpdateNotes\.sameVersion\(expected, packaged\)') "updater compares the APK versionName with the release"
Assert-True ($updater -match 'UpdateNotes\.clean\(release\.notes\)' -and $updater -match 'showUpdateOffer') "update offer shows the release notes of the offered version"
Assert-True ((Get-Content (Join-Path $app "UpdateNotes.java") -Raw) -match 'static boolean sameVersion') "UpdateNotes is package-private for tests"
Assert-True ($updater -match 'VERIFY_SIGNER' -and $updater -match 'showKeyChanged') "updater has a signer-change screen"
Assert-True ($updater -match 'releases/tag/v') "signer-change screen can open the release page"
Assert-True ($updater -match 'maybeShowKeyNotice' -and $updater -match 'OLD_KEY_LAST_CODE = 152') "one-time key notice applies to builds up to 1.152 only"
$homeText = Get-Content (Join-Path $app "HomeActivity.java") -Raw
Assert-True ($homeText -match 'maybeShowKeyNotice') "home screen shows the one-time key notice"

# 11. Shared Bg pools, byte-capped Icons caches, ETag + single-flight icon fetch, no WebSQL flag.
$bgText = Get-Content (Join-Path $app "Bg.java") -Raw
foreach ($pool in @("IO", "IMAGE", "SINGLE_IO", "COMPUTE")) {
    Assert-True ($bgText -match "ExecutorService $pool\b") "Bg.java defines the $pool pool"
}
Assert-True ($bgText -match 'setDaemon\(true\)') "Bg.java threads are daemons"
Assert-True ($bgText -match 'static void io\(' -and $bgText -match 'static void image\(') "Bg.java exposes io() and image() helpers"
$strayExecutors = Get-ChildItem $app -Recurse -Filter *.java |
    Where-Object { $_.Name -ne "Bg.java" -and $_.Name -ne "DnsVpnService.java" } |
    Select-String -Pattern 'Executors\.new'
Assert-True ($strayExecutors.Count -eq 0) "no Executors.new outside Bg.java and DnsVpnService.java (found $($strayExecutors.Count))"
$iconsText = Get-Content (Join-Path $app "Icons.java") -Raw
$sizeOfCount = [regex]::Matches($iconsText, 'protected int sizeOf\(').Count
Assert-True ($sizeOfCount -ge 3) "Icons caches are capped by bytes (sizeOf overrides: $sizeOfCount)"
Assert-True ($iconsText -notmatch 'LruCache<String, Bitmap>\(\d+\)') "no Icons cache is sized by entry count"
Assert-True ($iconsText -match 'If-None-Match' -and $iconsText -match 'If-Modified-Since') "icon fetch sends conditional headers"
Assert-True ($iconsText -match 'putIfAbsent' -and $iconsText -match 'status == 304') "icon fetch has single-flight and 304 reuse"
Assert-True ($iconsText -notmatch 'Executors\.') "Icons.java uses the shared Bg pools"
$webSetupText = Get-Content (Join-Path $app "WebSetup.java") -Raw
Assert-True ($webSetupText -notmatch 'setDatabaseEnabled') "WebSetup.java has no dead WebSQL flag"

# 12. Shared Scan helper, off-thread scans, debounced search, catalog warm, deferred sync.
$scanPath = Join-Path $app "Scan.java"
Assert-True (Test-Path $scanPath) "Scan.java exists"
if (Test-Path $scanPath) {
    $scanText = Get-Content $scanPath -Raw
    Assert-True ($scanText -match 'AtomicInteger') "Scan.java drops stale results with a generation counter"
    Assert-True ($scanText -match 'Bg\.single') "Scan.java runs on the shared Bg queue"
}
$myFilesText = Get-Content (Join-Path $app "MyFilesActivity.java") -Raw
Assert-True ($myFilesText -match 'new Scan<' -and $myFilesText -match 'entryScan\.start\(') "MyFilesActivity scans the file index off the UI thread"
Assert-True ($myFilesText -match 'photoScan\.start\(') "MyFilesActivity scans photos off the UI thread"
Assert-True ($myFilesText -match 'SEARCH_DELAY_MS = 180' -and $myFilesText -match 'postDelayed\(searchTick') "MyFilesActivity debounces the search field"
$mediaText = Get-Content (Join-Path $app "MediaLibraryActivity.java") -Raw
Assert-True ($mediaText -match 'new Scan<' -and $mediaText -match 'scan\.start\(') "MediaLibraryActivity scans off the UI thread"
Assert-True ($mediaText -notmatch 'items = MediaItem\.scan') "MediaLibraryActivity never scans on the UI thread"
Assert-True ($mediaText -match 'SEARCH_DELAY_MS = 180' -and $mediaText -match 'postDelayed\(searchTick') "MediaLibraryActivity debounces the search field"
$catalogText = Get-Content (Join-Path $app "Catalog.java") -Raw
Assert-True ($catalogText -match 'static void warm\(') "Catalog has a background warm-up"
$moeAppText = Get-Content (Join-Path $app "MoeApp.java") -Raw
Assert-True ($moeAppText -match 'Catalog\.warm\(this\)') "MoeApp warms the catalog"
Assert-True ($moeAppText -match 'postDelayed\(' -and $moeAppText -match '1500L') "MoeApp defers Sync and DriveSync scheduling"
Assert-True ($moeAppText -notmatch '(?m)^\s*Sync\.schedule\(this\);') "Sync.schedule is not called straight from onCreate"

# 13. List and grid adapters: ListView, GridView, 200-row paging, thumbnail tag checks.
Assert-True ($myFilesText -match 'ListView listView' -and (Get-Content (Join-Path $app "MyFilesViews.java") -Raw) -match 'extends BaseAdapter') "MyFilesActivity uses a ListView adapter"
Assert-True ($myFilesText -match 'PAGE_SIZE = 200') "MyFilesActivity pages 200 rows at a time"
Assert-True ((Get-Content (Join-Path $app "MyFilesTiles.java") -Raw) -match 'listRow\(final MyFilesActivity\.Row r, View convertView\)' -and (Get-Content (Join-Path $app "MyFilesTiles.java") -Raw) -match 'shape\.equals\(convertView\.getTag\(\)\)') "MyFilesTiles recycles list rows through a holder"
Assert-True ((Get-Content (Join-Path $app "MyFilesViews.java") -Raw) -match 'tag\.equals\(view\.getTag\(\)\)') "MyFilesActivity checks the tag before it sets a thumbnail"
Assert-True ($myFilesText -notmatch 'renderKeepScroll') "MyFilesActivity has no renderKeepScroll"
$photosText = Get-Content (Join-Path $app "Photos.java") -Raw
Assert-True ($photosText -match 'new BaseAdapter\(\)' -and $photosText -match 'GridView grid') "Photos binds the wall into a GridView adapter"
Assert-True ($photosText -match 'PAGE_SIZE = 200') "Photos pages 200 items at a time"
Assert-True ($photosText -match 'tag\.equals\(image\.getTag\(\)\)') "Photos checks the tag before it sets a thumbnail"
Assert-True ($photosText -notmatch 'private static View rowOf' -and $photosText -notmatch 'scrollerOf') "Photos no longer builds rows into a ScrollView"
Assert-True ($mediaText -match 'private ListView mediaList' -and $mediaText -match 'private GridView photosGrid') "MediaLibraryActivity has a ListView and a GridView"
Assert-True ($mediaText -match 'private final class MediaAdapter extends BaseAdapter') "MediaLibraryActivity uses a ListView adapter"
Assert-True ($mediaText -match 'private static final int PAGE_SIZE = 200') "MediaLibraryActivity pages 200 rows at a time"
Assert-True ($mediaText -match 'artTag\.equals\(art\.getTag\(\)\)') "MediaLibraryActivity checks the tag before it sets a video frame"
Assert-True ($mediaText -notmatch 'redrawKeepScroll') "MediaLibraryActivity has no redrawKeepScroll"
Assert-True ($mediaText -match 'Photos\.grid\(' -and $mediaText -notmatch 'Photos\.draw\(') "MediaLibraryActivity draws photos through the GridView adapter"
Assert-True ($mediaText -notmatch 'addLazyRows' -and $mediaText -notmatch 'addGrouped') "MediaLibraryActivity no longer appends rows to the scroller"

# 14. Packs and downloads (v1.176): toolbox version/badge/resume, list pack, download retry/speed/2 slots.
$toolboxActivity = Get-Content (Join-Path $app "OfflineToolboxActivity.java") -Raw
Assert-True ($toolboxActivity -match 'installedVersion\(') "Toolbox screen shows the installed version"
Assert-True ($toolboxActivity -match 'Update available') "Toolbox screen shows an update badge"
Assert-True ($toolboxActivity -match 'Resume download' -and $toolboxActivity -match 'resumeBytes\(') "Toolbox screen offers resume for a partial download"
Assert-True ($toolboxActivity -match 'PACK\.check\(') "Toolbox screen checks the manifest on resume"
Assert-True ($toolboxActivity -match 'latest\.sha256' -and $toolboxActivity -match 'installedSha') "Toolbox update badge compares the manifest hash"
$listsPath = Join-Path $app "BlockLists.java"
Assert-True (Test-Path $listsPath) "BlockLists.java exists"
if (Test-Path $listsPath) {
    $listsText = Get-Content $listsPath -Raw
    Assert-True ($listsText -match 'lists-manifest\.json') "Block lists pack reads a manifest"
    Assert-True ($listsText -match 'new PackInstaller\.Pack') "Block lists pack uses PackInstaller"
    Assert-True ($listsText -match 'PackInstaller\.Pack PACK') "Block lists exposes its PackInstaller pack"
}
$blockerText = Get-Content (Join-Path $app "Blocker.java") -Raw
Assert-True ($blockerText -match 'BlockLists\.file\(') "Blocker reads installed list files first"
Assert-True ($blockerText -match 'static void forget\(') "Blocker can drop its cached lists after a pack update"
$adsText = Get-Content (Join-Path $app "AdsToolsActivity.java") -Raw
Assert-True ($adsText -match 'BlockLists\.PACK =|BlockLists\.PACK;' -and $adsText -match 'pack\.start\(AdsToolsActivity\.this\)' -and $adsText -match 'lbl_update_available') "Ads & trackers screen shows and installs the list pack update"
Assert-True ($adsText -match 'BlockLists\.reload\(') "Ads & trackers screen reloads Blocker after the list pack lands"
$downloadsText = Get-Content (Join-Path $app "Downloads.java") -Raw
Assert-True ($downloadsText -match 'static void retry\(Context context, String id\)') "Downloads.retry restarts a failed job"
Assert-True ($downloadsText -match 'MAX_FILES = 2' -and $downloadsText -match 'Semaphore') "Download queue keeps two files running at once"
$downloadsActivityText = Get-Content (Join-Path $app "DownloadsActivity.java") -Raw
Assert-True ($downloadsActivityText -match '"Retry"') "Download rows show Retry for a failed job"
Assert-True ($downloadsActivityText -match 'Downloads\.retry\(DownloadsActivity\.this, job\.id\)') "Tapping a failed download retries it"
Assert-True ($downloadsActivityText -match 'String rate = job\.speed > 0') "Download rows show per-file speed"
$hlsText = Get-Content (Join-Path $app "Hls.java") -Raw
$dashText = Get-Content (Join-Path $app "Dash.java") -Raw
Assert-True ($hlsText -match 'job\.speed = \(written - rateBytes\)' -and $dashText -match 'job\.speed = \(written - rateBytes\)') "HLS and DASH downloads track their speed too"

# 15. PLAN.md leftovers (v1.177): HTTPS-only links, pinned @require files, secure screens, WebView settings, storage version, publish-pack.
$downloaderText = Get-Content (Join-Path $app "Downloader.java") -Raw
Assert-True ($downloaderText -match 'low\.startsWith\("http://"\)\)\s*\{\s*throw new IOException\("This site has no HTTPS') "Downloader refuses http:// links"
Assert-True ($downloaderText -notmatch 'low\.startsWith\("http://"\) \|\| low\.startsWith\("https://"\)\)\s*&& !found\.contains') "Downloader iframe list keeps https only"
$hlsGuard = Get-Content (Join-Path $app "Hls.java") -Raw
Assert-True ($hlsGuard -match 'if \(ref\.startsWith\("http://"\)\)') "HLS resolver drops http:// links"
$browserText = Get-Content (Join-Path $app "BrowserActivity.java") -Raw
Assert-True ($browserText -match 'This site has no HTTPS, so EverythingMoe cannot open it\.') "Browser shows a clear message for a blocked http page"
$sitesText = Get-Content (Join-Path $root "assets/sites.json") -Raw
Assert-True ($sitesText -notmatch '"url":"http://') "sites.json has no http:// site urls"
$siteUrls = [regex]::Matches($sitesText, '"url":"([^"]+)"')
$badUrls = @($siteUrls | Where-Object { -not $_.Groups[1].Value.StartsWith("https://") })
Assert-True ($siteUrls.Count -gt 4000 -and $badUrls.Count -eq 0) "every sites.json url starts with https://"
$usersText = Get-Content (Join-Path $app "Userscripts.java") -Raw
Assert-True ($usersText -match 'static boolean verifyRequireDigest') "verifyRequireDigest is package-private for tests"
Assert-True ((Get-Content (Join-Path $app "RequireDigest.java") -Raw) -match '// No pin in the @require line') "an unpinned @require file is blocked by default"
Assert-True ($usersText -match 'boolean allowUnpinned' -and $usersText -match '!script\.allowUnpinned && !verifyRequireDigest') "a script can be allowed to load unpinned files"
$hostBlock = [regex]::Match($usersText, 'REQUIRE_HOSTS = \{([^}]+)\}').Groups[1].Value
Assert-True ($hostBlock -match '"unpkg\.com"' -and $hostBlock -match '"greasemonkey\.github\.io"' -and $hostBlock -notmatch 'raw\.githubusercontent\.com') "REQUIRE_HOSTS lists only the hosts the bundled scripts use"
$usersActivityText = Get-Content (Join-Path $app "UserscriptsActivity.java") -Raw
Assert-True ($usersActivityText -match 'Load anyway for this script' -and $usersActivityText -match 'askLoadAnyway\(') "userscript install offers Load anyway for this script"
foreach ($secured in @("GooglePasswordsActivity.java", "BackupActivity.java", "ProfileActivity.java", "SettingsActivity.java", "DriveAuthActivity.java")) {
    $securedText = Get-Content (Join-Path $app $secured) -Raw
    Assert-True ($securedText -match 'Extras\.applySecureScreens\(this\)') "$secured applies secure screens"
}
$toolboxWebText = Get-Content (Join-Path $app "OfflineToolboxWebActivity.java") -Raw
Assert-True ($toolboxWebText -match 'settings\.setAllowContentAccess\(false\)' -and $toolboxWebText -notmatch 'setAllowContentAccess\(true\)') "toolbox WebView blocks content access"
Assert-True ($toolboxWebText -match 'settings\.setGeolocationEnabled\(false\)' -and $toolboxWebText -match 'settings\.setDatabaseEnabled\(false\)') "toolbox WebView turns geolocation and database off"
Assert-True ($toolboxWebText -match 'HOST\.equalsIgnoreCase\(uri\.getHost\(\)\)' -and $toolboxWebText -match 'return forbidden\(\)') "toolbox WebView answers only the pack host"
$storageText = Get-Content (Join-Path $app "StorageActivity.java") -Raw
Assert-True ($storageText -match 'OfflineToolbox\.installedVersion\(') "Storage row shows the toolbox version"
$publishPath = Join-Path $root "publish-pack.ps1"
Assert-True (Test-Path $publishPath) "publish-pack.ps1 exists"
if (Test-Path $publishPath) {
    $publishText = Get-Content $publishPath -Raw
    Assert-True ($publishText -match '\$Version' -and $publishText -match '\$Zip') "publish-pack takes -Zip and -Version"
    Assert-True ($publishText -match 'index\.html' -and $publishText -match '"files":' -and $publishText -match '"unpacked":') "publish-pack validates the zip and writes files/unpacked"
    Assert-True ($publishText -match 'gh release upload') "publish-pack uploads with the GitHub CLI"
}

# 16. Release guards: pattern counts may not grow, and the v1.179 features stay in place.
$javaFiles = @(Get-ChildItem (Join-Path $root "src") -Recurse -Filter *.java)
$labelHits = 0
$ignoredHits = 0
foreach ($f in $javaFiles) {
    $text = Get-Content $f.FullName -Raw
    $labelHits += ([regex]::Matches($text, 'Ui\.label\([^,]+,\s*"')).Count
    $ignoredHits += ([regex]::Matches($text, 'catch\s*\([^)]*[Ii]gnored\)')).Count
}
Assert-True ($labelHits -eq 0) "Ui.label literal count is zero (found $labelHits)"
Assert-True ($ignoredHits -le 436) "catch (ignored) count does not grow (found $ignoredHits, cap 436)"
Assert-True ($xml -match 'android\.webkit\.WebView\.EnableSafeBrowsing' -and $xml -match 'android:value="true"') "manifest turns on WebView Safe Browsing"
$bridgeText = Get-Content (Join-Path $app "BrowserBridge.java") -Raw
Assert-True ($bridgeText -match 'BUDGET_CALLS\s*=\s*30' -and $bridgeText -match 'private synchronized boolean allow\(' -and $bridgeText -match 'if \(!allow\(\)\)') "BrowserBridge has a call budget"
Assert-True ($usersActivityText -match 'showDetailsDialog\(' -and $usersActivityText -match 'Script details' -and $usersActivityText -match 'pinned with a hash') "userscript rows show a Script details dialog"
$toolboxBridgePath = Join-Path $app "ToolboxBridge.java"
if (Test-Path $toolboxBridgePath) {
    $toolboxBridgeText = Get-Content $toolboxBridgePath -Raw
    Assert-True ($toolboxBridgeText -match 'setPositiveButton\("Open"' -and $toolboxBridgeText -match 'FileOpen\.open\(host, openUri') "toolbox save offers Open in a dialog"
}
Assert-True (Test-Path (Join-Path $root "check-libs.ps1")) "check-libs.ps1 exists"

# 17. Class split guard (v1.182) and rule 0 (direct file access stays).
$myFilesUtilPath = Join-Path $app "MyFilesUtil.java"
Assert-True (Test-Path $myFilesUtilPath) "MyFilesUtil.java exists"
Assert-True ($myFilesText -match 'MyFilesUtil\.isInside\(' -and $myFilesText -match 'MyFilesUtil\.compareBy\(') "MyFilesActivity uses MyFilesUtil"
$myFilesPopupsPath = Join-Path $app "MyFilesPopups.java"
Assert-True (Test-Path $myFilesPopupsPath) "MyFilesPopups.java exists"
$myFilesPopupsText = Get-Content $myFilesPopupsPath -Raw
Assert-True ($myFilesPopupsText -match 'showAtPoint\(' -and $myFilesPopupsText -match 'dismissAll\(') "MyFilesPopups owns the popup show and dismiss helpers"
Assert-True ($myFilesText -match 'new MyFilesPopups\(this\)' -and $myFilesText -notmatch 'win\.showAtLocation\(') "MyFilesActivity shows popups through MyFilesPopups"
$myFilesTilesPath = Join-Path $app "MyFilesTiles.java"
Assert-True (Test-Path $myFilesTilesPath) "MyFilesTiles.java exists"
$myFilesTilesText = Get-Content $myFilesTilesPath -Raw
Assert-True ($myFilesTilesText -match 'View listRow\(' -and $myFilesTilesText -match 'View gridTile\(' -and $myFilesTilesText -match 'View photoTile\(' -and $myFilesTilesText -match 'View photoWaveTile\(' -and $myFilesTilesText -match 'View fileWaveTile\(') "MyFilesTiles holds the row and tile builders"
Assert-True ($myFilesText -match 'new MyFilesTiles\(this\)' -and (Get-Content (Join-Path $app "MyFilesViews.java") -Raw) -match 'tiles\.listRow\(' -and $myFilesText -notmatch 'class RowHolder') "MyFilesActivity uses MyFilesTiles"
$myFilesPickerPath = Join-Path $app "MyFilesPicker.java"
Assert-True (Test-Path $myFilesPickerPath) "MyFilesPicker.java exists"
$myFilesPickerText = Get-Content $myFilesPickerPath -Raw
Assert-True ($myFilesPickerText -match 'void buildRows\(' -and $myFilesPickerText -match 'void draw\(' -and $myFilesPickerText -match 'void drawDock\(' -and $myFilesPickerText -match 'View deviceRow\(') "MyFilesPicker holds the picker screen"
Assert-True ($myFilesText -match 'new MyFilesPicker\(this\)' -and $myFilesText -match 'picker\.draw\(\)' -and $myFilesText -notmatch 'private void drawPicker\(') "MyFilesActivity draws the picker through MyFilesPicker"
$myFilesArchivePath = Join-Path $app "MyFilesArchive.java"
Assert-True (Test-Path $myFilesArchivePath) "MyFilesArchive.java exists"
$myFilesArchiveText = Get-Content $myFilesArchivePath -Raw
Assert-True ($myFilesArchiveText -match 'void open\(' -and $myFilesArchiveText -match 'void load\(' -and $myFilesArchiveText -match 'void openEntry\(') "MyFilesArchive holds the archive browser actions"
Assert-True ($myFilesText -match 'new MyFilesArchive\(this\)' -and $myFilesText -match 'archives\.open\(' -and $myFilesText -notmatch 'private void openArchiveEntry\(') "MyFilesActivity opens archives through MyFilesArchive"
$myFilesViewsPath = Join-Path $app "MyFilesViews.java"
Assert-True (Test-Path $myFilesViewsPath) "MyFilesViews.java exists"
Assert-True ((Get-Content $myFilesViewsPath -Raw) -match 'void drawContent\(' -and (Get-Content $myFilesViewsPath -Raw) -match 'void drawHome\(' -and (Get-Content $myFilesViewsPath -Raw) -match 'class FilesAdapter') "MyFilesViews holds the screen drawing"
$myFilesActionsPath = Join-Path $app "MyFilesActions.java"
Assert-True (Test-Path $myFilesActionsPath) "MyFilesActions.java exists"
Assert-True ((Get-Content $myFilesActionsPath -Raw) -match 'void shareSelected\(' -and (Get-Content $myFilesActionsPath -Raw) -match 'void deleteSelected\(' -and (Get-Content $myFilesActionsPath -Raw) -match 'void doTransfer\(') "MyFilesActions holds the selected-row actions"
$myFilesLines = (Get-Content (Join-Path $app "MyFilesActivity.java")).Count
Assert-True ($myFilesLines -le 3700) "MyFilesActivity line count does not grow (found $myFilesLines, cap 3700)"
foreach ($direct in @("AllFiles.java", "FolderBrowser.java", "MyFilesActivity.java")) {
    $directText = Get-Content (Join-Path $app $direct) -Raw
    Assert-True ($directText -notmatch 'ACTION_OPEN_DOCUMENT_TREE') "$direct keeps direct file access (no SAF tree picker)"
}
$allFilesText = Get-Content (Join-Path $app "AllFiles.java") -Raw
Assert-True ($allFilesText -match 'isExternalStorageManager\(' -and $xml -match 'MANAGE_EXTERNAL_STORAGE') "AllFiles uses the all-files access grant"
$fbViews = Get-Content (Join-Path $app "FolderBrowserViews.java") -Raw
$fbActs = Get-Content (Join-Path $app "FolderBrowserActions.java") -Raw
Assert-True ($fbViews -match 'View folderRow\(' -and $fbViews -match 'View fileRow\(' -and $fbViews -match 'View selectionBar\(') "FolderBrowserViews holds the folder browser views"
Assert-True ($fbActs -match 'void transfer\(' -and $fbActs -match 'void deleteSelected\(' -and $fbActs -match 'void rename\(') "FolderBrowserActions holds the folder browser actions"
Assert-True ($folderText -match 'new FolderBrowserViews\(this\)' -and $folderText -match 'views\.folderRow\(') "FolderBrowser uses FolderBrowserViews"
Assert-True ($folderText -match 'new FolderBrowserActions\(this\)' -and $fbViews -match 'host\.acts\.transfer\(') "FolderBrowser uses FolderBrowserActions"
$folderLines = (Get-Content (Join-Path $app "FolderBrowser.java")).Count
Assert-True ($folderLines -le 450) "FolderBrowser line count does not grow (found $folderLines, cap 450)"
$videoMenusPath = Join-Path $app "VideoMenus.java"
Assert-True (Test-Path $videoMenusPath) "VideoMenus.java exists"
$videoMenusText = Get-Content $videoMenusPath -Raw
$videoGesturesPath = Join-Path $app "VideoGestures.java"
Assert-True (Test-Path $videoGesturesPath) "VideoGestures.java exists"
$videoGesturesText = Get-Content $videoGesturesPath -Raw
$videoText = Get-Content (Join-Path $app "VideoPlayerActivity.java") -Raw
Assert-True ($videoMenusText -match 'void rotateMenu\(' -and $videoMenusText -match 'void subtitleMenu\(' -and $videoMenusText -match 'void speedMenu\(' -and $videoMenusText -match 'void moreMenu\(') "VideoMenus holds the player menus"
Assert-True ($videoGesturesText -match 'void installGestures\(' -and $videoGesturesText -match 'void showPill\(' -and $videoGesturesText -match 'void setBrightness\(') "VideoGestures holds the gestures and the side pill"
Assert-True ($videoText -match 'new VideoMenus\(this\)' -and $videoText -match 'menus\.subtitleMenu\(' -and $videoText -notmatch 'private void subtitleMenu\(') "VideoPlayerActivity opens menus through VideoMenus"
Assert-True ($videoText -match 'new VideoGestures\(this\)' -and $videoText -match 'gestures\.installGestures\(' -and $videoText -notmatch 'private void installGestures\(') "VideoPlayerActivity installs gestures through VideoGestures"
$videoSubsPath = Join-Path $app "VideoSubtitles.java"
Assert-True (Test-Path $videoSubsPath) "VideoSubtitles.java exists"
$videoSubsText = Get-Content $videoSubsPath -Raw
Assert-True ($videoSubsText -match 'void loadSubtitles\(' -and $videoSubsText -match 'void renderSubtitles\(' -and $videoSubsText -match 'void saveSubtitleMemory\(' -and $videoSubsText -match 'void readSubtitleMemory\(\).*?' -or $videoSubsText -match 'void readSubtitleMemory\(') "VideoSubtitles holds the subtitle engine and memory"
Assert-True ($videoText -match 'new VideoSubtitles\(this\)' -and $videoText -match 'subs\.renderSubtitles\(' -and $videoText -notmatch 'private void renderSubtitles\(') "VideoPlayerActivity uses VideoSubtitles"
Assert-True ($videoSubsText -match 'timing:' -and $videoSubsText -match 'host\.subtitleOffset = 0' -and $videoSubsText -match 'out\.append\("\\ntiming:"\)') "subtitle timing offset is kept per file"
Assert-True ((Get-Content (Join-Path $app "VideoMenus.java") -Raw) -match 'host\.saveSubtitleMemory\(\);\s*host\.hint\("Subtitles') "changing subtitle timing saves it"
$videoLines = (Get-Content (Join-Path $app "VideoPlayerActivity.java")).Count
Assert-True ($videoLines -le 2300) "VideoPlayerActivity line count does not grow (found $videoLines, cap 2300)"
$browserSitePath = Join-Path $app "BrowserSite.java"
Assert-True (Test-Path $browserSitePath) "BrowserSite.java exists"
$browserSiteText = Get-Content $browserSitePath -Raw
$browserText = Get-Content (Join-Path $app "BrowserActivity.java") -Raw
Assert-True ($browserSiteText -match 'boolean handleScheme\(' -and $browserSiteText -match 'void applyUserAgent\(' -and $browserSiteText -match 'void showAbout\(' -and $browserSiteText -match 'void clearBrowsingData\(') "BrowserSite holds the site helpers and actions"
Assert-True ($browserText -match 'new BrowserSite\(this\)' -and $browserText -match 'site\.applyUserAgent\(' -and $browserText -notmatch 'private void applyUserAgent\(') "BrowserActivity uses BrowserSite"
$browserLines = (Get-Content (Join-Path $app "BrowserActivity.java")).Count
Assert-True ($browserLines -le 2400) "BrowserActivity line count does not grow (found $browserLines, cap 2400)"
$csvText = Get-Content (Join-Path $app "CsvTable.java") -Raw
Assert-True ($csvText -match 'static List<List<String>> parse\(' -and $csvText -match 'static String join\(' -and $csvText -match 'static boolean isTable\(') "CsvTable parses, joins and spots CSV/TSV files"
$fvText = Get-Content (Join-Path $app "FileViewerActivity.java") -Raw
Assert-True ($fvText -match 'CsvTable\.isTable\(name\)' -and $fvText -match 'table\.addTableToggle\(' -and $fvText -match 'table\.buildTableView\(' -and $fvText -notmatch 'private void buildTableView\(') "FileViewerActivity shows and edits CSV and TSV as a table"
$fileTablePath = Join-Path $app "FileTable.java"
Assert-True (Test-Path $fileTablePath) "FileTable.java exists"
$fileTableText = Get-Content $fileTablePath -Raw
Assert-True ($fileTableText -match 'void addTableToggle\(' -and $fileTableText -match 'void buildTableView\(' -and $fileTableText -match 'CsvTable\.join\(rows, delimiter\)') "FileTable holds the editable CSV/TSV grid"
$fvLines = (Get-Content (Join-Path $app "FileViewerActivity.java")).Count
Assert-True ($fvLines -le 2100) "FileViewerActivity line count does not grow (found $fvLines, cap 2100)"
$mediaHomePath = Join-Path $app "MediaLibraryHome.java"
Assert-True (Test-Path $mediaHomePath) "MediaLibraryHome.java exists"
$mediaHomeText = Get-Content $mediaHomePath -Raw
$mediaText = Get-Content (Join-Path $app "MediaLibraryActivity.java") -Raw
Assert-True ($mediaHomeText -match 'void homePaint\(' -and $mediaHomeText -match 'void homeStorage\(' -and $mediaHomeText -match 'void homeRooms\(' -and $mediaHomeText -match 'void homeRecent\(') "MediaLibraryHome holds the home dashboard"
Assert-True ($mediaText -match 'new MediaLibraryHome\(this\)' -and $mediaText -match 'home\.homePaint\(' -and $mediaText -notmatch 'private void homePaint\(') "MediaLibraryActivity draws home through MediaLibraryHome"
$mediaLines = (Get-Content (Join-Path $app "MediaLibraryActivity.java")).Count
Assert-True ($mediaLines -le 2200) "MediaLibraryActivity line count does not grow (found $mediaLines, cap 2200)"
Assert-True (-not (Test-Path (Join-Path $app "Glass.java"))) "glass blur layer is removed"
$extrasGlass = Get-Content (Join-Path $app "Extras.java") -Raw
Assert-True ($extrasGlass -notmatch 'glassOn' -and $extrasGlass -notmatch 'materialYou') "Extras has no glass or Material You switch"
$popText = Get-Content (Join-Path $app "Pop.java") -Raw
Assert-True ($popText -notmatch 'Glass\.' -and $popText -match 'Ui\.SURFACE_ALT, Ui\.STROKE, 20f' -and $popText -match 'Typeface\.SERIF') "Pop cards use the new serif card look and no blur"
Assert-True ($videoText -notmatch 'Glass\.bar\(') "player bars have no glass plate"
$settingsGlass = Get-Content (Join-Path $app "SettingsActivity.java") -Raw
Assert-True ($settingsGlass -notmatch 'setGlassOn' -and $settingsGlass -notmatch 'Glass blur on popups' -and $settingsGlass -notmatch 'Material You accent' -and $settingsGlass -notmatch 'DiagnosticsActivity') "Settings has no glass, Material You or diagnostics rows"

# 18. v1.181 toolbox: local zip install, Ask where to save, FileProvider for saved files.
$packText = Get-Content (Join-Path $app "PackInstaller.java") -Raw
Assert-True ($packText -match 'installLocalAsync' -and $packText -match 'LocalListener') "PackInstaller installs a local zip"
Assert-True ($packText -match 'unpackZip\(' -and $packText -match 'The package tried to write outside its folder') "local zip uses the safe unpack with the traversal guard"
Assert-True ($packText -match 'copyUri\(' -and $packText -match 'too large for a toolbox package') "local zip copy has a size cap"
Assert-True ($toolboxActivity -match 'ACTION_OPEN_DOCUMENT' -and $toolboxActivity -match 'lbl_install_from_file' -and $toolboxActivity -match 'installLocalAsync') "toolbox screen offers Install from file"
Assert-True ($toolboxActivity -match 'lbl_ask_where_to_save' -and $toolboxActivity -match 'Extras\.setToolboxAskSave') "toolbox screen has the Ask where to save switch"
$toolboxBridgeText2 = Get-Content (Join-Path $app "ToolboxBridge.java") -Raw
Assert-True ($toolboxBridgeText2 -match 'Extras\.toolboxAskSave\(host\)' -and $toolboxBridgeText2 -match 'onSaveResult\(') "ToolboxBridge routes saves through the picker when Ask where to save is on"
Assert-True ($toolboxWebText -match 'ACTION_CREATE_DOCUMENT' -and $toolboxWebText -match 'startSavePicker\(' -and $toolboxWebText -match 'onSaveResult\(resultCode, data\)') "toolbox host opens the create-document picker"
$extrasText2 = Get-Content (Join-Path $app "Extras.java") -Raw
Assert-True ($extrasText2 -match 'boolean toolboxAskSave\(' -and $extrasText2 -match 'setToolboxAskSave\(') "Extras stores the Ask where to save setting"
Assert-True ($xml -match 'androidx\.core\.content\.FileProvider' -and $xml -match 'com\.everythingmoe\.app\.files' -and $xml -match '@xml/file_paths') "manifest declares the FileProvider for saved files"
$filePaths = Join-Path $root "res/xml/file_paths.xml"
Assert-True (Test-Path $filePaths) "res/xml/file_paths.xml exists"
if (Test-Path $filePaths) {
    try {
        [xml](Get-Content $filePaths -Raw) | Out-Null
        Pass "res/xml/file_paths.xml is valid XML"
    } catch {
        Fail "res/xml/file_paths.xml is not valid XML: $($_.Exception.Message)"
    }
    $pathsText = Get-Content $filePaths -Raw
    Assert-True ($pathsText -match 'cache-path' -and $pathsText -match 'external-path') "file_paths.xml shares the save temp and the old Downloads folder"
}
$savedFilesText = Get-Content (Join-Path $app "SavedFiles.java") -Raw
Assert-True ($savedFilesText -match 'FileProvider\.getUriForFile' -and $savedFilesText -match '\.files') "SavedFiles builds content uris with the FileProvider"
Assert-True ($toolboxBridgeText2 -match 'SavedFiles\.uriFor\(host') "toolbox Open uses the FileProvider uri for old saved files"
    Assert-True ($buildText -match 'com\.everythingmoe\.app\.files') "build.ps1 rewrites the FileProvider authority per flavour"
    Assert-True ((Get-Content (Join-Path $root "proguard-rules.pro") -Raw) -match '-keep class androidx\.core\.content\.FileProvider') "proguard rules keep the FileProvider for R8"

# 19. Tests harness (v1.183 start): plain-Java tests and a pwsh-safe runner.
$testMainPath = Join-Path $root "tests/com/everythingmoe/app/TestMain.java"
Assert-True (Test-Path $testMainPath) "tests/com/everythingmoe/app/TestMain.java exists"
Assert-True (Test-Path (Join-Path $root "tests/com/everythingmoe/app/MediaFiles.java")) "tests include the MediaFiles stub"
$runnerPath = Join-Path $root "run-tests.ps1"
Assert-True (Test-Path $runnerPath) "run-tests.ps1 exists"
if (Test-Path $runnerPath) {
    $runnerText = Get-Content $runnerPath -Raw
    Assert-True ($runnerText -match '& \$javacCmd\.Source @compileArgs' -and $runnerText -match '& \$javaCmd\.Source @runArgs') "run-tests.ps1 passes arguments as splat arrays"
    Assert-True ($runnerText -notmatch '& \$\w+\.Source\s+"') "run-tests.ps1 has no comma argument list"
}
if (Test-Path $testMainPath) {
    $testText = Get-Content $testMainPath -Raw
    Assert-True ($testText -match 'MyFilesUtil\.isInside\(' -and $testText -match 'MyFilesUtil\.uniqueTarget\(') "tests cover MyFilesUtil"
    Assert-True ($testText -match 'RequireDigest\.verify\(') "tests cover RequireDigest"
    Assert-True ($testText -match 'UpdateNotes\.clean\(' -and $testText -match 'UpdateNotes\.sameVersion\(') "tests cover UpdateNotes"
    Assert-True ($testText -match 'CsvTable\.parse\(' -and $testText -match 'CsvTable\.join\(' -and $testText -match 'CsvTable\.isTable\(') "tests cover CsvTable"
}
Assert-True (Test-Path (Join-Path $app "RequireDigest.java")) "RequireDigest.java exists"
Assert-True ((Get-Content (Join-Path $app "Userscripts.java") -Raw) -match 'RequireDigest\.verify\(address, code\)') "Userscripts uses RequireDigest"
$checkLibsWf = Join-Path $root ".github/workflows/check-libs.yml"
Assert-True (Test-Path $checkLibsWf) "check-libs.yml workflow exists"
if (Test-Path $checkLibsWf) {
    $wfText = Get-Content $checkLibsWf -Raw
    Assert-True ($wfText -match 'schedule:' -and $wfText -match 'workflow_dispatch:' -and $wfText -match 'check-libs\.ps1' -and $wfText -match 'check-advisories\.ps1') "check-libs.yml is weekly and runs hash and advisory checks"
}
$smokeWf = Join-Path $root ".github/workflows/smoke.yml"
if (Test-Path $smokeWf) {
    $smokeText = Get-Content $smokeWf -Raw
    Assert-True ($smokeText -match 'run-tests\.ps1' -and $smokeText -match 'check-advisories\.ps1') "smoke.yml runs the tests and advisory check"
}
$releaseWf = Join-Path $root ".github/workflows/build.yml"
if (Test-Path $releaseWf) {
    $releaseText = Get-Content $releaseWf -Raw
    Assert-True ($releaseText -notmatch '-SplitAbi' -and $releaseText -notmatch '-AppBundle' -and $releaseText -notmatch 'EverythingMoe-abi' -and $releaseText -notmatch 'EverythingMoeLite-abi' -and $releaseText -notmatch '\.aab' -and $releaseText -match 'EverythingMoe\.apk' -and $releaseText -match 'EverythingMoeLite\.apk' -and $releaseText -match 'release-notes/\$tag\.md' -and $releaseText -match '--notes-file' -and $releaseText -match 'Added' -and $releaseText -match 'Removed') "release workflow publishes two universal APKs, content packs and curated notes"
}


# 20. v1.184: bench steps 2, 3, 4, 6, 7 (scans, adapters, R8, diagnostics, toys).
$manifestText = Get-Content (Join-Path $root "AndroidManifest.xml") -Raw
$scanText = Get-Content (Join-Path $app "Scan.java") -Raw
Assert-True ($scanText -match 'Bg\.single\(' -and $scanText -match 'generation\.incrementAndGet') "scans run off the UI thread and drop stale results"
Assert-True ((Get-Content (Join-Path $app "MyFilesActivity.java") -Raw) -match 'entryScan\.start\(' -and (Get-Content (Join-Path $app "MediaLibraryActivity.java") -Raw) -match 'search\.postDelayed\(searchTick, SEARCH_DELAY_MS\)') "file scans use Scan and search is debounced"
Assert-True ($rules -match '(?m)^-optimizationpasses 5\s*$' -and (Get-Content (Join-Path $root "build.ps1") -Raw) -match '"--release",\s*"8"') "R8 runs with five optimization passes"
$catalogText = Get-Content (Join-Path $app "Catalog.java") -Raw
Assert-True ($catalogText -match 'static String audit\(Context context\)' -and $catalogText -match 'Missing name or url' -and $catalogText -match 'Repeated urls') "Catalog.audit reports catalog health"
$diagPath = Join-Path $app "DiagnosticsActivity.java"
Assert-True (-not (Test-Path $diagPath)) "DiagnosticsActivity.java is removed"
Assert-True ($manifestText -notmatch 'DiagnosticsActivity' -and (Get-Content (Join-Path $app "SettingsActivity.java") -Raw) -notmatch 'DiagnosticsActivity') "diagnostics screen and command palette are gone from Settings and the manifest"
$extrasAll = Get-Content (Join-Path $app "Extras.java") -Raw
Assert-True ($extrasAll -notmatch 'materialYou' -and (Get-Content (Join-Path $app "Themes.java") -Raw) -notmatch 'system_accent1_400') "Material You accent is removed"
Assert-True ($manifestText -match 'android\.intent\.action\.SEND' -and (Get-Content (Join-Path $app "HomeActivity.java") -Raw) -match 'private boolean handleShare\(\)') "HomeActivity is an ACTION_SEND text share target"
Assert-True ((Test-Path (Join-Path $app "QuickWidget.java")) -and (Test-Path (Join-Path $root "res/layout/widget_quick.xml")) -and (Test-Path (Join-Path $root "res/xml/widget_quick.xml")) -and $manifestText -match 'com\.everythingmoe\.app\.QuickWidget' -and $manifestText -match 'APPWIDGET_UPDATE') "home screen widget provider, layout and manifest entry exist"
Assert-True ((Test-Path (Join-Path $app "BrowserReader.java")) -and (Get-Content (Join-Path $app "BrowserActivity.java") -Raw) -match 'BrowserReader\.script\(\)' -and (Get-Content (Join-Path $app "BrowserActivity.java") -Raw) -match 'Reader mode') "browser menu has Reader mode"
Assert-True ((Get-Content (Join-Path $app "BrowserTabs.java") -Raw) -match 'String dump\(\)' -and (Get-Content (Join-Path $app "BrowserTabs.java") -Raw) -match 'void restore\(String raw\)' -and $extrasAll -match 'savedTabs' -and (Get-Content (Join-Path $app "BrowserActivity.java") -Raw) -match 'tabs\.restore\(savedTabs\)' -and (Get-Content (Join-Path $app "BrowserActivity.java") -Raw) -match 'Extras\.setSavedTabs') "open browser tabs are saved and restored"
Assert-True ((Get-Content (Join-Path $app "PdfToolsActivity.java") -Raw) -match 'op\.equals\("merge"\)' -and (Get-Content (Join-Path $app "PdfToolsActivity.java") -Raw) -match 'Extract pages \(split\)') "PDF tools cover batch merge and split"
Assert-True ((Get-Content (Join-Path $app "Photos.java") -Raw) -match 'void shareMany\(' -and (Get-Content (Join-Path $app "Photos.java") -Raw) -match 'void deleteMany\(' -and (Get-Content (Join-Path $app "Photos.java") -Raw) -match 'void setFavourite\(Activity activity, List<Long> ids') "photo batch actions cover share, delete and favourite"

$routeText = Get-Content (Join-Path $app "AudioRoute.java") -Raw
Assert-True ($routeText -match 'TYPE_WIRED_HEADSET' -and $routeText -match 'TYPE_BLUETOOTH_A2DP' -and $routeText -match 'TYPE_USB_HEADSET' -and $routeText -match 'registerAudioDeviceCallback') "AudioRoute detects wired, Bluetooth and USB audio devices"
$audioEngineText = Get-Content (Join-Path $app "AudioEngine.java") -Raw
$eqEngineText = Get-Content (Join-Path $app "EqEngine.java") -Raw
Assert-True ($eqEngineText -match 'final class EqEngine' -and $eqEngineText -match 'Biquad\[\]' -and $eqEngineText -match 'float\[\] gainsDb' -and $eqEngineText -match 'void process\(byte\[\] samples') "EqEngine is the app's own biquad equalizer"
Assert-True ($eqEngineText -notmatch 'android\.media\.audiofx') "EqEngine uses no platform audio effect"
Assert-True ($audioEngineText -match 'private final EqEngine eq' -and $audioEngineText -match 'eq\.process\(samples, from, pcm\.remaining\(\)\)' -and $audioEngineText -notmatch 'new Equalizer\(' -and $audioEngineText -notmatch 'new BassBoost\(' -and $audioEngineText -notmatch 'new Virtualizer\(') "AudioEngine runs the equalizer natively in the app"
Assert-True ((Get-Content (Join-Path $app "AudioFx.java") -Raw) -match 'AudioRoute\.external' -and (Get-Content (Join-Path $app "EqualizerActivity.java") -Raw) -match 'AudioRoute\.watch') "equalizer is route aware"
$menusText = Get-Content (Join-Path $app "VideoMenus.java") -Raw
$subsText2 = Get-Content (Join-Path $app "VideoSubtitles.java") -Raw
Assert-True ($menusText -match 'void positionMenu\(' -and $menusText -match 'Move up' -and $menusText -match 'Move down' -and $subsText2 -match 'lift:' -and $subsText2 -match 'setTranslationY\(-Ui\.dp\(host, host\.subtitleLift') "subtitles can be moved up and down and the position is saved"
$buildYmlText = Get-Content (Join-Path $root ".github/workflows/build.yml") -Raw
Assert-True ($buildYmlText -notmatch 'mapping-full\.txt' -and $buildYmlText -notmatch 'mapping-lite\.txt' -and $buildYmlText -match 'lists\.zip' -and $buildYmlText -match 'lists-manifest\.json') "release drops mapping files and keeps the block list pack"


Assert-True (-not (Test-Path (Join-Path $app "PlayerPopups.java"))) "PlayerPopups is removed"
Assert-True ((Get-Content (Join-Path $app "VideoMenus.java") -Raw) -match 'Menus\.sheet\(host' -and (Get-Content (Join-Path $app "VideoMenus.java") -Raw) -notmatch 'PlayerPopups' -and (Get-Content (Join-Path $app "VideoPlayerActivity.java") -Raw) -notmatch 'PlayerPopups' -and (Get-Content (Join-Path $app "MusicPlayerActivity.java") -Raw) -match 'Menus\.sheet\(this' -and (Get-Content (Join-Path $app "MusicPlayerActivity.java") -Raw) -notmatch 'PlayerPopups') "video and audio players use the shared Menus popups"
$menusLook = Get-Content (Join-Path $app "Menus.java") -Raw
Assert-True ($menusLook -match 'MyFilesArt\.CHECK' -and $menusLook -match 'Ui\.SURFACE_ALT, Ui\.STROKE, 20f' -and $menusLook -match 'Typeface\.SERIF' -and $menusLook -match 'private static View divider\(Context context\)') "Menus popups use the serif My Files card look"
$downloadsLook = Get-Content (Join-Path $app "DownloadsActivity.java") -Raw
Assert-True ($downloadsLook -match 'addMediaDownloader\(page\)' -and $downloadsLook -match 'addDownloadOptions\(page\)' -and $downloadsLook -match 'content\.addView\(speed\)' -and $downloadsLook -match 'pickConnections\(\)') "Download manager keeps the media downloader, the connections card and the new options"


$uiGlassText = Get-Content (Join-Path $app "Ui.java") -Raw
Assert-True ($uiGlassText -match 'Dark mode is always the AMOLED look' -and $uiGlassText -match 'return new ColorDrawable\(0xFF000000\);') "dark mode background is AMOLED black in every effect"
Assert-True ($uiGlassText -match 'Liquid Glass after Backdrop and Glassy UI' -and $uiGlassText -match 'GradientDrawable prism' -and $uiGlassText -match 'LayerDrawable layers = new LayerDrawable\(new Drawable\[\]\{shape, sheen, prism\}\)') "liquid glass has a lit rim, top sheen and prism line in light and dark"


$myFilesViewsText = Get-Content (Join-Path $app "MyFilesViews.java") -Raw
$myFilesOrderPath = Join-Path $app "MyFilesOrder.java"
Assert-True (Test-Path $myFilesOrderPath) "MyFilesOrder.java exists"
Assert-True ((Get-Content (Join-Path $app "MyFilesActivity.java") -Raw) -match 'title is smaller and' -and (Get-Content (Join-Path $app "MyFilesActivity.java") -Raw) -match 'titleRow.setPadding' -and (Get-Content (Join-Path $app "MyFilesActivity.java") -Raw) -match 'serif\(screen == SC_HOME \? "My Files" : "Recents", 22f') "My Files title sits below the icons and is smaller"
Assert-True ($myFilesViewsText -match 'A clear gap after the two storage boxes' -and $myFilesViewsText -match 'MyFilesOrder\.order\(host\)' -and $myFilesViewsText -match 'setOnLongClickListener' -and $myFilesViewsText -match 'MyFilesOrder\.swap\(host, pendingSwap, id\)') "My Files home boxes have a gap and swap on long press"
$wifiShareText = Get-Content (Join-Path $app "WifiShareActivity.java") -Raw
Assert-True ($wifiShareText -match 'SessionCert\.context\(ip\)' -and $wifiShareText -match 'https://' -and $wifiShareText -notmatch 'wifishare\.p12' -and $wifiShareText -notmatch 'CERT_PASS' -and -not (Test-Path (Join-Path $root "assets/wifishare.p12"))) "Wi-Fi file transfer runs over HTTPS with a fresh certificate for each session"
Assert-True ($wifiShareText -match 'Extras\.wifiShareOn\(this\)' -and $wifiShareText -match '49152 \+ random\.nextInt' -and $wifiShareText -match 'name\.startsWith\("wlan"\)') "Wi-Fi file transfer is off by default, checks Wi-Fi and picks a new port"
Assert-True ($wifiShareText -match 'PICK_FILES' -and $wifiShareText -match 'PICK_FOLDER' -and $wifiShareText -match 'importTree\(' -and $wifiShareText -match 'Show full internal and external storage' -and $wifiShareText -match 'AllFiles\.cardRoot\(this\)') "Wi-Fi file transfer can pick files and folders and show internal and external storage"
Assert-True ($wifiShareText -notmatch 'MAX_IMPORT_FILES' -and $wifiShareText -notmatch 'MAX_IMPORT_BYTES' -and $wifiShareText -notmatch 'MAX_IMPORT_DEPTH' -and $wifiShareText -match 'with no count, size or depth cap' -and $wifiShareText -match 'copyFile\(' -and $wifiShareText -match 'file\.delete\(\)' -and $wifiShareText -match 'static String safeName\(') "folder import has no cap, keeps safe names and removes failed copies"
Assert-True ($wifiShareText -match 'Intent\.ACTION_VIEW' -and $wifiShareText -match 'Open in browser' -and $wifiShareText -match 'Proceed / Visit this site once') "the HTTPS address opens in the browser in one tap and explains the warning"
$extrasShare = Get-Content (Join-Path $app "Extras.java") -Raw
Assert-True ($extrasShare -match 'wifiShareOn' -and $extrasShare -match 'wifiShareFull') "Extras stores the Wi-Fi transfer switches"
$settingsMgr = Get-Content (Join-Path $app "SettingsActivity.java") -Raw
Assert-True ($settingsMgr -match 'ManagerUi\.managerRow\(this, ManagerUi\.WIFI, "Wi-Fi file transfer"' -and $settingsMgr -match 'ManagerUi\.managerRow\(this, ManagerUi\.DOWNLOADS, "Download manager"') "Settings shows Wi-Fi file transfer with the same manager row as Download manager"

$dlOptions = Get-Content (Join-Path $app "DownloadsActivity.java") -Raw
$settingsNow = Get-Content (Join-Path $app "SettingsActivity.java") -Raw
Assert-True ($dlOptions -match 'addDownloadOptions\(page\)' -and $dlOptions -match 'Download on Wi-Fi only' -and $dlOptions -match 'Torrent download limit' -and $dlOptions -match 'Torrent upload limit' -and $dlOptions -match 'Seed after download' -and $dlOptions -match 'Extras\.setWifiOnly\(DownloadsActivity\.this, on\)' -and $dlOptions -match 'Extras\.setTorrentDownLimit\(' -and $dlOptions -match 'Extras\.setTorrentUpLimit\(' -and $dlOptions -match 'Extras\.setTorrentSeedMinutes\(') "Download manager screen holds Wi-Fi only, torrent limits and seed options"
Assert-True ($settingsNow -notmatch 'Download on Wi-Fi only' -and $settingsNow -notmatch 'Torrent download limit' -and $settingsNow -notmatch 'Torrent upload limit' -and $settingsNow -notmatch 'Seed after download' -and $settingsNow -match 'ManagerUi\.managerRow\(this, ManagerUi\.DOWNLOADS, "Download manager"' -and $settingsNow -match 'ManagerUi\.managerRow\(this, ManagerUi\.WIFI, "Wi-Fi file transfer"') "Settings Downloads section keeps only the two manager links"
Assert-True ($settingsNow -notmatch 'section\("Browser"\)' -and $settingsNow -notmatch 'Extras\.setFullScreenBar' -and $settingsNow -notmatch 'Extras\.setPipEnabled' -and $settingsNow -match 'ManagerUi\.managerRow\(this, ManagerUi\.PLAYBACK, "Playback manager"' -and $settingsNow -match 'ManagerUi\.managerRow\(this, ManagerUi\.UPDATES, "Update manager"' -and $settingsNow -match 'ManagerUi\.managerRow\(this, ManagerUi\.PRIVACY, "Privacy manager"' -and $settingsNow -match 'ManagerUi\.managerRow\(this, ManagerUi\.SECURITY, "App security manager"') "Settings removes Browser and opens the four new manager windows"
$playbackMgr = Get-Content (Join-Path $app "PlaybackManagerActivity.java") -Raw
Assert-True ($playbackMgr -match 'Picture-in-picture' -and $playbackMgr -match 'Allow notifications' -and $playbackMgr -match 'Picture-in-picture settings' -and $playbackMgr -match 'Full screen status bar') "Playback manager holds PiP, notifications, PiP settings and the full screen status bar"
$updateMgr = Get-Content (Join-Path $app "UpdateManagerActivity.java") -Raw
Assert-True ($updateMgr -match 'Install updates automatically' -and $updateMgr -match 'Check for updates' -and $updateMgr -match 'Installs from this app' -and ([regex]::Matches($updateMgr, 'AppUpdater\.check\(')).Count -eq 2) "Update manager has automatic updates, one update check and installer access"
$privacyMgr = Get-Content (Join-Path $app "PrivacyManagerActivity.java") -Raw
Assert-True ($privacyMgr -match 'Block screenshots' -and $privacyMgr -match 'All files access' -and $privacyMgr -match 'Clear cookies and site data' -and $privacyMgr -match 'Reset app settings') "Privacy manager holds screenshots, all files, cookies and reset"
$securityMgr = Get-Content (Join-Path $app "SecurityManagerActivity.java") -Raw
Assert-True ($securityMgr -match 'App lock' -and $securityMgr -match 'Pattern lock' -and $securityMgr -match 'PIN protection' -and $securityMgr -match 'Fingerprint' -and $securityMgr -match 'Lock settings') "App security manager holds the app security functions"
$managerUi = Get-Content (Join-Path $app "ManagerUi.java") -Raw
Assert-True ($managerUi -match 'managerName_' -and $managerUi -match 'Rename manager' -and $managerUi -match 'static String icon\(' -and $managerUi -match 'static View header\(' -and $managerUi -match 'edit\.setContentDescription\("Rename manager"\)') "Managers have unique icons and editable names in Settings and in their windows"
$wifiHeader = Get-Content (Join-Path $app "WifiShareActivity.java") -Raw
Assert-True ($wifiHeader -match 'ManagerUi\.header\(this, ManagerUi\.WIFI' -and $wifiHeader -match 'body\.setPadding\(Ui\.dp\(this, 16\)') "Wi-Fi file transfer uses the same header and margins as the other managers"

# 18. Audit hardening (v1.197): bridge address checks, Wi-Fi bind, lock cooldown, permission flow.
$netGuardText = Get-Content (Join-Path $app "NetGuard.java") -Raw
Assert-True ($netGuardText -match 'isSiteLocalAddress' -and $netGuardText -match 'blocked4' -and $netGuardText -match 'getAllByName') "NetGuard rejects local, private and reserved addresses"
$pinnedText = Get-Content (Join-Path $app "PinnedHttp.java") -Raw
Assert-True ($bridgeText -match 'PinnedHttp\.request\(' -and $bridgeText -match 'bridgeAllowed\(' -and $bridgeText -notmatch 'setInstanceFollowRedirects\(true\)' -and $pinnedText -match 'NetGuard\.resolve\(' -and $pinnedText -match 'NetGuard\.publicAddress\(' -and $pinnedText -match 'SSLPeerUnverifiedException') "userscript requests pin DNS, follow @connect and validate every redirect"
$wifiAudit = Get-Content (Join-Path $app "WifiShareActivity.java") -Raw
Assert-True ($wifiAudit -match 'createServerSocket\(tryPort, 16, InetAddress\.getByName\(ip\)\)') "Wi-Fi file transfer binds to the Wi-Fi address only"
$securityAudit = Get-Content (Join-Path $app "Security.java") -Raw
$lockAudit = Get-Content (Join-Path $app "LockActivity.java") -Raw
Assert-True ($securityAudit -match 'LOCKOUT_AFTER = 5' -and $securityAudit -match 'static long lockoutDelay' -and $lockAudit -match 'Security\.recordFailure\(' -and $lockAudit -match 'Security\.lockoutRemaining\(' -and $lockAudit -match 'Security\.clearFailures\(') "lock screen enforces a saved wait after five wrong tries"
$playerAudit = Get-Content (Join-Path $app "PlayerSettingsActivity.java") -Raw
Assert-True ($playerAudit -match 'POST_NOTIFICATIONS' -and $playerAudit -match 'onRequestPermissionsResult') "player settings requests notifications before background sound"
$engineAudit = Get-Content (Join-Path $app "Engine.java") -Raw
Assert-True ($engineAudit -match 'RECEIVER_NOT_EXPORTED') "headset receiver registers as not exported on Android 13+"
Assert-True ($buildText -match 'function Test-ApkLayout' -and $buildText -match 'resources\.arsc is compressed' -and $buildText -match 'Test-ApkLayout \$targetApk') "build rejects an APK whose resources.arsc or native libraries are compressed"

# 19. Security pass (v1.198): per-session TLS cert, SHA-256 KDFs, Google link limits, content access, Player settings path.
$sessionCertText = Get-Content (Join-Path $app "SessionCert.java") -Raw
Assert-True ($sessionCertText -match 'KeyPairGenerator' -and $sessionCertText -match 'SHA256withRSA' -and $sessionCertText -match 'PKCS12' -and $sessionCertText -match 'setKeyEntry' -and $sessionCertText -match '2, 5, 29, 17') "Wi-Fi session certificates are generated fresh with RSA, SHA-256 and the Wi-Fi IP SAN"
$kdfAudit = Get-Content (Join-Path $app "Kdf.java") -Raw
$backupAudit = Get-Content (Join-Path $app "Backup.java") -Raw
$envelopeAudit = Get-Content (Join-Path $app "BackupEnvelope.java") -Raw
Assert-True ($kdfAudit -match 'PBKDF2WithHmacSHA256' -and $kdfAudit -match 'PBKDF2WithHmacSHA1' -and $kdfAudit -match 'static byte\[\] manual\(' -and $kdfAudit -match 'LOCK_ROUNDS_SHA256 = 210000') "Kdf prefers SHA-256, keeps SHA-1 and has a manual SHA-256 fallback"
Assert-True ($securityAudit -match 'Kdf\.derive\(' -and $securityAudit -match 'pinKdf' -and $securityAudit -match 'patternKdf' -and $securityAudit -match 'recoveryKdf' -and $securityAudit -match 'verifyAndMigrate' -and $securityAudit -notmatch 'PBKDF2WithHmacSHA1') "lock hashes use Kdf, store a scheme marker and migrate after a correct entry"
Assert-True ($backupAudit -match 'BackupEnvelope\.seal' -and $backupAudit -match 'BackupEnvelope\.open' -and $backupAudit -notmatch 'PBKDF2WithHmacSHA1' -and $envelopeAudit -match 'MAGIC_SHA1' -and $envelopeAudit -match 'MAGIC_SHA256' -and $envelopeAudit -match 'Kdf\.SHA1' -and $envelopeAudit -match 'Kdf\.SHA256') "backups use the EMB2 SHA-256 envelope and still open old EMB1 files"
$googleAudit = Get-Content (Join-Path $app "GoogleConnectActivity.java") -Raw
Assert-True ($googleAudit -match 'shouldOverrideUrlLoading' -and $googleAudit -match 'googleHost\(' -and $googleAudit -match 'googleusercontent\.com' -and $googleAudit -match 'BrowserActivity\.class' -and $googleAudit -match 'return true;') "Google Connect keeps only Google HTTPS pages and sends other links to the browser"
$browserAudit = Get-Content (Join-Path $app "BrowserActivity.java") -Raw
Assert-True ($webSetupText -match 'setAllowContentAccess\(false\)' -and $browserAudit -notmatch 'setAllowContentAccess\(true\)' -and $browserAudit -match 'WebSetup\.base\(popup\)') "every WebView, including the main browser and its popup, turns content URL access off"
Assert-True ($playbackMgr -match 'Player settings' -and $playbackMgr -match 'PlayerSettingsActivity\.class' -and $playbackMgr -match 'Extras\.setBackgroundPlayback\(this, false\)') "Playback manager opens Player settings and clears background sound when permission is denied"
Assert-True ($playerAudit -match 'backgroundPlaybackStored' -and $playerAudit -match 'Extras\.setBackgroundPlayback\(this, false\)') "Player settings reconciles the background switch and stored value when notifications are off"
$testText = Get-Content $testMainPath -Raw
Assert-True ($testText -match 'Kdf\.derive\(' -and $testText -match 'Kdf\.manual\(' -and $testText -match 'BackupEnvelope\.open\(' -and $testText -match 'SessionCert\.certificate\(' -and $testText -match 'SessionCert\.context\(' -and $testText -match 'ConnectRules\.allows\(' -and $testText -match 'NetGuard\.resolve\(' -and $testText -match 'ZipAes\.open\(') "tests cover Kdf, BackupEnvelope, SessionCert, ConnectRules, NetGuard and ZipAes"
$userscriptsAudit = Get-Content (Join-Path $app "Userscripts.java") -Raw
$connectAudit = Get-Content (Join-Path $app "ConnectRules.java") -Raw
Assert-True ($userscriptsAudit -match '"connect"' -and $userscriptsAudit -match 'connectAllowed\(' -and $connectAudit -match 'static boolean allows\(' -and $connectAudit -match '"self"') "userscript GM requests follow the @connect allowlist"
$archivesAudit = Get-Content (Join-Path $app "Archives.java") -Raw
$zipAesAudit = Get-Content (Join-Path $app "ZipAes.java") -Raw
$reportAudit = Get-Content (Join-Path $app "ArchiveReport.java") -Raw
Assert-True ($archivesAudit -match 'ZipAes\.open\(' -and $archivesAudit -match 'interface Problems' -and $zipAesAudit -match 'PBKDF2|Kdf\.derive' -and $zipAesAudit -match 'HmacSHA1' -and $fvText -match 'ArchiveReport\.done\(' -and $reportAudit -match 'could not be read') "archives decode WinZip AES and report skipped entries"
$pdfAAudit = Get-Content (Join-Path $app "PdfA.java") -Raw
$pdfKitAudit = Get-Content (Join-Path $app "PdfKit.java") -Raw
$pdfToolsAudit = Get-Content (Join-Path $app "PdfToolsActivity.java") -Raw
Assert-True (Test-Path (Join-Path $root "assets/sRGB-v2-micro.icc")) "sRGB ICC profile asset exists"
Assert-True ($pdfAAudit -match 'PDOutputIntent' -and $pdfAAudit -match 'pdfaid:part' -and $pdfAAudit -match 'pdfaid:conformance' -and $pdfAAudit -match 'getDocument\(\)\.setVersion\(1\.7f\)' -and $pdfToolsAudit -match 'PdfA\.archive\(' -and $pdfKitAudit -notmatch 'if \(rotation == 0\)' -and $pdfKitAudit -match 'tp\.getX\(\)' -and $pdfKitAudit -match 'tp\.getY\(\)') "PDF archive adds PDF/A-2b markers and redaction covers rotated pages"

# 20. Offline calls (v1.200-v1.203): Air features on the home row, profile sync, chat backup, chat head. Video drop, delete chat, trusted reconnect and background keep.
foreach ($callFile in @("CallActivity.java", "CallSession.java", "CallManager.java", "CallCastService.java", "CallFloatService.java", "CallKeepService.java", "CallHeads.java", "CallNotify.java", "CallOwner.java", "CallMp4.java", "CallUtil.java", "CallBackup.java")) {
    Assert-True (Test-Path (Join-Path $app $callFile)) "$callFile exists"
}
foreach ($callIcon in @("ic_call.xml", "ic_vc.xml", "ic_att.xml", "ic_mic.xml", "ic_snd.xml", "ic_cm.xml", "ic_chat.xml", "ic_person.xml", "ic_float.xml", "ic_find.xml", "call_photo.xml", "call_gallery.xml", "call_video.xml", "call_file.xml", "call_screen.xml")) {
    Assert-True (Test-Path (Join-Path $root "res/drawable/$callIcon")) "call icon $callIcon exists"
}
$manifestCall = Get-Content (Join-Path $root "AndroidManifest.xml") -Raw
Assert-True ($manifestCall -match 'NEARBY_WIFI_DEVICES' -and $manifestCall -match 'RECORD_AUDIO' -and $manifestCall -match 'android.permission.CAMERA' -and $manifestCall -match 'SYSTEM_ALERT_WINDOW' -and $manifestCall -match 'FOREGROUND_SERVICE_MEDIA_PROJECTION' -and $manifestCall -match 'com\.everythingmoe\.app\.CallActivity' -and $manifestCall -match 'com\.everythingmoe\.app\.CallCastService' -and $manifestCall -match 'com\.everythingmoe\.app\.CallFloatService' -and $manifestCall -match 'com\.everythingmoe\.app\.CallKeepService') "manifest declares the offline call permissions and components"
Assert-True ($homeText -match 'ic_offline[\s\S]{0,900}ic_call[\s\S]{0,1200}ic_settings' -and $homeText -match 'CallActivity\.class') "Home has the Call button right after Offline files and before Settings"
$callSessionText = Get-Content (Join-Path $app "CallSession.java") -Raw
Assert-True ($callSessionText -match 'PORT = 8988' -and $callSessionText -match 'secp256r1' -and $callSessionText -match 'AES/GCM/NoPadding' -and $callSessionText -match 'em_call_history' -and $callSessionText -match 'writeInt\(cipherBytes\.length \+ 12\)' -and $callSessionText -match 'senderHost \+ ":" \+ seq' -and $callSessionText -match '\(byte\) 66' -and $callSessionText -match '\(byte\) 67' -and $callSessionText -match '\(byte\) 69' -and $callSessionText -match '\(byte\) 83' -and $callSessionText -match '\(byte\) 87' -and $callSessionText -match 'pairToken\(' -and $callSessionText -match 'onIncoming\(' -and $callSessionText -match 'pendingDir') "CallSession keeps the Air wire protocol, encryption and offline queue"
$callManagerText = Get-Content (Join-Path $app "CallManager.java") -Raw
Assert-True ($callManagerText -match 'MODE_IN_COMMUNICATION' -and $callManagerText -match 'Camera\.open' -and $callManagerText -match 'new CallMp4' -and $callManagerText -match 'AudioRecord' -and $callManagerText -match 'AudioTrack' -and $callManagerText -match 'send\(\x27P\x27' -and $callManagerText -match 'sendVideo\(' -and $callManagerText -match 'remoteBusy' -and $callManagerText -match 'getPreviewSize\(\)' -and $callManagerText -match 'incomingCall' -and $callManagerText -match 'CallNotify' -and $callManagerText -match 'send\(\x27R\x27') "CallManager carries audio, video, call controls and recording"
$callActivityText = Get-Content (Join-Path $app "CallActivity.java") -Raw
Assert-True ($callActivityText -match 'TYPE_APPLICATION_OVERLAY' -and $callActivityText -match 'createScreenCaptureIntent' -and $callActivityText -match 'MediaStore\.Downloads' -and $callActivityText -match 'MediaRecorder' -and $callActivityText -match 'voice_' -and $callActivityText -notmatch 'Creator key' -and $callActivityText -notmatch 'CallOwner\.load' -and $callActivityText -match 'setBlocked\(' -and $callActivityText -match 'confirmDeleteChat\(' -and $callActivityText -match 'autoReconnectIfNeeded\(' -and $callActivityText -match 'linkOptions\(' -and $callActivityText -match 'scheduleBackgroundStop\(' -and $callActivityText -match 'CallKeepService') "CallActivity has screen share, camera, files, voice, profile, blocking and export, without the creator key card"
$callBackupText = Get-Content (Join-Path $app "CallBackup.java") -Raw
Assert-True ($callSessionText -match 'Profiles\.name\(app\)' -and $callSessionText -match 'Profiles\.photoFile\(app\)' -and $callSessionText -match 'syncProfileFromApp' -and $callSessionText -match 'recentChatId\(' -and $callSessionText -match 'peerPicture\.delete\(\)' -and $callActivityText -match 'Synced with Google account' -and $callActivityText -match 'Profiles\.copyPhoto' -and $callActivityText -match 'refreshHeads\(') "offline profile follows the app and Google account profile, including chat heads"
$backupText = Get-Content (Join-Path $app "Backup.java") -Raw
Assert-True ($backupText -match 'CallBackup\.snapshot' -and $backupText -match 'CallBackup\.restore' -and $callBackupText -match 'sealText' -and $callBackupText -match 'unsealText' -and $callBackupText -match 'pk_' -and $callSessionText -match 'deleteChat\(' -and $callSessionText -match 'DriveSync\.autosave' -and $callActivityText -match 'Sync\.autosave\(this\)' -and $callActivityText -match 'DriveSync\.autosave\(this\)') "Backup and sync keeps and restores offline chats and encrypted pairing keys"
Assert-True ($callActivityText -match 'bubbleUp\(\)' -and $callActivityText -match 'expandBubble\(\)' -and $callActivityText -match 'floatAsChatHead\(\)' -and $callActivityText -match 'addChatHead\(' -and $callActivityText -match 'openChatHead\(' -and $callActivityText -match 'refreshHeads\(' -and $callActivityText -match 'Chat head' -and $callActivityText -match '"Chats"' -and $callActivityText -match 'FLAG_NOT_FOCUSABLE' -and $callActivityText -match 'teardownOverlay\(\)') "floating chat opens a window and chat heads per chat"
Assert-True ($callSessionText -match 'pendingVideo' -and $callSessionText -match 'videoLock' -and $callSessionText -match 'MAX_FRAME - 64' -and $callManagerText -match 'getPreviewSize\(\)' -and $callManagerText -match 'compressToJpeg' -and $callActivityText -match 'MediaFile\.isVideo\(entry\.name\)' -and $callActivityText -match 'FileOpen\.open\(this, Uri\.fromFile\(file\)') "video calls use a latest-frame sender and shared videos open in the app player"
Assert-True ($callActivityText -match 'AUTO_RETRY_MS = 15000L' -and $callActivityText -match 'scheduleAutoRetry\(' -and $callActivityText -match 'cancelAutoRetry\(' -and $callActivityText -match '!resumed \|\| floating \|\| autoAttempting' -and $callActivityText -match 'session\.verify\(true\)') "auto reconnect retries every 15 seconds in the background and accepts a trusted code at once"
$callKeepText = Get-Content (Join-Path $app "CallKeepService.java") -Raw
$callHeadsText = Get-Content (Join-Path $app "CallHeads.java") -Raw
Assert-True ($callSessionText -match 'void setListener\(Listener listener\)' -and $callSessionText -match 'closeManually\(\)' -and $callSessionText -match 'manualClose\(\)' -and $callActivityText -match 'CallKeepService\.session\(\)' -and $callActivityText -match 'CallKeepService\.handoff\(this, session, unread\)' -and $callActivityText -match 'CallKeepService\.attach\(this, session\)' -and $callActivityText -match 'session\.closeManually\(\)') "the session moves between the call screen and the keep service, and manual disconnect stops the retry"
Assert-True ($callKeepText -match 'implements CallSession\.Listener' -and $callKeepText -match 'static void handoff\(' -and $callKeepText -match 'static void attach\(' -and $callKeepText -match 'static CallSession session\(\)' -and $callKeepText -match 'ACTION_CLOSE' -and $callKeepText -match 'FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE' -and $callKeepText -match 'onTaskRemoved\(' -and $callKeepText -match 'CallNotify\.message\(' -and $callKeepText -match 'CallNotify\.incomingCall\(' -and $callKeepText -match 'heads\.add\(session, id, 1\)' -and $callKeepText -match 'scheduleRetry\(1800L\)') "the keep service owns the link, notifications, chat heads and reconnect after the screen closes"
Assert-True ($callHeadsText -match 'TYPE_APPLICATION_OVERLAY' -and $callHeadsText -match 'void restore\(CallSession session' -and $callHeadsText -match 'void refresh\(CallSession session\)' -and $callHeadsText -match 'void removeAll\(\)' -and $callHeadsText -match 'CallNotify\.EXTRA_PEER' -and $callHeadsText -match 'storedPhoto\(' -and $callHeadsText -match 'new message') "chat heads live in the keep service with photo, unread badge and tap to open the chat"
Assert-True ($callManagerText -match 'wantAccept' -and $callManagerText -match 'wantDecline' -and $callManagerText -match 'void decline\(\)' -and $callActivityText -match 'calls\.decline\(\)' -and $callActivityText -match 'CallNotify\.clearIncoming\(this\)') "accept and decline from a notification work before the ring signal reaches the call manager"
$driveAuthText = Get-Content (Join-Path $app "DriveAuth.java") -Raw
$driveApiText = Get-Content (Join-Path $app "DriveApi.java") -Raw
$driveSyncText = Get-Content (Join-Path $app "DriveSync.java") -Raw
Assert-True ($driveAuthText -match 'auth/drive\.file' -and $driveAuthText -notmatch 'drive\.appdata' -and $driveAuthText -match 'scopeOk\(' -and $driveApiText -match 'application/vnd\.google-apps\.folder' -and $driveApiText -match 'FOLDER = "EverythingMoe"' -and $driveApiText -notmatch 'appDataFolder' -and $driveSyncText -match 'DriveAuth\.scopeOk' -and $driveSyncText -match 'EverythingMoe folder') "Drive backup writes to a visible EverythingMoe folder with the drive.file scope"
$versionNow = ([xml](Get-Content (Join-Path $root "AndroidManifest.xml") -Raw)).manifest.GetAttribute("versionName", "http://schemas.android.com/apk/res/android")
$notesNow = Join-Path $root ("release-notes/v" + $versionNow + ".md")
$notesText = if (Test-Path $notesNow) { Get-Content $notesNow -Raw } else { "" }
Assert-True ((Test-Path $notesNow) -and ($notesText -match '\*\*Added\*\*') -and ($notesText -match '\*\*Fixed\*\*') -and ($notesText -match '\*\*Removed\*\*') -and ($notesText -match '\*\*Unchanged\*\*')) "release notes for the current version use Added, Fixed, Removed and Unchanged"
Assert-True ($managerUi -match 'STORAGE\.equals\(id\)' -and $managerUi -match 'BACKUP\.equals\(id\)' -and $managerUi -match 'CALL\.equals\(id\)' -and $managerUi -match 'R\.drawable\.ic_edit' -and $managerUi -match 'ImageView editIcon') "Storage, Backup and Call have their own icons and the edit button uses the new pencil"
Assert-True ($settingsNow -match 'ManagerUi\.managerRow\(this, ManagerUi\.STORAGE' -and $settingsNow -match 'ManagerUi\.managerRow\(this, ManagerUi\.BACKUP') "Settings shows Storage and Backup as editable manager rows with their icons"
$storageHeaderText = Get-Content (Join-Path $app "StorageActivity.java") -Raw
$backupHeaderText = Get-Content (Join-Path $app "BackupActivity.java") -Raw
Assert-True ($storageHeaderText -match 'ManagerUi\.header\(this, ManagerUi\.STORAGE' -and $backupHeaderText -match 'ManagerUi\.header\(this, ManagerUi\.BACKUP') "Storage and Backup windows use the same icon and editable name header"
Assert-True ($testText -match 'CallUtil\.safeName\(' -and $testText -match 'CallUtil\.unique\(') "tests cover the offline call name helpers"
Assert-True ($callActivityText -match 'new LinearLayout\.LayoutParams\(0, dp\(1\), 1f\)' -and $callActivityText -notmatch 'dragBar\.addView\(new View\(this\), weight\(1f\)\)') "the float chat drag bar keeps one row height so the chat content is visible"

$commandsV1209 = Get-Content (Join-Path $app "Commands.java") -Raw
$quickV1209 = Get-Content (Join-Path $app "QuickActions.java") -Raw
$netV1209 = Get-Content (Join-Path $app "NetTools.java") -Raw
$assistantV1209 = Get-Content (Join-Path $app "AssistantActivity.java") -Raw
$toolsV1209 = Get-Content (Join-Path $app "ToolsActivity.java") -Raw
$bgV1209 = Get-Content (Join-Path $app "Bg.java") -Raw
$manifestV1209 = Get-Content (Join-Path $root "AndroidManifest.xml") -Raw
Assert-True ($commandsV1209 -match 'static Command parse\(String input\)' -and $commandsV1209 -notmatch 'import android\.') "Commands.java parses spoken commands with plain Java only"
Assert-True ($quickV1209 -match 'setTorchMode' -and $quickV1209 -match 'AlarmClock\.ACTION_SET_TIMER' -and $quickV1209 -match 'AlarmClock\.ACTION_SET_ALARM' -and $quickV1209 -match 'STREAM_MUSIC' -and $quickV1209 -match 'queryIntentActivities' -and $quickV1209 -match 'BATTERY_PROPERTY_CAPACITY') "QuickActions covers torch, battery, volume, timer, alarm and open app"
Assert-True ($netV1209 -match '6 \+ 16 \* 6' -and $netV1209 -match 'setBroadcast\(true\)' -and $netV1209 -match 'Bg\.NET\.execute' -and $netV1209 -match 'CONNECT_TIMEOUT_MS') "NetTools sends Wake on LAN and scans the local network through Bg.NET"
Assert-True ($bgV1209 -match 'ExecutorService NET = pool\(24, "em-net"\)') "Bg owns the network scan pool"
Assert-True ($assistantV1209 -match 'RecognizerIntent\.ACTION_RECOGNIZE_SPEECH' -and $assistantV1209 -match 'new TextToSpeech\(' -and $assistantV1209 -match 'Commands\.parse\(' -and $assistantV1209 -match 'NetTools\.scan\(' -and $assistantV1209 -match 'NetTools\.wakeOnLan\(') "AssistantActivity runs text and voice commands and shows scan results"
Assert-True ($manifestV1209 -match 'com\.everythingmoe\.app\.AssistantActivity' -and $toolsV1209 -match 'AssistantActivity\.class' -and $toolsV1209 -match 'R\.string\.tools_quick_title' -and $toolsV1209 -match 'R\.string\.tools_quick_sub' -and $toolsV1209 -match 'R\.string\.tools_quick_open') "AssistantActivity is registered and Tools opens it"
$stringsV1209 = [xml](Get-Content (Join-Path $root "res/values/strings.xml") -Raw)
$namesV1209 = @($stringsV1209.resources.string | ForEach-Object { $_.name })
$bnV1209 = [xml](Get-Content (Join-Path $root "res/values-bn/strings.xml") -Raw)
$bnNamesV1209 = @($bnV1209.resources.string | ForEach-Object { $_.name })
$needV1209 = @("tools_quick_title", "assistant_title", "assistant_torch", "assistant_set_timer", "assistant_scan", "assistant_reply_alarm", "assistant_reply_wake_ok")
Assert-True ((@($needV1209 | Where-Object { $namesV1209 -notcontains $_ })).Count -eq 0 -and (@($needV1209 | Where-Object { $bnNamesV1209 -notcontains $_ })).Count -eq 0) "v1.209 assistant strings exist in English and Bangla"
Assert-True ($testText -match 'Commands\.parse\("torch on"\)' -and $testText -match 'Commands\.normalizeMac' -and (Get-Content (Join-Path $root "run-tests.ps1") -Raw) -match 'Commands\.java') "tests cover the command parser and run-tests compiles Commands.java"

$aiManagerV1210 = Get-Content (Join-Path $app "AiManagerActivity.java") -Raw
$aiChatUiV1210 = Get-Content (Join-Path $app "AiChatActivity.java") -Raw
$aiConfigV1210 = Get-Content (Join-Path $app "AiConfig.java") -Raw
$aiClientV1210 = Get-Content (Join-Path $app "AiClient.java") -Raw
$aiChatV1210 = Get-Content (Join-Path $app "AiChat.java") -Raw
$aiActionsV1210 = Get-Content (Join-Path $app "AiActions.java") -Raw
$floatingV1210 = Get-Content (Join-Path $app "FloatingAiService.java") -Raw
$pilotV1210 = Get-Content (Join-Path $app "PilotService.java") -Raw
$managerUiV1210 = Get-Content (Join-Path $app "ManagerUi.java") -Raw
$settingsV1210 = Get-Content (Join-Path $app "SettingsActivity.java") -Raw
$manifestV1210 = Get-Content (Join-Path $root "AndroidManifest.xml") -Raw
Assert-True ($managerUiV1210 -match 'static final String AI = "ai"' -and $settingsV1210 -match 'ManagerUi\.AI' -and $settingsV1210 -match 'AiManagerActivity\.class') "Settings has an AI manager row with its own symbol"
$toolsV1210 = Get-Content (Join-Path $app "ToolsActivity.java") -Raw
$aiHomeV1211 = Get-Content (Join-Path $app "AiHomeActivity.java") -Raw
$aiKeysV1211 = Get-Content (Join-Path $app "AiKeys.java") -Raw
$aiChatsV1211 = Get-Content (Join-Path $app "AiChats.java") -Raw
Assert-True ($toolsV1210 -match 'FloatingAiService' -and $toolsV1210 -match 'AiChatActivity\.class' -and $toolsV1210 -match 'ACTION_MANAGE_OVERLAY_PERMISSION' -and $aiHomeV1211 -match 'ACTION_ACCESSIBILITY_SETTINGS' -and $aiKeysV1211 -match 'SecretBox\.seal') "the AI tools control the bubble, the agent, chat and the keys"
Assert-True ($aiConfigV1210 -match 'SecretBox\.seal' -and $aiConfigV1210 -match 'apiKey' -and $aiConfigV1210 -match 'PilotService\.connected\(\)') "the AI key is sealed and the system prompt lists the agent commands only when connected"
Assert-True ($aiClientV1210 -match 'chat/completions' -and $aiClientV1210 -match 'Authorization' -and $aiClientV1210 -match 'postLocalHttp' -and $aiClientV1210 -match 'isSiteLocalAddress') "the AI client calls OpenAI-compatible endpoints and allows plain HTTP only for a local server"
Assert-True ($aiChatV1210 -match 'AiActions\.run' -and $aiChatV1210 -match 'AiClient\.complete' -and $aiChatV1210 -match 'Commands\.aiCommand' -and $aiChatsV1211 -match 'ai_chats\.json') "the chat runs local commands first, then the AI, and saves history"
Assert-True ($floatingV1210 -match 'TYPE_APPLICATION_OVERLAY' -and $floatingV1210 -match 'startForeground\(13' -and $floatingV1210 -match 'AiChat\.send' -and $floatingV1210 -match 'MicRec micRec' -and $floatingV1210 -match 'tts\.speak') "the floating bubble chats, listens and speaks from an overlay"
Assert-True ($aiChatUiV1210 -match 'AiChat\.send' -and $aiChatUiV1210 -match 'RecognizerIntent\.ACTION_RECOGNIZE_SPEECH' -and ($aiChatUiV1210 -notmatch 'AudioRecord')) "the chat screen sends text and voice through AiChat"
Assert-True ($pilotV1210 -match 'extends AccessibilityService' -and $pilotV1210 -match 'dispatchGesture' -and $pilotV1210 -match 'GLOBAL_ACTION_BACK' -and $pilotV1210 -match 'ACTION_SET_TEXT' -and $aiActionsV1210 -match 'PilotService\.run') "the optional agent performs gestures and text input on request"
Assert-True ($manifestV1210 -match 'AiManagerActivity' -and $manifestV1210 -match 'AiChatActivity' -and $manifestV1210 -match 'FloatingAiService' -and $manifestV1210 -match 'floating_ai_assistant' -and $manifestV1210 -match 'PilotService' -and $manifestV1210 -match 'BIND_ACCESSIBILITY_SERVICE' -and $manifestV1210 -match 'accessibility_agent') "the AI screens, bubble service and agent are registered"
$stringsV1210 = [xml](Get-Content (Join-Path $root "res/values/strings.xml") -Raw)
$namesV1210 = @($stringsV1210.resources.string | ForEach-Object { $_.name })
$bnV1210 = [xml](Get-Content (Join-Path $root "res/values-bn/strings.xml") -Raw)
$bnNamesV1210 = @($bnV1210.resources.string | ForEach-Object { $_.name })
$needV1210 = @("ai_manager_title", "ai_manager_row_sub", "ai_pilot_description", "ai_not_configured", "ai_panel_welcome", "ai_pilot_off")
Assert-True ((@($needV1210 | Where-Object { $namesV1210 -notcontains $_ })).Count -eq 0 -and (@($needV1210 | Where-Object { $bnNamesV1210 -notcontains $_ })).Count -eq 0) "v1.210 AI strings exist in English and Bangla"
Assert-True ($testText -match 'Commands\.parse\("tap 500 800"\)' -and $testText -match 'Commands\.aiCommand') "tests cover the agent commands and the AI CMD line"
$systemBarsV1210 = Get-Content (Join-Path $app "SystemBars.java") -Raw
Assert-True ($systemBarsV1210 -match 'WindowInsets\.Type\.ime\(\)' -and $systemBarsV1210 -match 'Math\.max\(bars\.bottom, ime\.bottom\)') "SystemBars keeps typing fields above the keyboard under edge-to-edge"


# v1.211: Ultron-style AI home and settings
$homeV1211 = Get-Content (Join-Path $app "HomeActivity.java") -Raw
$aiSettingsV1211 = Get-Content (Join-Path $app "AiSettingsActivity.java") -Raw
$aiManagerV1211 = Get-Content (Join-Path $app "AiManagerActivity.java") -Raw
$aiClientV1211 = Get-Content (Join-Path $app "AiClient.java") -Raw
$ultronUiV1211 = Get-Content (Join-Path $app "UltronUi.java") -Raw
$manifestV1211 = Get-Content (Join-Path $root "AndroidManifest.xml") -Raw
Assert-True ($homeV1211 -match 'ic_ai' -and $homeV1211.IndexOf('ic_ai') -gt $homeV1211.IndexOf('ic_call') -and $homeV1211.IndexOf('ic_ai') -lt $homeV1211.IndexOf('ic_settings') -and $homeV1211 -match 'AiHomeActivity\.class') "Home has the AI icon between Offline calls and Settings"
Assert-True ($aiHomeV1211 -match 'Orb3DView' -and $aiHomeV1211 -match 'ul_double_tap_core' -and $aiHomeV1211 -match 'ul_chip_see' -and $aiHomeV1211 -match 'ul_chip_pilot' -and $aiHomeV1211 -match 'ul_ask' -and $aiHomeV1211 -match 'AiChat\.send' -and $aiHomeV1211 -match 'MicRec micRec' -and $aiHomeV1211 -match 'ul_tab_activity' -and $aiHomeV1211 -match 'ul_send') "the AI home has the orb, greeting, chips, Ask bar, chat sheet and voice"
Assert-True ($aiManagerV1211 -match 'ul_ai_keys' -and $aiManagerV1211 -notmatch 'ul_your_pc' -and $aiManagerV1211 -match 'ul_voice_language' -and $aiManagerV1211 -match 'ul_conversation' -and $aiManagerV1211 -match 'ul_look_theme' -and $aiManagerV1211 -match 'ul_support' -and $aiManagerV1211 -match 'ul_about' -and $aiManagerV1211 -notmatch 'AiChatActivity') "the AI manager matches the Ultron Settings page"
Assert-True ($aiSettingsV1211 -match 'AiKeys\.setKey' -and $aiSettingsV1211 -match 'AiKeys\.setCustom' -and $aiSettingsV1211 -match 'AiKeys\.linkPc' -and $aiSettingsV1211 -match 'AiConfig\.selectModel' -and $aiSettingsV1211 -match 'AiConfig\.renameModel' -and $aiSettingsV1211 -match 'AiConfig\.addModel' -and $aiSettingsV1211 -match 'AiConfig\.setColour' -and $aiSettingsV1211 -match 'AiConfig\.setLanguage' -and $aiSettingsV1211 -match 'AiConfig\.setVoiceSpeedPercent' -and $aiSettingsV1211 -match 'AiConfig\.setDetailed') "the Ultron settings pages save keys, PC link, voice, conversation and look"
Assert-True ($aiKeysV1211 -match 'SecretBox\.seal' -and $aiKeysV1211 -match 'OPENROUTER' -and $aiKeysV1211 -match 'NVIDIA' -and $aiKeysV1211 -match 'CLAUDE' -and $aiKeysV1211 -match 'OPENAI' -and $aiKeysV1211 -match 'custom_endpoint') "AI keys cover the five providers and Another AI, sealed with the keystore"
Assert-True ($aiClientV1211 -match 'buildOrder' -and $aiClientV1211 -match 'callAnthropic' -and $aiClientV1211 -match 'x-api-key' -and $aiClientV1211 -match 'last_ok') "free AI providers rotate, paid ones answer first when switched on, and Claude uses its own format"
Assert-True ($aiChatsV1211 -match 'ai_chats\.json' -and $aiChatsV1211 -match 'ai_activity\.json' -and $ultronUiV1211 -match 'static final int RED' -and (Test-Path (Join-Path $root 'assets/orb3d.html')) -and (Test-Path (Join-Path $root 'assets/three.min.js')) -and ((Get-Content (Join-Path $root 'assets/orb3d.html') -Raw) -match 'emSetModel')) "chats, activity and the three orb looks are stored and drawn"
Assert-True ($manifestV1211 -match 'AiHomeActivity' -and $manifestV1211 -match 'AiSettingsActivity') "the AI home and settings pages are registered"
$stringsV1211 = [xml](Get-Content (Join-Path $root "res/values/strings.xml") -Raw)
$namesV1211 = @($stringsV1211.resources.string | ForEach-Object { $_.name })
$bnV1211 = [xml](Get-Content (Join-Path $root "res/values-bn/strings.xml") -Raw)
$bnNamesV1211 = @($bnV1211.resources.string | ForEach-Object { $_.name })
$needV1211 = @("ul_ai_keys", "ul_your_pc", "ul_voice_language", "ul_conversation", "ul_look_theme", "ul_gemma", "ul_another_ai", "ul_tap_core", "ul_chip_see", "ul_chip_pilot", "ul_ask", "ul_tab_activity", "ul_tab_pc", "ul_look_neural", "ul_look_web", "ul_look_humanoid", "ul_support_heading", "ul_about_what", "ul_custom_title", "ul_pc_how")
Assert-True ((@($needV1211 | Where-Object { $namesV1211 -notcontains $_ })).Count -eq 0 -and (@($needV1211 | Where-Object { $bnNamesV1211 -notcontains $_ })).Count -eq 0) "v1.211 Ultron strings exist in English and Bangla"


# v1.212: PC QR scanner and Gemma model manager
$qrV1212 = Get-Content (Join-Path $app "QrScanActivity.java") -Raw
$pcLinkV1212 = Get-Content (Join-Path $app "PcLink.java") -Raw
$gemmaV1212 = Get-Content (Join-Path $app "Gemma.java") -Raw
$gemmaUiV1212 = Get-Content (Join-Path $app "GemmaActivity.java") -Raw
$aiKeysV1212 = Get-Content (Join-Path $app "AiKeys.java") -Raw
$aiSettingsV1212 = Get-Content (Join-Path $app "AiSettingsActivity.java") -Raw
$manifestV1212 = Get-Content (Join-Path $root "AndroidManifest.xml") -Raw
$fetchLibsV1212 = Get-Content (Join-Path $root "fetch-libs.ps1") -Raw
Assert-True ($fetchLibsV1212 -match '"zxing-core-3\.5\.3\.jar"\s*=\s*"[0-9a-f]{64}"') "fetch-libs pins ZXing core for QR codes"
Assert-True ($pcLinkV1212 -match 'com\.google\.zxing' -and $pcLinkV1212 -match 'PlanarYUVLuminanceSource' -and $pcLinkV1212 -match 'RGBLuminanceSource' -and $pcLinkV1212 -match 'PURE_BARCODE' -and $pcLinkV1212 -match 'static Link parse\(') "PcLink decodes QR codes from camera frames and images and parses PC links"
Assert-True ($qrV1212 -match 'CameraManager' -and $qrV1212 -match 'ImageReader\.newInstance' -and $qrV1212 -match 'YUV_420_888' -and $qrV1212 -match 'PcLink\.decodeYuv' -and $qrV1212 -match 'PcLink\.decodeRgb' -and $qrV1212 -match 'ACTION_OPEN_DOCUMENT' -and $qrV1212 -match 'AiKeys\.linkPc' -and $qrV1212 -match 'ScanOverlay') "the QR scanner has a Camera2 preview, image picking, a scan overlay and PC linking"
Assert-True ($aiSettingsV1212 -match 'QrScanActivity\.class' -and $aiSettingsV1212 -match 'GemmaActivity\.class' -and $aiSettingsV1212 -notmatch 'ul_pc_scan_info') "Your PC opens the scanner and the Gemma row opens the Gemma page"
Assert-True ($gemmaV1212 -match 'huggingface\.co' -and $gemmaV1212 -match 'static boolean fits' -and $gemmaV1212 -match 'BUFFER' -and $gemmaV1212 -match 'llama-server' -and $gemmaV1212 -match 'modelsUrl' -and $gemmaV1212 -match 'portOf') "Gemma helpers cover models, the space buffer, the server command and the probe URL"
Assert-True ($gemmaUiV1212 -match 'HttpURLConnection' -and $gemmaUiV1212 -match 'ProgressBar' -and $gemmaUiV1212 -match 'isGguf' -and $gemmaUiV1212 -match 'StatFs' -and $gemmaUiV1212 -match 'AiKeys\.setGemmaModel' -and $gemmaUiV1212 -match 'AiKeys\.setGemmaReady' -and $gemmaUiV1212 -match 'RUN_COMMAND' -and $gemmaUiV1212 -match 'ACTION_OPEN_DOCUMENT' -and $gemmaUiV1212 -match 'Download/EverythingMoe/Gemma') "the Gemma page downloads or picks a GGUF model with progress, checks space, and tests a local server"
Assert-True ($aiKeysV1212 -match 'static final String GEMMA' -and $aiKeysV1212 -match 'gemmaModelReady' -and $aiKeysV1212 -match 'gemmaReady' -and $aiClientV1211 -match 'AiKeys\.GEMMA') "Gemma is a first-class AI provider after the paid ones"
Assert-True ($manifestV1212 -match 'QrScanActivity' -and $manifestV1212 -match 'GemmaActivity') "the QR scanner and Gemma pages are registered"
$stringsV1212 = [xml](Get-Content (Join-Path $root "res/values/strings.xml") -Raw)
$namesV1212 = @($stringsV1212.resources.string | ForEach-Object { $_.name })
$bnV1212 = [xml](Get-Content (Join-Path $root "res/values-bn/strings.xml") -Raw)
$bnNamesV1212 = @($bnV1212.resources.string | ForEach-Object { $_.name })
$needV1212 = @("qr_hint", "qr_pick", "qr_no_camera", "qr_no_code", "qr_no_link", "qr_link_title", "gm_note", "gm_download", "gm_pick", "gm_not_gguf", "gm_no_space_title", "gm_state_ready", "gm_start_test", "gm_start_help", "gm_copy_command", "gm_footer")
Assert-True ((@($needV1212 | Where-Object { $namesV1212 -notcontains $_ })).Count -eq 0 -and (@($needV1212 | Where-Object { $bnNamesV1212 -notcontains $_ })).Count -eq 0) "v1.212 scanner and Gemma strings exist in English and Bangla"
$modelsV1212 = @(Get-ChildItem (Join-Path $root "src") -Recurse -Include *.gguf,*.litertlm,*.task,*.bin -ErrorAction SilentlyContinue)
Assert-True ($modelsV1212.Count -eq 0) "no model weights are inside the APK sources"
$runnerV1212 = Get-Content (Join-Path $root "run-tests.ps1") -Raw
Assert-True ($runnerV1212 -match 'PcLink\.java' -and $runnerV1212 -match 'Gemma\.java' -and $runnerV1212 -match 'zxing-core-3\.5\.3\.jar') "tests compile PcLink and Gemma with the ZXing core jar"
Assert-True ($testText -match 'PcLink\.decodeRgb' -and $testText -match 'PcLink\.parse' -and $testText -match 'Gemma\.fits' -and $testText -match 'Gemma\.serverCommand') "tests cover the QR decode, PC link parsing and Gemma helpers"

# v1.213: three.js orb, AI input bar, LFM3 Omni, offline call upgrades
$aiHomeV1213 = Get-Content (Join-Path $app "AiHomeActivity.java") -Raw
$aiChatV1213 = Get-Content (Join-Path $app "AiChat.java") -Raw
$aiChatsV1213 = Get-Content (Join-Path $app "AiChats.java") -Raw
$aiClientV1213 = Get-Content (Join-Path $app "AiClient.java") -Raw
$aiConfigV1213 = Get-Content (Join-Path $app "AiConfig.java") -Raw
$gemmaV1213 = Get-Content (Join-Path $app "Gemma.java") -Raw
$gemmaUiV1213 = Get-Content (Join-Path $app "GemmaActivity.java") -Raw
$callV1213 = Get-Content (Join-Path $app "CallActivity.java") -Raw
$callSessionV1213 = Get-Content (Join-Path $app "CallSession.java") -Raw
$orbHtmlV1213 = Get-Content (Join-Path $root "assets/orb3d.html") -Raw
Assert-True ($aiHomeV1213 -match 'Orb3DView' -and $orbHtmlV1213 -match 'importmap' -and $orbHtmlV1213 -match 'three/webgpu' -and $orbHtmlV1213 -match 'three/tsl' -and $orbHtmlV1213 -match 'THREE\.WebGPURenderer' -and $orbHtmlV1213 -match 'MeshBasicNodeMaterial' -and $orbHtmlV1213 -match 'colorNode' -and $orbHtmlV1213 -match 'positionLocal' -and $orbHtmlV1213 -match 'emSetModel' -and $orbHtmlV1213 -match 'drawMangekyo' -and $orbHtmlV1213 -match 'anime2d' -and $orbHtmlV1213 -match 'buildSharingan' -and $orbHtmlV1213 -notmatch 'PointsMaterial|BufferGeometry|embers|SpriteMaterial|TorusGeometry|IcosahedronGeometry' -and (Test-Path (Join-Path $root 'assets/three.webgpu.min.js')) -and (Test-Path (Join-Path $root 'assets/three.tsl.min.js')) -and (Test-Path (Join-Path $root 'assets/three.core.min.js')) -and (Test-Path (Join-Path $app 'Orb3DView.java'))) "the orb is a three.js WebGPU + TSL scene in Orb3DView with the 3D Sharingan and 2D anime Sharingan, without particles"
$orbViewV = Get-Content (Join-Path $app 'Orb3DView.java') -Raw
Assert-True ($orbViewV -match 'appassets\.androidplatform\.net' -and $orbViewV -match 'shouldInterceptRequest' -and $orbViewV -match 'emSetModel') "Orb3DView serves the three.js modules from app assets for the WebGPU page"
$modelCfgV = Get-Content (Join-Path $app 'AiConfig.java') -Raw
$floatV = Get-Content (Join-Path $app 'FloatingAiService.java') -Raw
Assert-True ($modelCfgV -match 'BUILTIN_SHARINGAN' -and $modelCfgV -match 'BUILTIN_ANIME' -and $modelCfgV -match 'ul_model_sharingan' -and $modelCfgV -match 'renameModel' -and $modelCfgV -match 'removeModel' -and $modelCfgV -match 'KIND_2D_LIVE' -and $modelCfgV -match 'KIND_2D_STILL' -and $modelCfgV -match 'AioModel' -or ($modelCfgV -match 'applyModel' -and $modelCfgV -match 'watch\(') -and $floatV -match 'new Orb3DView' -and $floatV -match 'AiConfig\.applyModel' -and $floatV -match 'OnSharedPreferenceChangeListener' -and $aiHomeV1213 -match 'ul_double_tap_core' -and $aiHomeV1213 -match 'AiConfig\.applyModel') "the orb model list has the 3D Sharingan, the 2D anime Sharingan, adds and renames models, and the floating bubble shows the same model"
Assert-True ($aiHomeV1213 -match 'R\.drawable\.ic_screen_share' -and $aiHomeV1213 -match 'R\.drawable\.ic_camera' -and $aiHomeV1213 -match 'R\.drawable\.ic_send' -and $aiHomeV1213 -match 'AiCamActivity' -and $aiHomeV1213 -match 'attachSheet' -and $aiHomeV1213 -match 'REQ_ATTACH_PHOTO' -and $aiHomeV1213 -match 'REQ_ATTACH_CAMERA' -and $aiHomeV1213 -match 'REQ_SCREEN_CONSENT' -and $aiHomeV1213 -match 'ScreenShotService' -and $aiHomeV1213 -notmatch 'bar\.addView\(attach') "the AI bar has screen share, in-app camera and send"
$aiCamV = Get-Content (Join-Path $app 'AiCamActivity.java') -Raw
$manifestCamV = Get-Content (Join-Path $root 'AndroidManifest.xml') -Raw
Assert-True ($aiCamV -match 'onConfigurationChanged' -and $aiCamV -match 'setTransform' -and $aiCamV -match 'setScaleX' -and $manifestCamV -match 'AiCamActivity[\s\S]{0,200}?configChanges' -and $manifestCamV -notmatch 'AiCamActivity[\s\S]{0,120}?screenOrientation="portrait"') "the in-app camera follows the device orientation"
Assert-True ($aiCamV -match 'CameraManager' -and $aiCamV -match 'openCamera' -and $aiCamV -match 'createCaptureSession' -and $aiCamV -match 'TEMPLATE_STILL_CAPTURE' -and $aiCamV -match 'ImageFormat\.JPEG' -and $aiCamV -match 'ul_cam_back' -and $aiCamV -match 'ul_cam_front' -and $aiCamV -match 'ul_cam_both' -and $aiCamV -match 'ul_cam_both_fail' -and $aiCamV -match 'BracketView' -and $aiCamV -match 'ul_cam_chip_what' -and $aiCamV -match 'EXTRA_PROMPT' -and $aiCamV -match 'Manifest\.permission\.CAMERA' -and $aiCamV -notmatch 'new Thread\(') "the in-app camera opens the camera, switches Back/Front/Both and sends the photo with a prompt"
Assert-True ($aiHomeV1213 -match 'toggleFloating' -and $aiHomeV1213 -match 'FloatingAiService' -and $aiHomeV1213 -match 'ACTION_MANAGE_OVERLAY_PERMISSION' -and $aiHomeV1213 -notmatch 'tabPc' -and $aiHomeV1213 -notmatch 'fillPc') "the home has a floating toggle and no My PC tab"
Assert-True ($aiHomeV1213 -match 'selectedMsg' -and $aiHomeV1213 -match 'replyTo\(' -and $aiHomeV1213 -match 'copyMessage\(' -and $aiHomeV1213 -match 'reactTo\(' -and $aiHomeV1213 -match 'removeCurrentMessage' -and $aiChatsV1213 -match 'removeCurrentMessage' -and $aiChatsV1213 -match 'reactCurrent') "AI chat messages select for reply, copy, react and delete"
Assert-True ($aiChatV1213 -match 'String image' -and $aiClientV1213 -match 'image_url' -and $aiClientV1213 -match 'data:image/jpeg;base64,' -and $aiHomeV1213 -match 'saveBitmap' -and $aiChatsV1213 -match 'msg\.optString\("image"') "pictures and screen captures travel with a message as vision input"
Assert-True ((Test-Path (Join-Path $app 'ScreenShotService.java')) -and $manifestV1212 -match 'ScreenShotService' -and (Get-Content (Join-Path $app 'ScreenShotService.java') -Raw) -match 'registerCallback' -and (Get-Content (Join-Path $app 'ScreenShotService.java') -Raw) -match 'FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION') "screen share takes one picture in a foreground service after the MediaProjection callback"
Assert-True ($aiConfigV1213 -match 'assistantName' -and $aiHomeV1213 -match 'assistantName' -and $aiSettingsV1212 -match 'ul_assistant_name' -and $aiConfigV1213 -match 'Your name is " \+ assistantName') "the AI assistant can be renamed"
Assert-True ($aiSettingsV1212 -notmatch 'buildPc\(\);' -and $aiClientV1213 -notmatch 'list\.add\(AiKeys\.PC\)') "Your PC is removed from the menus and the AI order"
Assert-True ($gemmaV1213 -match '--jinja --reasoning off' -and $gemmaUiV1213 -match 'Gemma\.findMmproj' -and $aiClientV1213 -match 'CallNet\.online\(context\)' -and $aiClientV1213 -match 'LOCAL_TIMEOUT_MS') "the local model command uses --jinja and --reasoning off, is tried first offline and has a longer timeout"
Assert-True ($gemmaV1213 -match 'abliter8-ai/lfm3-2b-omni-abliter8-gguf' -and $gemmaV1213 -match 'Q6_K\.gguf' -and $gemmaV1213 -match 'Q8_0\.gguf' -and $gemmaV1213 -match 'mmproj-LFM3-Omni-2B-Abliter8-BF16\.gguf' -and $gemmaV1213 -match '--mmproj' -and $gemmaUiV1213 -match 'MMPROJ_NAME' -and $gemmaUiV1213 -match 'MMPROJ_URL') "LFM3 Omni Q6_K/Q8_0 and its mmproj image input are downloaded and loaded"
Assert-True ((Test-Path (Join-Path $app 'CallNet.java')) -and $callV1213 -match 'CallNet\.watch' -and $callV1213 -match 'autoFind' -and $callV1213 -match 'autoAttempting = true' -and $callV1213 -match 'Stop watching' -and $callV1213 -match 'loadVideoThumb' -and $callV1213 -match 'autoPlayLatest' -and $callV1213 -match 'Autoplay videos') "offline calls auto-connect, watch online state, show video thumbnails, autoplay and stop screen share"
Assert-True ($callV1213 -match 'buildSelBar' -and $callV1213 -match 'selectEntry' -and $callV1213 -match 'session\.reactEntry' -and $callV1213 -match 'session\.deleteEntry' -and $callV1213 -match 'callReply' -and $callSessionV1213 -match 'void reactEntry' -and $callSessionV1213 -match 'void deleteEntry') "call messages select for reply, copy, react and delete"
$needV1213 = @('ul_attach', 'ul_attach_photo', 'ul_attach_camera', 'ul_attach_screen', 'ul_reply', 'ul_copy', 'ul_react', 'ul_delete_msg', 'ul_send', 'ul_screen_share', 'ul_assistant_name', 'ul_photo_message')
$stringsV1213 = [xml](Get-Content (Join-Path $root 'res/values/strings.xml') -Raw)
$namesV1213 = @($stringsV1213.resources.string | ForEach-Object { $_.name })
$bnV1213 = [xml](Get-Content (Join-Path $root 'res/values-bn/strings.xml') -Raw)
$bnNamesV1213 = @($bnV1213.resources.string | ForEach-Object { $_.name })
Assert-True ((@($needV1213 | Where-Object { $namesV1213 -notcontains $_ })).Count -eq 0 -and (@($needV1213 | Where-Object { $bnNamesV1213 -notcontains $_ })).Count -eq 0) "v1.213 strings exist in English and Bangla"
foreach ($iconV1213 in @('ic_attach', 'ic_send', 'ic_image', 'ic_screen_share', 'ic_videocam', 'ic_reply', 'ic_copy', 'ic_react', 'ic_close')) {
    Assert-True (Test-Path (Join-Path $root "res/drawable/$iconV1213.xml")) "icon $iconV1213 exists"
}

# v1.213 voice: system microphone recording and LFM3 Omni speech output option
$micRecV = Get-Content (Join-Path $app 'MicRec.java') -Raw
$voiceOutV = Get-Content (Join-Path $app 'VoiceOut.java') -Raw
$floatV = Get-Content (Join-Path $app 'FloatingAiService.java') -Raw
Assert-True ($micRecV -match 'AudioRecord' -and $micRecV -match 'MediaRecorder\.AudioSource\.MIC' -and $micRecV -match 'writeWav' -and $aiHomeV1213 -match 'MicRec micRec' -and $aiHomeV1213 -match 'startRecording' -and $aiHomeV1213 -match 'sendVoice' -and $aiHomeV1213 -notmatch 'RecognizerIntent' -and $floatV -match 'MicRec micRec' -and $floatV -notmatch 'SpeechRecognizer' -and $floatV -notmatch 'RecognizerIntent') "the mic records the system microphone to WAV, with no Android speech recognition"
Assert-True ($aiChatV1213 -match 'String audio' -and $aiChatV1213 -match 'hasAudio' -and $aiChatsV1213 -match 'msg\.optString\("audio"' -and $aiChatsV1213 -match 'put\("audio"' -and $aiClientV1213 -match 'input_audio' -and $aiClientV1213 -match '\.put\("format", "wav"\)') "voice messages are saved and sent to the model as input_audio"
Assert-True ($voiceOutV -match '/audio/speech' -and $voiceOutV -match 'MediaPlayer' -and $aiConfigV1213 -match 'voiceEngine' -and $aiConfigV1213 -match 'voiceModel' -and $aiSettingsV1212 -match 'ul_tts_engine' -and $aiSettingsV1212 -match 'setVoiceModel' -and $aiHomeV1213 -match 'VoiceOut\.speakModel' -and $floatV -match 'VoiceOut\.speakModel') "replies can be spoken by the LFM3 Omni server, with phone voice as fallback"
$needVoiceV = @('ul_voice_message', 'ul_voice_play', 'ul_voice_rec', 'ul_mic_failed', 'ul_tts_engine', 'ul_tts_phone', 'ul_tts_model', 'ul_tts_note')
$stringsVoice = [xml](Get-Content (Join-Path $root 'res/values/strings.xml') -Raw)
$namesVoice = @($stringsVoice.resources.string | ForEach-Object { $_.name })
$bnVoice = [xml](Get-Content (Join-Path $root 'res/values-bn/strings.xml') -Raw)
$bnNamesVoice = @($bnVoice.resources.string | ForEach-Object { $_.name })
Assert-True ((@($needVoiceV | Where-Object { $namesVoice -notcontains $_ })).Count -eq 0 -and (@($needVoiceV | Where-Object { $bnNamesVoice -notcontains $_ })).Count -eq 0) "voice strings exist in English and Bangla"

# Call chat message menu: Telegram/WhatsApp style bar and mini emoji window
$callMenuV = Get-Content (Join-Path $app 'CallActivity.java') -Raw
Assert-True ($callMenuV -match 'selAction\(R\.drawable\.ic_reply' -and $callMenuV -match 'selAction\(R\.drawable\.ic_copy' -and $callMenuV -match 'selAction\(R\.drawable\.ic_react' -and $callMenuV -match 'selAction\(R\.drawable\.ic_save' -and $callMenuV -match 'selAction\(R\.drawable\.ic_delete' -and $callMenuV -match 'showReactPicker' -and $callMenuV -match 'new android\.widget\.PopupWindow\(box' -and $callMenuV -match 'message\.setTextIsSelectable\(false\)' -and $callMenuV -match 'runOnUiThread\(new Runnable\(\)' -and $callMenuV -notmatch 'Pop\.of\(CallActivity\.this\)\.heading\("React"\)') "the call message menu uses icon buttons and a floating emoji popup, and long-press selects the message"
foreach ($modernIconV in @('ic_save', 'call_photo', 'call_gallery', 'call_video', 'call_file', 'call_screen')) {
    $iconPathV = Join-Path $root "res/drawable/$modernIconV.xml"
    Assert-True ((Test-Path $iconPathV) -and ((Get-Content $iconPathV -Raw) -match '#FFFFFFFF') -and ((Get-Content $iconPathV -Raw) -notmatch '#FFFF4D6D|#FFC77DFF|#FFFF7F7F|#FF29C5F6|#FF2ED8A7')) "attach icon $modernIconV is a modern white vector"
}

# v1.214 Cactus on-phone models, AI modules and full floating window
$cactusV = Get-Content (Join-Path $app 'Cactus.java') -Raw
$modulesV = Get-Content (Join-Path $app 'AiModules.java') -Raw
$aiChatV1214 = Get-Content (Join-Path $app 'AiChat.java') -Raw
$aiClientV1214 = Get-Content (Join-Path $app 'AiClient.java') -Raw
$voiceOutV1214 = Get-Content (Join-Path $app 'VoiceOut.java') -Raw
$aiSettingsV1214 = Get-Content (Join-Path $app 'AiSettingsActivity.java') -Raw
$aiManagerV1214 = Get-Content (Join-Path $app 'AiManagerActivity.java') -Raw
$floatV1214 = Get-Content (Join-Path $app 'FloatingAiService.java') -Raw
$aiCamV1214 = Get-Content (Join-Path $app 'AiCamActivity.java') -Raw
$manifestV1214 = Get-Content (Join-Path $root 'AndroidManifest.xml') -Raw
$orbV1214 = Get-Content (Join-Path $root 'assets/orb3d.html') -Raw
Assert-True ($cactusV -match 'Cactus-Compute/needle3' -and $cactusV -match 'Cactus-Compute/whistle' -and $cactusV -match 'Cactus-Compute/mirage' -and $cactusV -match 'huggingface\.co/' -and $cactusV -match 'libcactus\.so' -and $cactusV -match 'nativeLibraryDir' -and $cactusV -match 'ProcessBuilder' -and $cactusV -match 'cactus_tools\.json' -and $cactusV -match 'function_calls') "Cactus downloads the three Hugging Face models and runs the bundled engine"
Assert-True ($cactusV -notmatch 'new Thread\(') "Cactus engine runner starts no raw threads"
Assert-True ((Test-Path (Join-Path $root 'native/arm64-v8a/libcactus.so')) -and ((Get-Item (Join-Path $root 'native/arm64-v8a/libcactus.so')).Length -gt 100000) -and (Test-Path (Join-Path $root 'native/armeabi-v7a/libcactus.so')) -and ((Get-Item (Join-Path $root 'native/armeabi-v7a/libcactus.so')).Length -gt 100000)) "the Cactus engine binaries are packed as native libs per ABI"
Assert-True ((@(Get-ChildItem (Join-Path $root 'assets') -Recurse -Include *.cact,*.gguf -ErrorAction SilentlyContinue)).Count -eq 0) "no model weights are packed inside the APK assets"
Assert-True ((Get-Content (Join-Path $root 'build.ps1') -Raw) -match 'cactusDir' -and $manifestV1214 -match 'android:extractNativeLibs="true"') "build.ps1 packs native/<abi>/*.so and the manifest extracts native libs"
Assert-True ($modulesV -match '"module_"' -and $modulesV -match 'offline:' -and $modulesV -match 'api:') "modules store one choice per segment"
Assert-True ($modulesV -match 'LLM = "llm"' -and $modulesV -match 'STT = "stt"' -and $modulesV -match 'TTS = "tts"' -and $modulesV -match 'VISION = "vision"' -and $modulesV -match 'Cactus\.NEEDLE3' -and $modulesV -match 'Cactus\.WHISTLE' -and $modulesV -match 'Cactus\.MIRAGE') "the modules cover LLM, STT, TTS and vision with on-phone and API options"
Assert-True ($aiSettingsV1214 -match 'PAGE_MODULES' -and $aiSettingsV1214 -match 'buildModules' -and $aiSettingsV1214 -match 'pickModule' -and $aiSettingsV1214 -match 'Cactus\.download' -and $aiSettingsV1214 -match 'Cactus\.delete' -and $aiManagerV1214 -match 'PAGE_MODULES' -and $aiManagerV1214 -match 'AiModules\.overview') "the Modules page downloads, deletes and picks modules, and the AI menu has a Modules row"
Assert-True ($aiChatV1214 -match 'Cactus\.transcribe' -and $aiChatV1214 -match 'AiChats\.replaceLast' -and $aiClientV1214 -match 'Cactus\.reply' -and $aiClientV1214 -match 'preferred\(' -and $voiceOutV1214 -match 'speakProvider' -and $voiceOutV1214 -match '/audio/speech' -and $aiHomeV1213 -match 'AiModules\.choice' -and $floatV1214 -match 'AiModules\.choice' -and $floatV1214 -match 'VoiceOut\.speakProvider') "the chat, listen, speak and look segments follow the module settings"
Assert-True ($floatV1214 -match 'panelOrb' -and $floatV1214 -match 'panelChipSee' -and $floatV1214 -match 'panelChipPilot' -and $floatV1214 -match 'openCameraFromFloat' -and $floatV1214 -match 'deliverPhoto' -and $floatV1214 -match 'rebuildMessages' -and $floatV1214 -match 'syncTick' -and $floatV1214 -match 'sendAi' -and $floatV1214 -match 'cycleModel' -and $aiCamV1214 -match 'EXTRA_FLOAT' -and $aiCamV1214 -match 'FloatingAiService\.deliverPhoto') "the floating window mirrors the AI home page and syncs with it"
$needV1214 = @('ul_modules', 'ul_modules_caption', 'ul_modules_note', 'ul_module_llm', 'ul_module_stt', 'ul_module_tts', 'ul_module_vision', 'ul_module_auto', 'ul_module_offline_fmt', 'ul_module_api_fmt', 'ul_cactus_caption', 'ul_cactus_note', 'ul_cactus_needle3', 'ul_cactus_whistle', 'ul_cactus_mirage', 'ul_cactus_mb', 'ul_cactus_state_ready', 'ul_cactus_state_busy', 'ul_cactus_state_none', 'ul_cactus_download', 'ul_cactus_wait', 'ul_cactus_delete', 'ul_cactus_downloaded', 'ul_cactus_download_first', 'ul_cactus_no_engine', 'ul_cactus_missing', 'ul_cactus_no_vision', 'ul_cactus_no_vision_bad', 'ul_float_open', 'ul_float_picture_attached', 'ul_float_picture_ready', 'ul_needle_no_answer')
$stringsV1214 = [xml](Get-Content (Join-Path $root 'res/values/strings.xml') -Raw)
$namesV1214 = @($stringsV1214.resources.string | ForEach-Object { $_.name })
$bnV1214 = [xml](Get-Content (Join-Path $root 'res/values-bn/strings.xml') -Raw)
$bnNamesV1214 = @($bnV1214.resources.string | ForEach-Object { $_.name })
Assert-True ((@($needV1214 | Where-Object { $namesV1214 -notcontains $_ })).Count -eq 0 -and (@($needV1214 | Where-Object { $bnNamesV1214 -notcontains $_ })).Count -eq 0) "v1.214 module and Cactus strings exist in English and Bangla"
Assert-True ($orbV1214 -match 'pinwheel blades' -and $orbV1214 -match 'limbal ring' -and $orbV1214 -match 'Itachi' -and $orbV1214 -notmatch 'Inner hook that curls back') "the Sharingan eye uses the Itachi pinwheel design"

if ($failed -gt 0) {
    Write-Host "$failed check(s) failed" -ForegroundColor Red
    exit 1
}
Write-Host "All checks passed" -ForegroundColor Green
