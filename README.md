# project-apps

Android apps by **0xHasan97**. Each app has its own folder with the complete source, and
the signed APKs, App Bundle and content packs are attached to the newest release.

| App | What it does | Version | Source | Release |
| --- | --- | --- | --- | --- |
| **EverythingMoe** | A native Android directory, browser, media player and offline file toolbox. **Directory:** 1,215 sites in 30 base categories, with a 18+ switch adding more sections; sections for AI, Search, Social, Cloud Storage, Anime, Manga, Hentai, Novel, Drama, Movies & Shows, Live TV & Sports, Games, Apps, Download, Music, Schedule, Trackers, Western, Tools, Quiz, Trends, Guides, Art, VTuber, Gacha, Cosplay, AMV and Forums, with a 18+ switch, favourites, history, search, bookmarks and long-press ordering. **Two builds:** EverythingMoe (full, FFmpegKit inside) and EverythingMoe Lite (no FFmpeg); both include Cloudflare WARP and install side by side. **Browser:** full-screen WebView with tabs, reader mode, Google Connect, downloads, media sniffing, ad/tracker blocking, six built-in userscripts and an `@connect` allowlist. **Files:** direct storage browser, file viewer for video, audio, image, text, CSV/TSV, PDF, Office, ZIP/RAR/7z and binary files; media library, playlists and photo grid. **Documents:** PDF toolbox (text, forms, protect/unlock, compare, redact text or area, rotate, merge, split, repair, PDF/A-2b archive, images to PDF, signature), Office text/table viewer and editor, archive extraction (including WinZip AES ZIP, ZipCrypto, RAR/RAR5 and 7z). **Network:** private DNS over HTTPS or full-tunnel Cloudflare WARP in this app only, Wi-Fi file transfer over HTTPS with a fresh certificate each session. **Downloads:** built-in download manager, HLS/DASH and direct media saves, 320 kbps MP3 conversion in the full build. **Extras:** encrypted backup/restore, Google Drive app-folder sync, app lock with PIN/pattern/fingerprint, themes (Normal, Liquid Glass, Frosted Glass; dark AMOLED), offline 549-tool toolbox, block-list and logo packs, and in-app updates. **Offline calls:** Wi-Fi Direct chat, audio calls, video calls and screen share with no internet, encrypted link and chat history, photo/video/file/voice messages, pending send queue, floating chat, profiles, blocking, call recording and export; handy Storage and Backup & sync icons with editable names. | 1.200 | [EverythingMoe](EverythingMoe) | [v1.200 release](https://github.com/0xHasan97/project-apps/releases/tag/v1.200) |

The app folder has its own [README](EverythingMoe/README.md) with screens, build steps and
limits. Release notes are on each release page.

## Layout

```
project-apps/
  README.md
  PLAN.md                          open work only
  .github/workflows/
    build.yml                      release: two universal APKs, App Bundles, per-ABI APKs, packs
    smoke.yml                      checks, plain-Java tests, lite emulator smoke
    check-libs.yml                 weekly hash pins and dependency advisory check
  EverythingMoe/
    AndroidManifest.xml
    build.ps1                      aapt2 -> javac -> R8 -> zipalign -> apksigner (+ AAB/ABI split)
    check.ps1                      project checks: pins, manifest, scripts, XML, JSON, source rules
    run-tests.ps1                  plain-Java tests for helpers that need no Android
    check-libs.ps1                 verifies hash pins of libraries and native code
    check-advisories.ps1           checks pinned Maven coordinates against OSV
    fetch-libs.ps1                 downloads hash-pinned libraries into libs/ and tools/
    fetch-native.ps1               copies hash-checked FFmpeg arm64 libraries from the AAR
    src/com/everythingmoe/app/     Java sources, programmatic UI, no Gradle
      full/                        full-build Sounds, Packed and FFmpegScreen
      lite/                        lite-build Sounds (no FFmpeg)
    src/com/wireguard/             WireGuard backend for the app-only WARP VPN
    res/                           layouts, drawables, strings (English and Bangla)
    assets/                        sites.json, block lists, bundled userscripts, sRGB ICC profile
```

## Building

There is no Gradle. The build needs JDK 17 and Android SDK build-tools 36.0.0 with
platform android-36.

```powershell
$env:EVERYTHINGMOE_KEYSTORE = 'C:\path\to\everythingmoe.jks'
$env:EVERYTHINGMOE_STORE_PASS = '...'
$env:EVERYTHINGMOE_KEY_PASS = '...'
cd EverythingMoe
./fetch-libs.ps1                  # once: hash-pinned libraries into libs/ and tools/
./check.ps1                       # manifest, pins, source rules and workflow checks
./run-tests.ps1                   # plain-Java unit tests
./build.ps1                       # lite -> EverythingMoeLite.apk
./build.ps1 -AppFlavor full       # full -> EverythingMoe.apk
./build.ps1 -AppFlavor lite -AppBundle        # also EverythingMoeLite.aab
./build.ps1 -AppFlavor full -SplitAbi         # per-ABI APKs instead of one universal APK
```

The full build also needs the hash-pinned FFmpegKit AAR at
`EverythingMoe/ffmpeg-android/ffmpeg-kit-full-8.1.7.aar`; the release and emulator
workflows fetch it automatically. Keys and passwords are never committed.

## Releases

The release workflow runs on every `v*` tag. It checks that the tag matches `versionName`,
fetches the pinned libraries and FFmpegKit AAR, builds universal APKs and signed App
Bundles for both flavors plus per-ABI APKs, verifies every signature against the release
certificate, and publishes `EverythingMoe.apk`, `EverythingMoeLite.apk`,
`EverythingMoe-abi-arm64-v8a.apk`, `EverythingMoeLite-abi-arm64-v8a.apk`,
`EverythingMoeLite-abi-armeabi-v7a.apk`, `EverythingMoe.aab`, `EverythingMoeLite.aab`
with `logos.zip`, `accounts.zip`, `toolbox-web.zip`, `toolbox-manifest.json`, `lists.zip`
and `lists-manifest.json`.

Repository secrets: `KEYSTORE_BASE64`, `STORE_PASSWORD` and `KEY_PASSWORD` (defaults to
`STORE_PASSWORD`).

## License

Apache License 2.0 — see [LICENSE](LICENSE). Site names, addresses and logos belong to
their sites; the blocking lists keep EasyList / EasyPrivacy terms.

## Security

Report a vulnerability through the repository Security tab, not a public issue;
[SECURITY.md](SECURITY.md) lists what to include and what is in scope.
