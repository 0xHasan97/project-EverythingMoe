# EverythingMoe (Android)

A native Android directory of streaming, reading and download sites, with an in-app
browser, media player, document tools and an offline file toolbox. There is no Gradle
build and no web wrapper around the app UI.

- Website: <https://0xHasan97.github.io/project-EverythingMoe/> (source in [`docs/`](docs/), published with GitHub Pages)
- Releases: <https://github.com/0xHasan97/project-EverythingMoe/releases/latest>
- Source: this repository, at the root. EverythingMoe is the only app here.

## Categories

Home opens with **Favourite** and **History**, then the catalogue in this order:

AI, Search, Social, Cloud, Anime, Donghua, Manga, Manhwa, Movies & Shows, Live TV & Sports,
Western, Asian Drama, Novel, Download, Games, Apps, Art, VTuber, Tools, Utilities, Trackers,
Guides, Quiz, Trends, Gacha, Cosplay, Music, Schedule, AMV, Forums.

That is 1,215 sites in 30 categories. The 18+ switch adds the adult sections after Forums
(4,121 sites in 40 sections in all). The order comes from `assets/sites.json`; a long-press
on a category card swaps it with another card and keeps that order on the phone.

## Builds

- **EverythingMoe** (`com.everythingmoe.app`, full): includes FFmpegKit for sound the
  phone cannot decode (Dolby E-AC-3, AC-3, DTS, TrueHD) and 320 kbps MP3 conversion.
  Native code is arm64-v8a only.
- **EverythingMoe Lite** (`com.everythingmoe.lite`): no FFmpeg; native code is
  arm64-v8a + armeabi-v7a. Both builds include the app-only Cloudflare WARP VPN through
  WireGuard and install side by side.

## Main screens

- **Home** — Favourite and History, then the category grid (AI to Forums, adult sections
  under the 18+ switch), with search, favourites, history, bookmarks and long-press
  ordering. The home row has 18+, Extensions, Offline files/media, Offline calls and
  Settings buttons.
- **Browser** — full-screen WebView with desktop/mobile agents, tabs that survive
  restarts, reader mode, downloads, media sniffing, ad/tracker blocking, six built-in
  userscripts and a userscript editor. Google Connect keeps Google sign-in inside the
  app; other links open in the browser.
- **Userscripts** — `@match`, `@exclude`, `@connect`, `@require` and `@run-at` headers
  are parsed. `GM_xmlhttpRequest` follows each script's `@connect` allowlist, pins the
  DNS answer to the checked public address, validates redirects, rejects private or
  reserved addresses and caps methods, headers, body and response size.
- **Files** — direct storage browser (opt-in "All files access"), file viewer for video,
  audio, image, text, CSV/TSV tables, PDF, Office, ZIP/RAR/7z and binary files. Archive
  support includes WinZip AES ZIP, ZipCrypto ZIP, RAR/RAR5 and 7z; mixed archives report
  entries that could not be read and still extract the rest.
- **PDF toolbox** — text extraction, form filling, password protect/unlock, compare,
  text redaction on normal and rotated pages, area redaction, rotate/organize, merge,
  split, repair, PDF/A-2b archive (flattened pages with sRGB ICC output intent and XMP),
  images/scans to PDF, text-only conversion to Word/PowerPoint/Excel, offline summary,
  browser translation and a visual signature pad.
- **Office** — reads and saves `.txt`, `.docx`, `.xlsx` and `.pptx`; `NewDocs` also
  creates PDFs. Legacy binary `.doc`, `.xls` and `.ppt` are not supported. Formatting
  fidelity is basic: text, tables and simple styles, without full layout, images, chart
  recalculation or slide shapes.
- **Media** — video player with gestures, subtitles, speed, rotate, PiP, background
  playback and per-file subtitle timing memory; music player with playlists and a live
  equalizer visualizer; photo grid and media library.
