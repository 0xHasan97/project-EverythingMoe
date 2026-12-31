# EverythingMoe — open plan (2026-12-28, at v1.201)

This file lists only what is still open. Items fixed or added in v1.197, v1.198, v1.199,
v1.200 and v1.201 were removed. No Gradle: builds use `build.ps1`, checks use `check.ps1`, tests use
`run-tests.ps1`.

## 0. Fixed rule — do not change the storage layer again

- `AllFiles.java` and `FolderBrowser.java` stay on **direct file access**. The app keeps the
  "All files access" opt-in (`MANAGE_EXTERNAL_STORAGE` in `AndroidManifest.xml`,
  `Extras.allFilesEnabled`). Do not remove that permission or that screen.
- **Do not rewrite `AllFiles.java` or `FolderBrowser.java` to SAF** (Storage Access Framework).
  Do not add SAF tree pickers, SAF document listing, or SAF archive extract.
- This rule holds for every release.

## 1. PDF toolbox — still open

Entry points: Tools > Documents > **PDF toolbox** and FileViewer menu > **PDF tools**.
PDF objects use PdfBox-Android 2.0.27.0; no BouncyCastle is bundled.

- **OCR PDF**: no on-device OCR engine is bundled (no ML Kit/Tesseract). Scanned PDFs with no
  text layer say so in the convert/summary/compare tools.
- **Strict PDF/A validation**: Archive PDF now flattens pages, writes a `%PDF-1.7` header,
  sRGB ICC output intent, matching Info/XMP `pdfaid` part 2 conformance B metadata and
  requires no fonts or scripts. A full ISO 19005-2 validator is not bundled, so the export
  is not formally certified and round-trip validation is still open.
- **Digital certificate signing**: only the visual signature is shipped; no PKCS#7 signing.
- **Text-only conversions**: PDF to Word/PowerPoint/Excel keeps text only (no pictures,
  tables or exact layout). HTML to PDF does not keep CSS layout; Word/PowerPoint/Excel to
  PDF are basic text/table renderings.
- **Large files**: several conversion paths build the document in memory; add streaming or
  page-batch handling for very large PDFs if this becomes a problem.
- **Cloud AI and translation**: no cloud summarizer; summary is offline extractive and
  Translate opens Google Translate in the browser with the first 4500 characters instead of
  translating in the app.

## 2. Office and documents — still open

Built-in Office reads/saves `.txt`, `.docx`, `.xlsx` and `.pptx`; `NewDocs` creates those
plus `.pdf`. Legacy binary `.doc`, `.xls` and `.ppt` are not supported.

- **Word**: tables, images, lists and page layout are not preserved; basic styled
  paragraphs only.
- **Excel**: formulas are not recalculated; charts, cell formatting and column widths are
  not preserved.
- **PowerPoint**: images, layouts, shapes, add/remove slides and a presentation view are not
  included.

## 3. Archives and files — still open

- Password-protected 7z, WinZip AES ZIP, ZipCrypto ZIP and RAR/RAR5 open. Mixed archives
  skip unreadable entries and report how many files could not be read.
- **Multi-volume archives** (split `.z01`/`.part1.rar`/`.7z.001` sets) are not supported.

## 4. Release packaging — still open

- Full carries FFmpegKit and ships **arm64-v8a only**; lite carries WireGuard only and ships
  arm64-v8a + armeabi-v7a. Full does not install on 32-bit ARM phones.
- Release CI builds the two universal APKs and the content packs only; the duplicate
  App Bundles and per-ABI APKs were removed in v1.201. It checks pinned Maven coordinates
  against OSV advisories. The full build is not smoke-tested on an x86_64 emulator because
  its FFmpeg native code is arm64 only; decide whether a full x86_64 test build is worth
  the extra size and CI time.

## 5. Phone verification backlog (RMX5003)

Checked on the phone at v1.199: WinZip AES ZIP open with password and extract-all (both
entries), mixed ZIP with an unsupported entry (good entry extracted, bad entry skipped),
rotated-page text redaction (one match blacked out and removed), PDF/A-2b archive marker
output (PDF 1.7 header, sRGB ICC output intent, XMP `pdfaid` part 2/B), lite launch and
version.

Still not checked on the phone:

- Remaining PDF toolbox tools: PdfBox text extraction, forms, password protect/unlock,
  compare, area redaction, rotate/organize/merge/split, repair, scans and images to PDF.
- Archive password changes and extract-all for ZipCrypto and 7z.
- Rich Office viewing and editing; picker and subtitle multi-select.
- Full-build FFmpeg playback (Dolby/DTS decode) and MP3 conversion.
- v1.198 security pass: Google Connect external-link handoff, backup restore (EMB1 and
  EMB2) and old lock-hash migration. Browser file selection with content access off was
  checked at v1.198.
- Live userscript `@connect` allowlist and DNS pinning on a real site (the matcher and
  pinned-client logic are covered by plain-Java tests and source checks).

## 6. New possibilities / optional implementations

- On-device OCR (ML Kit or a Tesseract pack) for PDF and image-to-text.
- Bundled PDF/A validator or veraPDF integration; certificate-based PDF signing with
  BouncyCastle.
