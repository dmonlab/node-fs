# Changelog

All notable changes to Node FS are documented here. The `## <version>` section matching
`versionName` in `app/build.gradle.kts` is published as the GitHub release notes.

## 1.1.1

- Hardened incoming files and URI handling: refuse exported `file://` intents and own-provider URIs, narrower `FileProvider` paths, validated FTPS certificates and hostnames, and blocked WebDAV cross-origin downgrades.
- Escaped Local HTTP server output, bounded worker pools, made PUT atomic, moved queue/trash I/O off the main thread, and staged overwrite/extraction operations with safe rollback.
- Preserved ID3 frames, bounded parser memory, cleaned up temporary uploads and added JVM unit tests for incoming-file, backend, queue and archive safety behavior.
- Refined the Material 3 Expressive UI across screens: edge-to-edge insets, flexible app bars with native subtitles, FAB menu, connected toggle groups, loading and pull-to-refresh indicators, 48dp touch targets, light-scheme splash and fade-through transitions.
- Adopted m3e-template safe insets and tray-dismissal mechanics, with a configurable shared APK handoff root via `-PsharedApkRoot` / `SHARED_APK_ROOT`.

## 1.1.0

- Added an EPUB preview reader with container/OPF spine ordering, title/author metadata, previous/next chapter controls and a chapter picker.
- Added HTML preview through a sandboxed local WebView (JavaScript and network loads disabled) and a font specimen viewer for TTF/OTF/TTC files with editable sample text.
- Added TGA, ICO/CUR and baseline TIFF image decoders plus embedded-JPEG RAW previews; new extensions are classified with labels and MIME types.
- Extended the editor with find/replace (match case, previous/next, replace/replace all), soft-wrap toggle, LF/CRLF/CR detection and switching, and preserved line endings on save.
- Large text previews now show the first 1.5 MB with a notice instead of failing outright.
- Audio previews now show MP3/FLAC/WAV metadata; MP3 ID3 and FLAC Vorbis comment tags can be edited and saved atomically while preserving the audio stream.
- Added password-based file encryption (PBKDF2-HMAC-SHA256 + AES-256-GCM `.nfsenc` containers) with Encrypt/Decrypt actions, confirmation, blocked wrong-password saves and atomic output.
- Added password-protected 7z archive support for creation, listing, preview and queued extraction, with a password prompt, inline wrong-password feedback and Keystore-encrypted storage of the pending extraction password.
- Enriched the APK inspector with v1/v2/v3/v3.1 signing certificate subjects, SHA-256 fingerprints and validity dates.
- Fixed Android API-level lint errors in APK version-code reading and empty archive entry streams.
- Added a local LAN sharing server (HTTP + WebDAV GET/HEAD/PROPFIND, optional PUT/DELETE/MKCOL) with Basic auth, read-only mode, folder picker, foreground-service notification and Settings controls.
- Added SFTP private-key authentication (OpenSSH/PEM key path plus optional encrypted passphrase) alongside password authentication, with Room schema migration 1 → 2 for connection credentials.
- Added connection grouping filters (Storage vs Transfer) and Duplicate connection in Network management.
- Added Duplicate as a staged queue action available beside Copy/Cut/Move.
- Added queue pause-after-current control while a run is in progress.
- Extended archive support with ZIP64 output, TAR.BZ2, TAR.XZ and TAR.ZST (Zstandard) creation/listing/extraction.
- Added in-place ZIP entry editing: add or replace a file, rename an entry, or delete an entry, with atomic archive rewrites and traversal validation.
- APK files now open in the archive inspector with package label/ID, version, SDK levels and requested permissions, extraction, and an Install APK action; the existing system installer flow remains.
- Added multi-tab browsing, a landscape/tablet dual-pane browser, Recent locations on Home, categorized Pinned filters, and a persistent Show hidden files setting.
- Added local (current folder or recursive) and remote search with scope chips, recent-search history, filter chips over results, and an empty-state shortcut to clear search.
- Added Invert selection alongside Select all and selection-aware search results; Home storage cards now show the used percentage.
- Stabilized the Home header as a compact top app bar that no longer collapses or changes height after scrolling.
- Matched the latest m3e-template predictive-back motion: 280 ms shared-axis forward slides, 300 ms full-screen scale/fade predictive pop transitions with opaque route surfaces, and progress-seeking back previews for the in-folder stack, remote subfolders and dirty editor.
- Added explicit Up and connection/storage Root navigation plus Edit directory path entry for local folders and non-cloud remote servers; current paths are tappable.
- Added Material You style choices under Settings → Appearance (System default, Tonal spot, Vibrant, Expressive), still driven only by the wallpaper/system seed with the brand palette fallback.
- Moved shared action labels, dialog strings and metadata templates into `strings.xml`.
- Added Settings → Refresh controls with Pull only (default, Refresh buttons removed), Button only (pull-to-refresh disabled) and Both. Refresh buttons now appear on Home, in Browse's More tray and in the remote browser only when enabled.
- Reworked Home storage cards: a single card spans full width, and external storage plus cloud/network sources (SMB, WebDAV, cloud drives; not SFTP/FTP) share the row two-up. Saved cloud cards are tappable to open their remote browser.
- Removed redundant file-type descriptions from local/remote file rows, grid cards, the action tray and pinned cards so metadata no longer clips; format details remain in the preview header and Properties.
- Added pull-to-refresh on Home, local folders/virtual collections, Trash and remote folders. Listings do not auto-refresh on external changes, so pulling down (or Refresh) reloads them.
- Adopted the m3e-template predictive-back fix: enabled `OnBackInvokedCallback`, added shared-axis slide transitions with explicit predictive pop enter/exit transitions, and let `NavHost` handle back on clean Viewer/Archive/Editor screens and remote roots.
- Added Settings → Dates & timestamps with Exact time, Relative ("1 min ago") and Date only styles, applied to local file lists, remote folders, archive entries, Trash and Properties.
- Declared `REQUEST_INSTALL_PACKAGES` so APK "Open with → Package installer" launches the system installer instead of closing silently; Android asks once to allow installing unknown apps from Node FS.
- Android 12+ splash uses a black background for consistency with stock Google apps.
- Reject copy/move/cut when the existing destination candidate contains the source, preventing overwrite resolution from deleting the source.
- Treat rename as case-only only when source and destination resolve to the same directory entry, fixing conflicts on case-sensitive volumes, hard links and symlinks.

## 1.0.0

First stable release of Node FS.

- Local storage browser with internal and external volumes, virtual Images/Documents/Audio/Archives/Trash collections, list and grid views, sorting, filter chips, properties and MD5/SHA-1/SHA-256 checksums.
- File creation from templates, plus a persistent Room-backed queue for copy, cut, move, rename, delete, compress and extract operations with conflict handling and a 30-day Trash.
- Archive browsing, creation, extraction and entry preview for ZIP, TAR, TAR.GZ and 7z.
- Remote and cloud access over SFTP with host-key pinning, FTP and explicit-TLS FTPS, SMB 2/3, WebDAV and cloud drives through the Storage Access Framework, with Android Keystore-encrypted saved credentials.
- Native viewers and editor for images, GIF/WebP/SVG, PDF, video, audio, Markdown, text and code, with Open with, Share and shared-text-to-Markdown integration.
- Material 3 Expressive interface with dynamic colour, branded adaptive and monochrome icons, branded splash screen, bottom-sheet trays, bookmarks and settings.
