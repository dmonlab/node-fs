# Changelog

All notable changes to Node FS are documented here. The `## <version>` section matching
`versionName` in `app/build.gradle.kts` is published as the GitHub release notes.

## Unreleased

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
