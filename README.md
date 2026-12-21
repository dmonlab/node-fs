# Lattice Files

A standalone Material 3 Expressive Android file manager (`com.dmonlab.lattice`) built with Jetpack Compose. Single `:app` module, AGP 9.5.3, Kotlin 2.2.10, compile/target SDK 37.1, min SDK 26.

## What is implemented

- **Local storage & navigation** — Storage roots (internal storage and mounted SD/external volumes), quick access for Downloads, Images, Documents, Audio, Archives and Trash. Images/Documents/Audio/Archives are virtual collections scanned across mounted volumes. List/grid toggle, sort by name, date modified, size or type with direction, and derived filter chips (`All`, `Unsorted`, `PDFs`, `Images`, …).
- **Metadata** — Properties bottom sheet with format, recursive size/count, full path, modified date, POSIX permissions and MD5 / SHA-1 / SHA-256 checksums.
- **Creation & CRUD** — New folder, new file from blank/note/text/Kotlin/Python/JSON/HTML templates; copy, cut, move, rename, delete and compress are staged in the queue. Delete sends items to a local Trash (`.lattice/trash` on primary storage, 30-day retention, restore / delete forever / empty). Multi-select uses long-press or checkboxes and a contextual action bar.
- **Persistent queue** — Room-backed staged operations (`PENDING`, `RUNNING`, `CONFLICT`, `FAILED`, `DONE`, `SKIPPED`) for Copy, Cut, Move, Rename, Delete, Compress and Extract. Conflicts pause the item and offer Overwrite / Keep both / Skip; failed items can be retried or removed. The queue survives restarts; interrupted runs return to Staged and never auto-run.
- **Archives** — ZIP, TAR, TAR.GZ and 7z via Apache Commons Compress + XZ. Create (Compress), browse contents, extract all through the queue, and preview individual entries. Extraction rejects path traversal.
- **Remote & cloud** —
  - SFTP (SSHJ) with trust-on-first-use SHA-256 host-key pinning
  - FTP and explicit-TLS FTPS (Commons Net)
  - SMB 2/3 shares (SMBJ), paths `/share/folder`
  - WebDAV over HTTPS or HTTP (OkHttp PROPFIND/GET)
  - Cloud drives through the Storage Access Framework: any installed `DocumentsProvider` (Google Drive, OneDrive, Dropbox, Nextcloud, NAS apps) picked with the system folder chooser
  - Saved connection editor with Test connection, encrypted passwords (AES-256-GCM key in Android Keystore), remote browsing, preview-by-download, Save to Downloads and remote pinning
- **Bookmarks** — Pin local folders/files, remote folders/files and network mounts. Pinned tab plus a preview row on Home.
- **Native viewers & editor** — Zoomable images (Coil with GIF/WebP/SVG support), multi-page PDF (`PdfRenderer`), video (`VideoView`), audio player (`MediaPlayer`), Markdown renderer, syntax-highlighted text/code preview. Built-in editor with highlighting, line/char counts, unsaved-change guard, revert, and atomic save. Unsupported formats offer "Open with…" and Share.
- **System integration** — `ACTION_VIEW` ("Open with") for `content://` and `file://` URIs, `ACTION_SEND` / `ACTION_SEND_MULTIPLE` share targets, and shared-text-to-Markdown notes. Incoming files are copied to `Downloads/Lattice Inbox` so they can be edited, queued and re-shared. `FileProvider` exposes files to external apps via URI grants.
- **M3E UI** — `MaterialExpressiveTheme` with expressive motion, dynamic colour on Android 12+ (jade/amber fallback), expressive typography, tonal large-shape cards, pill actions, bottom navigation with a queue badge, light/dark/system theme and a Settings screen.

## Permissions

- Android 11+ (API 30+): requires **All files access** (`MANAGE_EXTERNAL_STORAGE`). The Home banner opens the system settings page. On the emulator: `adb shell appops set com.dmonlab.lattice MANAGE_EXTERNAL_STORAGE allow`.
- Android 8–10 (API 26–29): legacy storage permission is requested from the Home banner.
- Without access, the app still launches and can use app-specific/cloud content, but local listing and filesystem operations are limited.

## Architecture

```
app/src/main/java/com/dmonlab/lattice/
  LatticeApplication.kt, AppContainer.kt, MainActivity.kt
  data/
    model/           FileEntry, queue models, archive formats, remote models
    db/              Room entities, DAOs, LatticeDatabase (v1, 4 tables)
    remote/          SFTP, FTP/FTPS, SMB, WebDAV, Cloud SAF, SecretVault, repository, factory
    FileClassifier, FileBrowserLogic, FileFormats, FileOps, FileTemplates
    ArchiveManager, OperationEngine, TrashStore, QueueRepository
    LocalFileRepository, SettingsStore, StorageAccess, IncomingHandler, BookmarkRepository
  ui/
    LatticeApp.kt    NavHost, bottom bar, snackbar, incoming intent navigation
    browse/          Home, file browser, dialogs, folder picker, properties, Trash
    queue/           Queue screen + ViewModel
    network/         Connections, connection editor, remote browser
    pins/            Pinned screen + ViewModel
    viewer/          Viewer (image/PDF/video/audio/Markdown/code), editor, highlighter
    archive/         Archive browser + ViewModel
    settings/        Settings screen
    components/      Shared M3E components, icons, properties sheet
    theme/           MaterialExpressiveTheme wrapper + palette/typography
```

Manual DI lives in `AppContainer`; state is held by ViewModels with Room/DataStore flows. The filesystem and archive engines are plain JVM code so they can be unit tested without Android.

## Build

```bash
./gradlew :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Debug builds use the default debug signing config. Release signing is intentionally not configured.

## Verification status (paused checkpoint)

- `./gradlew :app:compileDebugKotlin` — **passes**.
- `./gradlew :app:assembleDebug` — **passes** (22 MB debug APK produced).
- Emulator smoke test (API 36, software GPU): app installs, launches, reaches Home and renders the home screen (hero, storage card, quick access, bottom navigation) without crashing. The first launch was very slow under emulator contention (ANR dialog from ~79 s first frame); a second launch displayed in ~13 s with no ANR. No crash trace was recorded.
- **Not yet done:** automated unit tests, full end-to-end emulator flow checks (browse, create/edit, queue run/conflict/retry, Trash restore, archive create/extract, pins, settings), live protocol connection tests against real/embedded SFTP/FTP/SMB/WebDAV/cloud endpoints, and UI polish from screenshots.
- Deprecation warnings remain for a few Compose 1.13 APIs (`rememberModalBottomSheetState`, `PasswordVisualTransformation`, `BasicTextField` string overload, `VisualTransformation`, `rememberTransformableState`, `Slider`); they compile and work but can be migrated later.

## Suggested next steps

1. Add JVM unit tests: classification/filters/sorting, queue engine (copy/move/rename/delete/compress/extract, conflicts, keep-both, retry), trash store, archive round-trips (ZIP/TAR/TAR.GZ/7z, zip-slip), draft validation, path normalization.
2. Re-run emulator verification when the emulator is not contested, using sample files under `Download`, `Pictures`, `Documents`, `Music` and `LatticeDemo`; capture screenshots for Home, browser list/grid, properties, Queue, archive browser, viewer/editor, network and pins.
3. Live-test remote backends (local FTP/SFTP/WebDAV/SMB servers; SAF cloud provider on emulator) and fix any protocol/runtime issues found.
4. Add CI workflow and finalize project metadata if desired.
