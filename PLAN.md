# EverythingMoe — open plan (2026-12-27, at v1.197)

This file lists only what is still open. The full audit of both flavors done at v1.197 is
recorded below with the findings that still need work; items fixed in v1.197 were removed.
No Gradle: builds use `build.ps1`, checks use `check.ps1`, tests use `run-tests.ps1`.

## 0. Fixed rule — do not change the storage layer again

- `AllFiles.java` and `FolderBrowser.java` stay on **direct file access**. The app keeps the
  "All files access" opt-in (`MANAGE_EXTERNAL_STORAGE` in `AndroidManifest.xml`,
  `Extras.allFilesEnabled`). Do not remove that permission or that screen.
- **Do not rewrite `AllFiles.java` or `FolderBrowser.java` to SAF** (Storage Access Framework).
  Do not add SAF tree pickers, SAF document listing, or SAF archive extract.
- This rule holds for every release.

## 1. Open security and privacy findings

- **Wi-Fi transfer certificate**: `WifiShareActivity` still serves TLS from the static
  `assets/wifishare.p12` with its password in the APK. The private key is extractable, so any
  copy of the app can impersonate the endpoint; every client also sees a self-signed warning.
  Generate a per-session key/certificate (or pin the session token in the client flow).
- **Main browser WebView content access**: `BrowserActivity` keeps
  `setAllowContentAccess(true)` for file-input compatibility. Test turning it off without
  breaking uploads; popup and toolbox WebViews already disable it.
- **Password KDFs**: app lock and backups still use PBKDF2-HMAC-SHA1 (120,000 and 150,000
  rounds). Prefer PBKDF2-HMAC-SHA256 where the platform supports it, with a versioned hash
  and migration on successful unlock/open; backups need a format version bump.
- **Google Connect WebView**: `GoogleConnectActivity` loads Google pages with third-party
  cookies and no host restriction in its `WebViewClient`. Limit navigation to Google hosts
  and open other links in the browser instead of the sign-in WebView.
- **Userscript bridge residual risk**: requests now reject private/reserved hosts, check
  every redirect and cap methods, headers and body. DNS is resolved again when the socket
  opens (strict DNS-rebinding defense would pin the checked address), and any page that
  holds the bridge token can make public cross-origin requests; review whether requests
  should also follow the script's `@match`/`@connect` rules.
- **README drift**: `README.md` still links the v1.181 release and describes old version
  numbers and feature layout. Refresh it to match the current app.

## 2. PDF toolbox — still open

Entry points: Tools > Documents > **PDF toolbox** and FileViewer menu > **PDF tools**.
PDF objects use PdfBox-Android 2.0.27.0; no BouncyCastle is bundled.

- **OCR PDF**: no on-device OCR engine is bundled (no ML Kit/Tesseract). Scanned PDFs with no
  text layer say so in the convert/summary/compare tools.
- **Strict PDF/A compliance**: Archive PDF is flattened but not validated PDF/A; a real
  PDF/A needs an embedded sRGB ICC profile, output intent and a validator.
- **Digital certificate signing**: only the visual signature is shipped; no PKCS#7 signing.
- **Text-only conversions**: PDF to Word/PowerPoint/Excel keeps text only (no pictures,
  tables or exact layout). HTML to PDF does not keep CSS layout; Word/PowerPoint/Excel to
  PDF are basic text/table renderings.
- **Redaction limits**: Redact text skips PDFs with page rotation (area redaction works).
- **Large files**: several conversion paths build the document in memory; add streaming or
  page-batch handling for very large PDFs if this becomes a problem.
- **Cloud AI and translation**: no cloud summarizer; summary is offline extractive and
  Translate opens Google Translate in the browser with the first 4500 characters instead of
  translating in the app.

## 3. Office and documents — still open

Built-in Office reads/saves `.txt`, `.docx`, `.xlsx` and `.pptx`; `NewDocs` creates those
plus `.pdf`. Legacy binary `.doc`, `.xls` and `.ppt` are not supported.