- On-device translation (ML Kit) and an optional user-supplied cloud AI key for summaries.
- Multi-volume archive support.
- Full-build emulator smoke tests with a separate x86_64 native configuration.

## 7. Notes

- Do not embed Univer or quickLiquid (evaluated 2026-12-24): Univer free core has no
  XLSX/DOCX import/export, quickLiquid is a web-only library. `Glass.java` covers the native
  blur switch.
- Patchright and QUANT (evaluated 2026-12-24) are desktop tools; nothing from them runs in
  the app.

## 8. Feature plan — phone assistant and LAN tools (started v1.209)

Inspired by Homedroid 2.1.1 and Ultron 1.0.11. Everything stays native Java with no new
third-party dependency, no Gradle and no change to the storage layer (section 0).

- **v1.209 (this batch): quick actions, assistant, LAN tools.**
  - `Commands.java`: plain-Java parser for typed or spoken commands (unit tested).
  - `QuickActions.java`: torch, battery, media volume, timer, alarm, open app by name.
  - `NetTools.java`: Wake on LAN magic packet, local IPv4, /24 scan for open ports.
  - `AssistantActivity.java`: one screen with quick actions, timers and alarms, a command
    box with speech input (`RecognizerIntent`) and a spoken reply (`TextToSpeech`),
    Wake on LAN and a network scan. Opened from Tools > Assistant & network.
- **v1.210 (done): AI manager and floating assistant.** Settings > Tools > AI manager holds
  the assistant chat (`AiChatActivity`), the floating bubble (`FloatingAiService`), voice
  input and spoken replies, an OpenAI-compatible AI engine (`AiClient`, key sealed with the
  phone keystore, plain HTTP only for a local server), phone actions shared with the quick
  tools (`AiActions`, `AiChat`), and the optional accessibility agent (`PilotService`, off
  until enabled in Android settings).
- **v1.211 (done): Ultron-style AI home and settings.** Home gets an AI icon right of
  Offline calls that opens `AiHomeActivity` (red orb with three looks and seven colours,
  greeting, chips, Ask Ultron bar, chat sheet with Chat/Activity/My PC, `AiChats`).
  Settings > AI manager (`AiManagerActivity`) matches Ultron's Settings and opens
  `AiSettingsActivity` pages: AI and keys (`AiKeys`, OpenRouter/NVIDIA/Google/Claude/OpenAI,
  Another AI), Your PC link, Voice and language, Conversation, Look and theme, Support,
  About. `AiClient` rotates free providers and adds the Claude message format.
- **v1.212 (done): PC QR pairing and Gemma model manager.** `QrScanActivity` (Camera2
  preview + ZXing core, pinned in fetch-libs) scans the PC QR and links `PcLink`; the
  Gemma page (`GemmaActivity`) downloads or picks a GGUF model with progress and space
  checks and connects a local runtime server (Termux `llama-server` attempt + probe).
- **v1.213 (done): three.js orb, AI input, LFM3 Omni and offline call upgrades.**
  `Orb3DView` + `assets/orb3d.html`/`three.min.js` draw the orb; the AI bar has attach
  (photo, camera, screen share via `ScreenShotService`), send, floating toggle and the
  assistant name; messages select for reply/copy/react/delete; `Gemma.java` lists LFM3
  Omni Q6_K/Q8_0 plus the mmproj image input; Your PC is removed from the menus; offline
  calls add auto-connect on Find phones, `CallNet` online/offline state, video
  thumbnails, autoplay, message actions and remote stop of screen share.
- **v1.214: local media server and web dashboard.** Extend the Wi-Fi share server with
  folder streaming (HTTP Range), a dashboard page with a token link and browser playback.
- **v1.215: camera monitor and routines.** Motion-triggered photo capture saved in
  Download/EverythingMoe, plus scheduled briefs (battery, storage, alarms) on the dashboard.
- **Later:** on-device AI pack from a user-installed model file (no model inside the APK),
  step-by-step shortcuts, more agent actions, chat history sync in Backup & sync.
- **Not planned:** bundled proot Alpine stack, bundled model weights, Tailscale, cloudflared,
  SSH server, home launcher replacement.

## 9. Rules for every release

- Do not change the storage layer (section 0).
- Bump `versionName` and `versionCode` in `AndroidManifest.xml`; the tag must be `v<versionName>`.
- Build lite + full, `check.ps1` passes, `run-tests.ps1` passes, phone test on RMX5003, phone
  left on launcher.
- Commit, tag `vX.YZ`, push. Add `release-notes/vX.YZ.md` with Added, Fixed,
  Removed and Unchanged sections before the tag. CI publishes the release assets and uses
  that file as the release body. Check the assets and their digests.
- Do not add `Ui.label(…, "literal")` with a literal; use `strings.xml` + `values-bn/strings.xml`.
- Do not add new `catch (... ignored)` (cap 436).
- No raw `new Thread(` outside `Bg.java`; no `Executors.new` outside `Bg.java`/`DnsVpnService.java`.
