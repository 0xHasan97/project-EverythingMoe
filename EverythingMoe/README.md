# EverythingMoe (Android)

Source: <https://github.com/0xHasan97/project-apps/tree/main/EverythingMoe>. Signed APKs,
App Bundles and content packs are on the
[v1.207 release](https://github.com/0xHasan97/project-apps/releases/tag/v1.207).

A native Android directory of streaming and reading sites, with an in-app browser,
media player, document tools and an offline file toolbox. There is no Gradle build and no
web wrapper around the app UI.

## Builds

- **EverythingMoe** (`com.everythingmoe.app`, full): includes FFmpegKit for sound the
  phone cannot decode (Dolby E-AC-3, AC-3, DTS, TrueHD) and 320 kbps MP3 conversion.
  Native code is arm64-v8a only.
- **EverythingMoe Lite** (`com.everythingmoe.lite`): no FFmpeg; native code is
  arm64-v8a + armeabi-v7a. Both builds include the app-only Cloudflare WARP VPN through
  WireGuard and install side by side.

## Main screens

- **Home** — the site directory with categories, a 18+ switch, search, favourites,
  history, bookmarks and long-press ordering. The home row has 18+, Extensions, Offline
  files/media, Offline calls and Settings buttons.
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
- **Offline calls** — Wi-Fi Direct chat, audio calls, video calls and screen share with
  no internet, using the Air wire protocol (ECDH + AES-GCM, six-byte code check). Text,
  camera/gallery photos, videos, files and voice messages; offline pending queue; photo
  and voice attachments stay playable from the chat history; floating chat window and
  movable chat-head bubble; the foreground keep service holds the link after the app is
  closed or swiped away, so new messages still show a notification and a chat head;
  profile name/bio/avatar synced with the app and Google account
  profile; blocked users; WAV/MP4 call recording and export; encrypted chat history in
  AndroidKeyStore, included in Backup & sync with attachments up to 16 MB.
- **Settings and managers** — Storage and cache and Backup & sync now have their own
  icons and editable names like the other managers, and the rename button uses the new
  pencil icon; Download, Wi-Fi file transfer, Playback, Update, Privacy
  and App security managers; app lock with PIN, pattern and fingerprint; encrypted
  backup/restore (new SHA-256 envelope, old SHA-1 and EMB1 formats still open); themes
  (Normal, Liquid Glass, Frosted Glass; AMOLED dark); in-app updater.
- **Offline Toolbox and packs** — install the hash-verified 549-tool offline pack, block
  lists pack and logo/account photo packs; updates compare the manifest hash and version.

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

## Building

```powershell
$env:EVERYTHINGMOE_KEYSTORE = 'C:\path\to\everythingmoe.jks'
$env:EVERYTHINGMOE_STORE_PASS = '...'
$env:EVERYTHINGMOE_KEY_PASS = '...'
cd EverythingMoe
./fetch-libs.ps1
./check.ps1
./run-tests.ps1
./build.ps1 -AppFlavor lite
./build.ps1 -AppFlavor full
```

- `build.ps1` runs `check.ps1` first, compiles with `aapt2`/`javac`, shrinks with R8,
  stores native `.so` files and signs with `apksigner`. `-SplitAbi` writes one APK per
  ABI; `-AppBundle` also writes a signed `.aab` with bundletool.
- `check-libs.ps1` verifies every SHA-256 pin; `check-advisories.ps1` checks the pinned
  Maven coordinates against the OSV advisory database.
- `.github/workflows/smoke.yml` runs checks, plain-Java tests, the advisory check and a
  lite emulator smoke test. `.github/workflows/build.yml` publishes releases on `v*`
  tags, and `.github/workflows/check-libs.yml` runs weekly.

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

Apache License 2.0 — see [LICENSE](../LICENSE). Blocking lists keep EasyList /
EasyPrivacy terms. Report vulnerabilities through the repository Security tab; see
[SECURITY.md](../SECURITY.md).