- **Word**: tables, images, lists and page layout are not preserved; basic styled
  paragraphs only.
- **Excel**: formulas are not recalculated; charts, cell formatting and column widths are
  not preserved.
- **PowerPoint**: images, layouts, shapes, add/remove slides and a presentation view are not
  included.

## 4. Archives and files — still open

- Password-protected 7z and ZipCrypto ZIP work; **AES ZIP** and **RAR5/unsupported methods**
  still show a clear "cannot open" message. Needs an AES ZIP (WinZip AES) decoder and a
  newer RAR5-capable backend.
- Password-protected archives with unsupported compression inside still fail per entry;
  add clearer per-entry errors when a mixed archive is partly readable.

## 5. Full vs lite and release packaging

- Full carries FFmpegKit and ships **arm64-v8a only**; lite carries Media3 only and ships
  arm64-v8a + armeabi-v7a. Full therefore does not install on 32-bit ARM phones and neither
  APK targets x86 emulators; decide whether to add armeabi-v7a full or x86 test builds.
- The release workflow publishes the two universal APKs plus content packs. `build.ps1`
  supports `-SplitAbi` and `-AppBundle`, but CI does not produce per-ABI APKs or an `.aab`;
  add a Play/App Bundle job if that distribution is wanted.
- CI smoke launches five screens on an x86_64 emulator with the lite build only; no
  automated phone smoke for full FFmpeg playback or the PDF/Office screens.

## 6. Phone verification backlog (RMX5003)

- PDF toolbox: PdfBox text extraction, forms, password protect/unlock, compare, redaction,
  rotate/organize/merge/split, repair/archive, scans and images to PDF.
- Archive password changes and extract-all for ZipCrypto and 7z.
- Rich Office viewing and editing; picker and subtitle multi-select.
- Full-build FFmpeg playback (Dolby/DTS decode) and MP3 conversion.
- v1.197 Player Settings notification prompt for background playback (the lock
  cooldown was verified on the phone: persistence across force-stop and timed unlock).

## 7. New possibilities / optional implementations

- On-device OCR (ML Kit or a Tesseract pack) for PDF and image-to-text.
- Strict PDF/A export with ICC profile + validator; certificate-based PDF signing with
  BouncyCastle.
- On-device translation (ML Kit) and an optional user-supplied cloud AI key for summaries.
- AES ZIP and RAR5 decoding; multi-volume archive support.
- Per-session Wi-Fi transfer certificate with a short pairing code instead of a bundled key.
- PBKDF2-HMAC-SHA256 migration for lock hashes and backup files.
- Per-ABI APKs and an `.aab` release artifact; full-build emulator smoke tests.
- Automated dependency advisory check alongside the pinned SHA-256 library checks.

## 8. Notes

- Do not embed Univer or quickLiquid (evaluated 2026-12-24): Univer free core has no
  XLSX/DOCX import/export, quickLiquid is a web-only library. `Glass.java` covers the native
  blur switch.
- Patchright and QUANT (evaluated 2026-12-24) are desktop tools; nothing from them runs in
  the app.

## 9. Rules for every release

- Do not change the storage layer (section 0).
- Bump `versionName` and `versionCode` in `AndroidManifest.xml`; the tag must be `v<versionName>`.
- Build lite + full, `check.ps1` passes, `run-tests.ps1` passes, phone test on RMX5003, phone
  left on launcher.
- Commit, tag `vX.YZ`, push. CI publishes the release assets. Check them and their digests.
- Do not add `Ui.label(…, "literal")` with a literal; use `strings.xml` + `values-bn/strings.xml`.
- Do not add new `catch (... ignored)` (cap 436).
- No raw `new Thread(` outside `Bg.java`; no `Executors.new` outside `Bg.java`/`DnsVpnService.java`.