- **Downloads** — download manager with retry, per-file speed and two active files;
  page media scan, HLS/DASH and direct links, Music/Video/All formats tabs, WebM-first
  4K choices and MP3 conversion in the full build.
- **Network** — private DNS over HTTPS or full-tunnel Cloudflare WARP for this app only;
  Wi-Fi file transfer over HTTPS with a fresh per-session certificate and off by default.
- **AI manager and floating assistant** (Settings > Tool manager area > AI manager) — an
  assistant chat with text and voice input and spoken replies, an optional floating "AI"
  bubble over other apps (tap for a chat panel, drag to move, hold to close), phone actions
  (torch, volume, timers, alarms, open app, battery, Wake on LAN, network scan), an
  OpenAI-compatible AI engine (OpenAI, OpenRouter, Groq or a local model server on the same
  Wi-Fi; the key is sealed with the phone keystore; no model inside the APK), and an
  optional accessibility agent that taps, swipes, scrolls, types, goes back/home or opens
  recents on request. Phone commands work without any AI key.
- **Quick tools and assistant** (Tools > Assistant & network) — torch, battery, media
  volume, timer and alarm, open an app by name, Wake on LAN with a magic packet, and a
  local /24 scan for devices with open ports. A command box runs typed or spoken
  commands ("torch on", "volume 50", "timer 5 minutes", "alarm 7:30", "open camera",
  "battery", "scan network", "wake aa:bb:cc:dd:ee:ff", "help") and reads the reply
  aloud with the phone's text-to-speech engine.
- **Offline calls** — Wi-Fi Direct chat, audio calls, video calls and screen share with
  no internet, using the Air wire protocol (ECDH + AES-GCM, six-byte code check). Text,
  camera/gallery photos, videos, files and voice messages; offline pending queue; photo
  and voice attachments stay playable from the chat history; floating chat window and
  movable chat-head bubble; the foreground keep service holds the link after the app is
  closed or swiped away, so new messages still show a notification and a chat head;
  profile name/bio/avatar synced with the app and Google account profile; blocked users;
  WAV/MP4 call recording and export; encrypted chat history in AndroidKeyStore, included
  in Backup & sync with attachments up to 16 MB.
- **Settings and managers** — Download, Wi-Fi file transfer, Playback, Update, Privacy
  and App security managers; app lock with PIN, pattern and fingerprint; encrypted
  backup/restore (new SHA-256 envelope, old SHA-1 and EMB1 formats still open); themes
  (Normal, Liquid Glass, Frosted Glass; AMOLED dark); in-app updater.
- **Offline Toolbox and packs** — install the hash-verified 549-tool offline pack, block
  lists pack and logo/account photo packs; updates compare the manifest hash and version.

## Layout

```
project-EverythingMoe/
  README.md                        this file: features, build, release and limits
  PLAN.md                          open work only
  docs/                            the website (GitHub Pages)
  .github/workflows/
    build.yml                      release: two universal APKs, packs, curated release notes
    smoke.yml                      checks, plain-Java tests, lite emulator smoke
    check-libs.yml                 weekly hash pins and dependency advisory check
  AndroidManifest.xml
  build.ps1                        aapt2 -> javac -> R8 -> zipalign -> apksigner (+ AAB/ABI split)
  check.ps1                        project checks: pins, manifest, scripts, XML, JSON, source rules
  run-tests.ps1                    plain-Java tests for helpers that need no Android
  check-libs.ps1                   verifies hash pins of libraries and native code
  check-advisories.ps1             checks pinned Maven coordinates against OSV
  fetch-libs.ps1                   downloads hash-pinned libraries into libs/ and tools/
  fetch-native.ps1                 copies hash-checked FFmpeg arm64 libraries from the AAR
  release-notes/                   the notes file for each version (vX.YZ.md)
  src/com/everythingmoe/app/       Java sources, programmatic UI, no Gradle
    full/                          full-build Sounds, Packed and FFmpegScreen
    lite/                          lite-build Sounds (no FFmpeg)
  src/com/wireguard/               WireGuard backend for the app-only WARP VPN
  res/                             layouts, drawables, strings (English and Bangla)
  assets/                          sites.json, block lists, bundled userscripts, sRGB ICC profile
  tests/                           plain-Java tests
```

