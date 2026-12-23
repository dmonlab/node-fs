# Node FS

A standalone Material 3 Expressive Android file manager (`com.dmonlab.nodefs`) built with Jetpack Compose. Single `:app` module, AGP 9.5.3, Kotlin 2.2.10, compile/target SDK 37.1, min SDK 26.

- **Package:** `com.dmonlab.nodefs`
- **License:** GPL-3.0-or-later
- **Releases:** [GitHub Releases](https://github.com/dmonlab/node-fs/releases)

## What is implemented

- **Local storage & navigation** — Storage roots (internal storage and mounted SD/external volumes), quick access for Downloads, Images, Documents, Audio, Archives and Trash. The Home storage card spans full width when alone and lays out up to two cards side by side when external storage or cloud/network storage (SMB, WebDAV, cloud drives; not SFTP/FTP) is saved; tapping a cloud card opens that connection. Images/Documents/Audio/Archives are virtual collections scanned across mounted volumes. Multi-tab browsing, a dual-pane layout on wide screens, Recent locations, categorized Pins, hidden-file toggle, search in the current folder or recursively (local and remote) with search history, list/grid toggle, sort by name, date modified, size or type with direction, and derived filter chips (`All`, `Unsorted`, `PDFs`, `Images`, …). Pull down to refresh Home, local folders, virtual collections, Trash and remote folders; external filesystem changes appear immediately after a pull or Refresh. Settings → Refresh controls chooses Pull only (default, Refresh buttons hidden), Button only (pull disabled), or Both. Folder browsing adds Up and Root actions, and tapping the current path (or More → Edit directory) opens a prefilled path tray for local folders and non-cloud remote servers.
- **Metadata** — Properties bottom sheet with format, recursive size/count, full path, modified date, POSIX permissions and MD5 / SHA-1 / SHA-256 checksums. Settings → Dates & timestamps switches modified dates between exact date and time, relative ages such as "1 min ago", and date-only display across local lists, remote folders, archives, Trash and Properties. File rows/cards show size and date without format descriptions to avoid clipping; the format is shown in the viewer header and Properties.
- **Creation & CRUD** — New folder, new file from blank/note/text/Kotlin/Python/JSON/HTML templates; copy, cut, move, rename, delete and compress are staged in the queue. Delete sends items to a local Trash (`.nodefs/trash` on primary storage, 30-day retention, restore / delete forever / empty). Multi-select uses long-press or checkboxes and a contextual action bar.
- **Persistent queue** — Room-backed staged operations (`PENDING`, `RUNNING`, `CONFLICT`, `FAILED`, `DONE`, `SKIPPED`) for Copy, Duplicate, Cut, Move, Rename, Delete, Compress and Extract. Conflicts pause the item and offer Overwrite / Keep both / Skip; failed items can be retried or removed; a running queue can be paused after the current action. The queue survives restarts; interrupted runs return to Staged and never auto-run.
- **Archives** — ZIP (ZIP64 as needed), TAR, TAR.GZ, TAR.BZ2, TAR.XZ, TAR.ZST and 7z via Apache Commons Compress + XZ + Zstandard. Create (Compress), browse contents, extract all through the queue, preview individual entries, and edit ZIP entries in place (add/replace file, rename entry, delete entry). Extraction and archive rewrites reject path traversal. Password-protected 7z archives prompt for their password on listing and preview, can be extracted through the queue (the password is stored encrypted with the Android Keystore for the run), and can be created from Compress by entering a 7z password.
- **Remote & cloud** —
  - SFTP (SSHJ) with trust-on-first-use SHA-256 host-key pinning, password or OpenSSH/PEM private-key authentication (optional encrypted passphrase) and the bundled full BouncyCastle provider for X25519/Ed25519 (Android's built-in "BC" provider is stripped and otherwise fails Curve25519 with `no such algorithm: X25519`)
  - FTP and explicit-TLS FTPS (Commons Net)
  - SMB 2/3 shares (SMBJ), paths `/share/folder`
  - WebDAV over HTTPS or HTTP (OkHttp PROPFIND/GET)
  - Cloud drives through the Storage Access Framework: any installed `DocumentsProvider` (Google Drive, OneDrive, Dropbox, Nextcloud, NAS apps) picked with the system folder chooser
  - Saved connection editor with Test connection, encrypted passwords/passphrases (AES-256-GCM key in Android Keystore), remote browsing, preview-by-download, Save to Downloads and remote pinning; Network filters Storage vs Transfer connections and can duplicate a connection
- **Local sharing server** — Settings → Local sharing server starts a foreground-service HTTP/WebDAV share for a chosen folder with optional HTTP Basic authentication and read-only mode (GET/HEAD/PROPFIND always; PUT/DELETE/MKCOL only when read-only is off).
- **Bookmarks** — Pin local folders/files, remote folders/files and network mounts. Pinned tab plus a preview row on Home.
- **APK inspector** — APK files open as archives with package label/ID, version code/name, min/target SDK, requested permissions, signing certificates (v1 JAR, v2, v3 and v3.1 scheme subjects plus SHA-256 fingerprints and validity), contents preview/extraction and an Install APK action through the system package installer.
- **Native viewers & editor** — Zoomable images (Coil with GIF/WebP/SVG support plus built-in TGA, ICO/CUR, baseline TIFF and embedded-JPEG RAW preview decoders), multi-page PDF (`PdfRenderer`), video (`VideoView`), audio player (`MediaPlayer`), EPUB reader (spine-ordered chapters with previous/next and chapter picker), sandboxed HTML rendering via `WebView` with scripts and network access disabled, font specimen viewer (TTF/OTF/TTC), Markdown renderer and syntax-highlighted text/code preview. Large text previews show the first 1.5 MB with a notice instead of failing. The built-in editor has syntax highlighting, line/char counts, unsaved-change guard, revert, atomic save, find/replace with match-case and match navigation, soft-wrap toggle, LF/CRLF/CR detection and switching, and clearer large-file errors. Unsupported formats offer "Open with…" and Share.
- **Audio metadata** — MP3 ID3v2/ID3v1 and FLAC Vorbis comments are read into the audio player card; MP3 and FLAC tags can be edited and saved atomically while preserving the audio stream (WAV RIFF INFO tags are read-only).
- **File encryption** — Encrypt or decrypt one or more local files from the file actions or selection bar using a password. Encrypted `.nfsenc` files use PBKDF2-HMAC-SHA256 key derivation and AES-256-GCM authenticated encryption, write atomically, and keep the original file in place.
- **System integration** — `ACTION_VIEW` ("Open with") for `content://` and `file://` URIs, `ACTION_SEND` / `ACTION_SEND_MULTIPLE` share targets, and shared-text-to-Markdown notes. Incoming files are copied to `Downloads/Node FS Inbox` so they can be edited, queued and re-shared. `FileProvider` exposes files to external apps via URI grants. APK files open the system package installer through "Open with"; Node FS declares `REQUEST_INSTALL_PACKAGES`, and Android 8+ prompts once to allow installing unknown apps from Node FS.
- **M3E UI** — `MaterialExpressiveTheme` with expressive motion, dynamic colour on Android 12+ (navy/periwinkle/coral fallback matching the icon), tonal large-shape cards, pill actions, bottom navigation with a queue badge, light/dark/system theme and a Settings screen. Forms, confirmations and action/sort menus open as bottom-sheet trays (`NodeFsTray` / `NodeFsActionTray`) instead of centered dialogs or anchored popup menus. The UI refinement pass adds edge-to-edge insets with multi-tab strips tucked under app bars, flexible large/medium app bars with native subtitles and pinned scroll behaviour, a `FloatingActionButtonMenu` for creating files/folders, connected `ToggleButton` groups for single-choice settings and search scope, `LoadingIndicator` / pull-to-refresh indicators, token shapes and emphasized typography with large-font and wide-screen containment, 48dp touch targets, outlined/filled bottom-nav icons with deduplicated TalkBack labels, light-scheme splash background, masked sharing-server passwords, and top-level fade-through transitions. Page navigation follows the latest m3e-template predictive-back spec: `enableOnBackInvokedCallback`, 280 ms full-width shared-axis forward slides, 300 ms scale/fade predictive pop transitions with opaque route surfaces, and progress-aware back previews for in-folder navigation and remote subfolders, while clean Viewer/Archive/Editor routes and remote roots let `NavHost` handle back.
- **Branding & icon** — adaptive launcher icon built from the supplied Node FS artwork: the transparent folder-and-hexagon mark is centred at 54dp in the 108dp foreground layer over a periwinkle `#C6D1FA` background, with a matching monochrome icon for Android 13+ themed icons and a branded Android 12+ splash (launcher mark on a black background, matching stock Google apps). The in-app brand mark appears in the Home top bar, the Home hero card and the Settings About card. With **Dynamic color off** it shows the original-colour icon; with **Dynamic color on** it switches to a monochrome mark tinted from the active Material You colour scheme.

## Permissions

- Android 11+ (API 30+): requires **All files access** (`MANAGE_EXTERNAL_STORAGE`). The Home banner opens the system settings page. On the emulator: `adb shell appops set com.dmonlab.nodefs MANAGE_EXTERNAL_STORAGE allow`.
- Android 8–10 (API 26–29): legacy storage permission is requested from the Home banner.
- Without access, the app still launches and can use app-specific/cloud content, but local listing and filesystem operations are limited.

## Architecture

```
app/src/main/java/com/dmonlab/nodefs/
  NodeFsApplication.kt, AppContainer.kt, MainActivity.kt
  data/
    model/           FileEntry, queue models, archive formats, remote models
    db/              Room entities, DAOs, NodeFsDatabase (v3, migrations 1→2→3)
    remote/          SFTP, FTP/FTPS, SMB, WebDAV, Cloud SAF, SecretVault, repository, factory
    FileClassifier, FileBrowserLogic, FileFormats, FileOps, FileTemplates
    ArchiveManager, OperationEngine, TrashStore, QueueRepository
    LocalFileRepository, SettingsStore, StorageAccess, IncomingHandler, BookmarkRepository
    EpubParser, TgaDecoder/IcoDecoder/TiffDecoder, AudioMetadata, FileCipher, ApkSignatureInspector
  ui/
    NodeFsApp.kt    NavHost, bottom bar, snackbar, incoming intent navigation
    browse/          Home, file browser, dialogs, folder picker, properties, Trash
    queue/           Queue screen + ViewModel
    network/         Connections, connection editor, remote browser
    pins/            Pinned screen + ViewModel
    viewer/          Viewer (image/PDF/video/audio/Markdown/code), editor, highlighter
    archive/         Archive browser + ViewModel
    settings/        Settings screen
    components/      Shared M3E components, bottom trays, icons, properties sheet
    theme/           MaterialExpressiveTheme wrapper + palette/typography
```

Manual DI lives in `AppContainer`; state is held by ViewModels with Room/DataStore flows. The filesystem and archive engines are plain JVM code so they can be unit tested without Android.

## Build

```bash
./gradlew :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Debug builds use the default debug signing config, the `Node FS Debug` label and `com.dmonlab.nodefs.debug` application ID so they can be installed alongside release builds; release/pre-release/beta/stable builds keep the official name and ID. Release signing reads Node FS's own `~/.android-keystores/node-fs.properties` (or a project-root `keystore.properties` for local convenience) with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Without it, release builds remain unsigned. Never commit `keystore.properties`, `*.jks` or `*.keystore`. On this VM, `assembleDebug` and `assembleRelease` automatically copy the built APK(s) to `/home/rgb/shared/node-fs/`.

## Release process

CI runs the JVM unit tests, debug and release builds, and lint on pushes and pull requests to `main` via `.github/workflows/ci.yml`.

Stable releases are built from clean `vMAJOR.MINOR.PATCH` tags by `.github/workflows/release.yml`. Before tagging, bump `versionName`/`versionCode` in `app/build.gradle.kts` and add a matching `## <versionName>` section to `CHANGELOG.md`. The workflow runs the JVM tests, builds and signs the release APK, verifies the package/version, embedded VCS revision and certificate fingerprint, and publishes `Node-FS-<versionName>.apk` with a `.sha256` file on the GitHub release.

The workflow reads these protected GitHub `release` environment secrets: `RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD`. Never move a release tag or overwrite published assets.

## Verification status

- `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug` — **all pass** after Phases 5–6 (24 MB debug APK, 18 MB signed release APK copied to `/home/rgb/shared/node-fs/`; release certificate V2 SHA-256 `7C:F1:07:21…`).
- `./gradlew :app:testDebugUnitTest` — **passes**, 100 JVM tests in `app/src/test/java/com/dmonlab/nodefs/data/`:
  - `FileClassifierTest` — extensions, kinds, MIME types, format labels, filters and derived filter chips.
  - `FileBrowserLogicTest` — natural ordering, folder-first sorting by name/date/size/type, filtering.
  - `FileOpsTest` — copy/move/delete, unique names, filename sanitisation, validation, size measurement.
  - `FileTemplatesAndTrashTest` — template lookup/name resolution, trash naming and move-to-trash.
  - `ArchiveManagerTest` — ZIP/TAR/TAR.GZ/TAR.BZ2/TAR.XZ/TAR.ZST/7z round-trips, listings, single-entry extraction, conflicts, zip-slip rejection and in-place ZIP entry editing.
  - `OperationEngineTest` — copy/duplicate/cut/move/rename/delete/compress/extract, conflict pause, overwrite/keep-both/skip policies.
  - `RemoteModelsTest` — remote path normalisation, ports, connection draft validation, queue source encoding and Home storage-card source classification (excluding SFTP/FTP/FTPS).
  - `NodeFsSecurityTest` — bundled BouncyCastle provider exposes X25519 key factory/generator/agreement and Ed25519 keys under "BC".
  - `LocalHttpServerTest` — HTTP listing/download, Basic auth, traversal rejection, read-only vs writable PUT and WebDAV PROPFIND.
  - `MaterialYouStyleTest` — Material You style scheme builder for platform/default, light/dark and distinct variants.
  - `FileFormatsTest` — exact date/time, date-only, relative ("1 min ago", "2 hrs ago", future spans) and timestamp style dispatch formatting.
  - `EpubParserTest` — container/OPF spine order, metadata, chapter text/entity extraction, fallback HTML ordering and empty-EPUB errors.
  - `ImageDecodersTest` — TGA true-colour/RLE/grayscale/origin/overflow, ICO DIB+PNG+AND-mask, RAW JPEG preview and TIFF little/big-endian, PackBits, predictor, LZW and orientation decoders.
  - `TextEditingTest` / `AudioMetadataTest` — line-ending detection/conversion and find/replace helpers; MP3 ID3v2/ID3v1, FLAC Vorbis comment and WAV INFO tag reading/writing with audio payload preservation.
  - `FileCipherAndEncryptedArchiveTest` — AES-GCM/PBKDF2 encrypt/decrypt round-trips and wrong-password rejection; password-protected 7z create/listing/preview/extract through the archive manager and operation engine.
  - `ApkSignatureInspectorTest` — v1 PKCS#7, v2 and v3 APK signing block certificate extraction and fingerprints.
- Emulator flow checks (API 36, software GPU) — **passes** with sample files in `Download`, `Pictures`, `Documents`, `Music` and `NodeFSDemo`. Verified end-to-end: Home and storage summary; list/grid browsing with derived filter chips; Markdown viewer and editor save (confirmed on disk); PDF viewer; Properties sheet with MD5/SHA-1/SHA-256; archive browser entry preview; staged extract run; extract conflict resolved with Keep both (`Download (1)`); delete → Trash → Restore; images virtual collection, grid thumbnails and image viewer; new folder; new file from Markdown template → editor; compress staged/run (ZIP content verified); pin/unpin and Pinned tab; Network connections empty state; Settings → Dates & timestamps exact/relative/date-only modes (live list updates verified for exact and relative); pull-to-refresh in Download surfacing an externally created file (`PullTest.txt`); predictive back mid-gesture shared-axis slide from Settings to Home (`20261222-124744-predictive-back-settings-mid2.png`), plus back gesture from Viewer and nested Browse folders; APK "Open with → Package installer" reaches the system install prompt after the `REQUEST_INSTALL_PACKAGES` fix. Bottom-tray UI verified on API 36: full-height connection editor tray (scrollable form, pinned Test/Save actions), file actions tray, rename tray (prefilled text selected), compress tray, destructive confirmation tray, connection actions tray and remove-connection confirmation tray; other menus share the same `NodeFsTray` / `NodeFsActionTray` components. **Live SFTP verified** on API 36 against a temporary local OpenSSH 9.6 server with an Ed25519 host key and Curve25519 key exchange: connection Test reported items found, connection saved, directory listing/navigation worked, and a remote Markdown file downloaded for preview. Remote protocol work now runs off the main thread (Test/Save use `Dispatchers.IO`) so slow servers don't freeze the UI. Branding verified on API 36: launcher icon in the app drawer (`20261221-152228-launcher-app-drawer.png`), dynamic-colour on/dark with tinted monochrome brand marks (`20261221-152202-brand-dynamic-on-home.png`), dynamic-colour off/dark with original-colour marks (`20261221-152215-brand-dynamic-off-home.png`), static light/dark palettes (`20261221-152024-brand-home-static-light.png`, `20261221-151954-brand-home-static-dark.png`) and Settings About (`20261221-151946-brand-settings-about.png`). Screenshot evidence is in `/home/rgb/shots/node-fs/`. No crash trace was recorded.
- Phase 5–6 emulator checks (API 36, software GPU) — **passes** on `com.dmonlab.nodefs.debug` with screenshots in `/home/rgb/shots/node-fs/`: EPUB reader (`phase5-epub.png`, `phase5-epub-fixed.png`, chapter 2 `phase5-epub-chapter2.png`), HTML WebView (`phase5-html-fixed2.png`), font specimen (`phase5-font2.png`), TGA/ICO/TIFF (`phase5-tga.png`, `phase5-ico2.png`, `phase5-tiff2.png`), MP3 player + tag editor (`phase5-mp3.png`, `phase5-mp3-edit.png`, `phase5-mp3-tagged.png`), editor find/replace + line-ending menu (`phase5-editor.png`, `phase5-editor-find.png`, `phase5-editor-options.png`, save verified on disk with CRLF preserved then switched to LF), `.nfsenc` encrypt/decrypt with wrong-password rejection (`phase5-encrypt-dialog.png`, `phase5-decrypt-wrong.png`, decrypted content verified on disk), password-protected 7z prompt/unlock/preview (`phase5-7z-prompt.png`, `phase5-7z-wrong.png`, `phase5-7z-unlocked2.png`, `phase5-7z-preview.png`) and APK v2 signature inspector (`phase5-apk-inspector.png`).
- UI refinement pass (AGY design audit + Material 3 Expressive parity) — **passes**: `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug` is green after the 25-file UI/resource pass; emulator checks on API 36 (dark + light) verified Home, multi-tab strip, Browse list + FAB menu, selection action bar, Network, Queue, Pinned, Settings (connected toggle groups, masked server password, scrolled/native-subtitle app bars), Viewer, light-theme parity and reset-to-System: `20261222-205257-ui-refine-home.png`, `20261222-205402-ui-refine-home-tabs.png`, `20261222-205340-ui-refine-browse.png`, `20261222-205350-ui-refine-fab-menu.png`, `20261222-205537-ui-refine-selection.png`, `20261222-205427-ui-refine-network.png`, `20261222-205435-ui-refine-queue.png`, `20261222-205437-ui-refine-pinned.png`, `20261222-205313-ui-refine-settings-top.png`, `20261222-205329-ui-refine-settings-bottom.png`, `20261222-205456-ui-refine-settings-light.png`, `20261222-205500-ui-refine-home-light.png`, `20261222-205525-ui-refine-viewer.png`.
- Template mechanics (`2867f17`, `733e979`) — **integrated and verified**: content Scaffolds use `WindowInsets.safeDrawing`; tray actions, confirmations and the create-file flow hide before navigating via `NodeFsTrayState.hideAndThen`; shared APK handoff root supports `-PsharedApkRoot` / `SHARED_APK_ROOT`; backup disabled and night-safe themes were already present. `./gradlew :app:testDebugUnitTest :app:assembleRelease :app:lintDebug` passes; signed release APK (18 MB, version 1.1.0, V2 certificate SHA-256 `7cf10721…`) copied to `/home/rgb/shared/node-fs/app-release.apk`. Emulator check on API 36 installed the signed release build and verified Home (`20261222-211531-template-safe-home.png`) and file-actions tray → viewer transition (`20261222-211634-template-safe-viewer.png`).
- **Not yet done:** live protocol connection tests against FTP/FTPS, SMB, WebDAV and cloud endpoints (SFTP is verified live); failure/retry queue path in the UI; individual large-font spot checks for every tray variant; instrumentation tests. Encrypted ZIP archives aren't supported (password protection is implemented for 7z); RAW preview uses the largest embedded JPEG and doesn't demosaic RAW sensor data; TIFF support is baseline (uncompressed/PackBits/LZW, chunky 8/16-bit/packed); WAV tag editing is read-only.
- Deprecation warnings remain for a few Compose 1.13 text/transform APIs (`PasswordVisualTransformation`, `BasicTextField` legacy overload, `VisualTransformation`/`OffsetMapping`, `rememberTransformableState`, `Slider`) plus `SevenZFile(File)` and `FTPClient.setDataTimeout`; they compile and work but can be migrated later.

## Suggested next steps

1. Live-test the remaining remote backends against local FTP/FTPS/SMB/WebDAV servers and a SAF cloud provider on the emulator; fix any protocol/runtime issues found.
2. Add instrumentation tests or a scripted emulator flow for the remaining UI paths (queue retry after an externally induced failure, Settings, on-device protocol tests).

## M3E template check

This app is built on mechanics from [`m3e-template`](https://github.com/dmonlab/m3e-template) (local: `~/projects/m3e-template`; see its `CHANGELOG.md`). **Baseline reviewed:** `733e979` (2026-12-22).

When working on Node FS, do a quick check for template changes newer than the baseline:

```bash
git -C ~/projects/m3e-template log --oneline 733e979..HEAD
```

If any commits or changelog entries are new, summarize the targeted mechanics relevant to Node FS and notify the user to decide whether to integrate them. Do not integrate template changes silently or advance the baseline until the user decides; after integrating or consciously skipping them, update this section with the new baseline and status.

| Template mechanic | Status |
|---|---|
| Shared-element back compliance and safe insets (`2867f17`) | Safe insets integrated — all content `Scaffold`s use `WindowInsets.safeDrawing` (the root scaffold keeps explicit zero insets and manages the bottom bar/snackbar). Shared-element fade branch not applicable — no shared element in Node FS navigation. |
| Hardened template defaults (`733e979`) | Integrated — `allowBackup=false` and night-safe launch themes were already present; tray actions, confirmations and create-file flow hide their bottom sheet before navigating/follow-up actions (`NodeFsTrayState.hideAndThen`); shared APK handoff root is configurable with `-PsharedApkRoot=<path>` or `SHARED_APK_ROOT` (default `~/shared`). |
| Shared-element predictive back (`95b25f6`) | Not integrated — no shared element in current navigation. |
| Predictive-back page motion (`672aa05`, `82b60f0`, `47b0ffe`) | Integrated — 280 ms shared-axis forward slides, explicit scale/fade predictive pop transitions, opaque destination surfaces, `enableOnBackInvokedCallback` and progress-aware in-folder back. |
| Predictive-back test harness (`672aa05`) | Not applicable — template-only placeholder routes. |
| Signing-secret ignore rules (`4021760`) | Integrated — `.gitignore` excludes signing properties and keystores. |
| Debug identity, APK handoff and per-app release signing (`162a758`) | Integrated — `.debug` suffix/label, own `node-fs.properties`, shared APK copy finalizers. |
| Minimal M3E scaffold (`94c54e2`) | Integrated — `MaterialExpressiveTheme`, `MotionScheme.expressive()`, dynamic colours and expressive fallback. |

## License

Node FS is free software licensed under the **GNU General Public License v3.0 or later (GPL-3.0-or-later)**. See [`LICENSE`](LICENSE) for the full text.