## Building

There is no Gradle. The build needs JDK 17 and Android SDK build-tools 36.0.0 with
platform android-36. Run the scripts from the repository root.

```powershell
$env:EVERYTHINGMOE_KEYSTORE = 'C:\path\to\everythingmoe.jks'
$env:EVERYTHINGMOE_STORE_PASS = '...'
$env:EVERYTHINGMOE_KEY_PASS = '...'
./fetch-libs.ps1                  # once: hash-pinned libraries into libs/ and tools/
./check.ps1                       # manifest, pins, source rules and workflow checks
./run-tests.ps1                   # plain-Java unit tests
./build.ps1                       # lite -> EverythingMoeLite.apk
./build.ps1 -AppFlavor full       # full -> EverythingMoe.apk
./build.ps1 -AppFlavor lite -AppBundle        # also EverythingMoeLite.aab
./build.ps1 -AppFlavor full -SplitAbi         # per-ABI APKs instead of one universal APK
```

The full build also needs the hash-pinned FFmpegKit AAR at
`ffmpeg-android/ffmpeg-kit-full-8.1.7.aar`; the release and emulator workflows fetch it
automatically. Keys and passwords are never committed.

## Releases

The release workflow runs on every `v*` tag. It checks that the tag matches `versionName`
and that `release-notes/<tag>.md` exists with Added, Fixed, Removed or Unchanged
headings; it fetches the pinned libraries and FFmpegKit AAR, builds both universal APKs,
verifies every signature against the release certificate, and publishes `EverythingMoe.apk`
and `EverythingMoeLite.apk` with `logos.zip`, `accounts.zip`, `toolbox-web.zip`,
`toolbox-manifest.json`, `lists.zip` and `lists-manifest.json`. App Bundles and per-ABI
APKs are no longer published because the two universal APKs already cover the same
phones. The release page uses the notes file as its body.

Repository secrets: `KEYSTORE_BASE64`, `STORE_PASSWORD` and `KEY_PASSWORD` (defaults to
`STORE_PASSWORD`).

## Security notes

- WebViews block mixed content and content URL access. Popups use the same hardened
  settings. File selection goes through the system picker.
- Lock, pattern, PIN, recovery and backup keys use PBKDF2-HMAC-SHA256 where supported,
  with the old SHA-1 hashes kept only for migration after a correct entry.
- `NetGuard` rejects local, private, link-local, carrier-grade NAT, multicast and
  reserved addresses for HTTP(S); user avatars and other public loads use it too.
- Android backups exclude app preferences (including lock and backup settings).
- Encryption, TLS and PDF/A metadata code is implemented in the app; no analytics or
  telemetry service is included.

## Known limits

- Site pages keep their own web UI. Chrome extensions do not run in WebView; blocking
  and userscripts are native implementations.
- DRM streams do not play, and `blob:` media links cannot be saved directly.
- OCR is not bundled: scanned PDFs without a text layer cannot be converted or
  summarized. PDF/A export writes the archive markers and sRGB intent but does not run a
  full ISO validator.
- Document conversion keeps text and simple tables, not exact page layout.
- Cloud AI summaries and in-app translation are not included; summary is offline
  extractive and Translate opens Google Translate in the browser.
- Full-build emulator smoke tests are not automated; full carries arm64 native code.

## License and security

Apache License 2.0 — see [LICENSE](LICENSE). Site names, addresses and logos belong to
their sites; the blocking lists keep EasyList / EasyPrivacy terms. Report vulnerabilities
through the repository Security tab, not a public issue; see [SECURITY.md](SECURITY.md)
for what to include and what is in scope.
