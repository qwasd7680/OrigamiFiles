<p align="center">
  <img src="docs/images/origami-files.svg" width="80" alt="Origami Files icon">
</p>

<h1 align="center">Origami Files</h1>

<p align="center">
  An Android file manager with a dedicated player mode.<br>
  Organize files, listen to music, and watch videos from your phone or NAS.
</p>

<p align="center">
  <a href="README.md">简体中文</a> · <strong>English</strong>
</p>

<p align="center">
  <a href="https://qwasd7680.github.io/OrigamiFiles/?lang=en">Website</a> ·
  <a href="https://github.com/qwasd7680/OrigamiFiles/releases/latest"><strong>Download APK</strong></a> ·
  <a href="https://github.com/qwasd7680/OrigamiFiles/releases">Release notes</a> ·
  <a href="https://github.com/qwasd7680/OrigamiFiles/issues">Report an issue</a>
</p>

<p align="center">
  <img src="docs/images/screenshots/home.webp" width="32%" alt="Origami Files home with storage usage and file categories">
  <img src="docs/images/screenshots/audio.webp" width="32%" alt="ALAC playback over SMB with colors drawn from the album cover">
  <img src="docs/images/screenshots/lyrics.gif" width="32%" alt="Screen recording of Japanese lyrics and romanization lighting up in sync, with a soft glow on sustained notes">
</p>

## Origami Player

Turn on **Player Mode** in Settings to switch to **Origami Player**. Choose folders on your phone or NAS. The app scans their subfolders and organizes your music and videos into separate libraries.

- **Music** — Browse by album, artist, or folder and build your own playlists. Music keeps playing when you close the player screen. Use the mini player to skip tracks.
- **Lyrics** — Words light up in time with the vocals, rising and glowing on sustained notes. Find lyrics online, follow translations and Japanese romanization, or tap a line to jump to it.
- **Video** — Browse episodes by folder, play the next one automatically, and resume where you left off. Switch audio tracks and subtitles, press and hold to speed up playback, or use picture-in-picture.
  - To exclude a movie or series from metadata lookups, open its details and choose **⋯ → Don’t scrape**. The choice survives rescans and cache clears. Choose **Resume scraping** in the same menu to undo it.

<p align="center">
  <img src="docs/images/screenshots/fullscreen.webp" width="100%" alt="Full-screen SMB video with episode, audio track, subtitle, speed, and aspect ratio controls">
</p>

<details>
<summary>See the player home screen, album details, and episode selection</summary>

<p align="center">
  <img src="docs/images/screenshots/player.webp" width="32%" alt="Origami Player home with music and videos from an SMB share and a mini player">
  <img src="docs/images/screenshots/album.webp" width="32%" alt="Album details with release year, duration, and track list">
  <img src="docs/images/screenshots/video.webp" width="32%" alt="Portrait player with episodes from the same folder and an autoplay switch">
</p>

</details>

## File management

- **Local storage** — Browse by file type, pin folders and find large files. On rooted devices, grant root access to browse protected directories.
  - On the Files tab, tap the folder title or choose **⋯ → Go to path**. Enter a file or folder path, including a relative path or `..`. On a remote server or in an archive, `/` means the root of that source.
  - Long-press an item in Files or Categories to select it. Tap **⋯** in either layout for actions or details. Check filenames grouped by folder before deleting. In Files, use **+** beside the path to create a file or folder.
  - Switching categories keeps your query and scroll position. Opening a category from Home clears the previous query. Pull down in Categories to refresh both the list and the counts on Home.
- **Remote access** — Connect over SMB, FTP, SFTP, or WebDAV to preview images, stream media, or download entire folders. The bottom panel shows the saved path when a download finishes. **Open now** opens the local file or folder, or the destination directory for a batch. Completed items remain available in the transfer list after the panel disappears.
  - WebDAV defaults to HTTPS on port 443. If you used an account over HTTP, edit the saved server, enable HTTPS and check the port. HTTP is available only for anonymous access and leaves file transfers unencrypted.
- **File transfers** — In a remote folder, tap **+ → Upload files** to select multiple files. Copy or cut files and folders, then paste them on your device or on another server. Name conflicts get a numeric suffix so existing files stay intact. After a local copy or move, open the destination folder from the result panel or transfer list.
- **Documents** — Preview PDFs, Office documents, and code. Read Markdown offline and switch to the source view to edit it. The EPUB reader loads bundled CSS, fonts, and images offline and supports chapter navigation, timed page turns, reading history, and automatic resume. Use the style button to switch between publisher and simple layouts.
  - DOCX pages are laid out offline using the document’s paper size, margins, columns, fonts and paragraph styles. Swipe horizontally to turn pages, use the slider to jump, and double-tap or pinch to zoom the sheet. Zoom, rotation and dark paper keep the same pagination.
  - On Android 10 and later the reader can use supported embedded fonts for the current document. Missing faces fall back to system fonts and bundled open fonts. Layout uses desktop advances for common fonts and accounts for kerning, tabs, East Asian spacing and punctuation. Substitute glyphs, some line breaks and complex objects can still differ from Word for Windows. Older binary DOC files retain basic preview support.
  - Swipe left to advance in a PDF. Tap **⋯** in the top right to choose “Swipe right for next page (manga)” or open the PDF in another app. Tap the page to hide or show the controls, double-tap or pinch to zoom, and drag to pan while zoomed in.
- **Font preview** — Open TTF, OTF, TTC, OTC, WOFF or WOFF2 files to try your own text, adjust its size and inspect font details. Use the face selector at the top right to compare fonts in a collection with the same text. In **Characters**, search by character or Unicode code point (such as `U+0041`) and tap a glyph to copy it. Works with local files, archive entries and remote folders.
- **IPA preview** — Open an `.ipa` in **Packages** to see its icon, bundle ID, version, minimum OS and embedded provisioning profile, or browse the archive. Signing certificates are listed separately from developer certificates in the profile. Tap a certificate to see its issuer, validity dates, expiration status and SHA-256 fingerprint. Tapping **Install app** shows a message and leaves the preview open. IPA preview does not launch an installer or verify certificate trust or file integrity.

## Archives

Tap a local archive to browse folders or preview an entry. Choose **⋯ → Extract here** next to the archive or **Extract entire archive** inside it. Entries can be browsed and previewed individually. Select multiple archives on the Files tab to process them one at a time. New outputs get a numeric suffix on conflicts to avoid overwriting files.

Tap a remote archive or use the preview action in its details to browse it read-only. Back returns to the original server folder. Over SMB, the app reads ZIP, 7z and RAR data on demand. For ZIP it fetches the directory first and reads the selected file when you open it. Some 7z and RAR entries require decoding from the start of a compressed block. Sequential formats such as TAR are cached locally first. Download the archive and all its volumes before extracting it.

| Operation | Formats |
| --- | --- |
| Create, browse and extract | ZIP, 7z, TAR, TAR.GZ, TAR.BZ2, TAR.XZ, TAR.ZST, TAR.LZ4 |
| Browse and extract | RAR 4/5, TAR.LZMA, and individual GZ, BZ2, XZ, ZST, LZ4 and LZMA files |
| Browse and extract split archives | `.7z.001`, `.zip.001`, `.z01` (requires the final `.zip`), byte-split `.rar.001` and native RAR 4/5 volumes |

Keep all volumes in one folder and open the first one. RAR supports names such as `photos.part1.rar`, `photos.part2.rar`, zero-padded `.part01.rar` and legacy `.rar`, `.r00`, `.r01` sets. Selecting multiple parts of one RAR set extracts it once. Missing, misordered or corrupt volumes leave the originals in place and prevent incomplete output from being published.

Long-press files or folders in Files and tap **Compress** to choose a format. When sharing a selection containing folders, choose **Create archive** and then **Share** once compression finishes. A mixed selection also lets you share only the files.

Ordinary extraction of single-volume ZIP and 7z archives, and single or multi-volume RAR archives, shows a password field only if encryption is detected. Passwords are used only for the current operation.

- **Keep original** is the default. Ordinary extraction publishes the staged output only after success. Ordinary extraction has no fixed 2 GiB limit. Check the free space and maximum file size of the destination filesystem. Previews are limited to 512 MiB per entry.
- **Delete after extraction** removes each independent archive as soon as its output is saved. Failed or cancelled extractions keep the original. This option is unavailable for split sets.
- **Free space as you extract (Full only)** uses [HatchZip](https://github.com/xevrion/hatchzip) to reclaim space in batches on primary storage. Select a single ZIP, 7z, TAR, GZ, BZ2, XZ, ZST or corresponding compressed TAR, including supported split ZIP and 7z sets. Check the peak space estimate and available space before confirming. Large files, solid blocks and filesystem limits can delay reclamation until the block or archive finishes.

**In-place extraction is irreversible.** Saved files leave the archive. Pause or resume in Transfers, or reopen the archive to continue. Some single-volume archives can be rebuilt with only the remaining entries. Keep the archive, all volumes and output folder in place after a pause. Clearing app data or uninstalling the app removes recovery information. Back up important data first.

Use Full to resume or restore paused in-place extractions from earlier versions. Lite leaves the recovery records intact and hides those tasks. If you have already switched to Lite, install Full over it with the same signing key to continue.

## Clear cache

Open **Settings → Clear cache** to review sizes and choose file previews, thumbnails and covers, online lyrics, lyric timing data or old update packages. Lyrics and timing data are unchecked by default. Cleanup skips work in progress and keeps original files, models, playback history, settings and extraction recovery records.

## Quick Share

Use two Android devices running a version of Origami Files with Quick Share. Full and Lite work together. Turn on Bluetooth and Wi-Fi. Bluetooth discovers nearby receivers. Files travel over a shared Wi-Fi network when available, or over Wi-Fi Direct. No internet connection is required.

Quick Share shows only the actions supported by the device. Sending requires Bluetooth LE scanning and receiving requires Bluetooth LE advertising. Devices without Bluetooth LE or Wi-Fi still have system sharing. Turning off Bluetooth or Wi-Fi temporarily keeps the Quick Share entry visible.

1. On the receiver, tap the broadcast icon on Home or **Files → ⋯ → Quick Share**, then **Receive files**. The device is visible for two minutes.
2. On the sender, open **Quick Share → Send files** to browse local storage in the app. Tap folders to open them and files to select them. Selections persist across folders. Search the current folder or select all visible files. Tap the selection count to review or remove files, then tap **Next** to look for the receiver. In sandbox mode, choose app files or grant device storage access.
   You can also use **⋯ → Quick Share** beside a file or **Share → Quick Share** after selecting files. Send up to 256 files at a time. Compress folders first.
3. Select the receiver by name and ID. Allow the Wi-Fi Direct invitation if prompted. Check that the six-digit codes match and review the file list before tapping **Accept**.
4. Keep the screen open during transfer. Tap **Open folder** when finished. Received files go to `Download/Origami Files` in primary storage or, in sandbox mode, under the app’s files directory.

**Secure turbo mode** — Quick Share always uses TLS. The app reads, writes and checks files as it transfers them, reusing up to 1.5 MiB of buffers. The completion screen shows the average transfer speed.

Once you select a device, the app waits for its Wi-Fi service and refreshes discovery automatically if needed. If the search ends without a match, Bluetooth must confirm the same receiving session is still nearby before the app checks the shared network and searches Wi-Fi Direct one last time. It requests at most one Wi-Fi Direct invitation per selection.

Keep both sharing screens open. When both devices support resuming, a brief interruption after acceptance can reconnect up to twice per batch on the same network. The app checks the receiver’s TLS identity, the current transfer’s credentials and the saved position before continuing. Older versions still use encrypted transfers. The receiver checks each file’s SHA-256 and adds a suffix to duplicate names. Cancelling or failing to reconnect keeps completed files and discards unfinished data.

Grant nearby device access when prompted. Android 12 and earlier also require location permission. Wi-Fi Direct discovery requires the system Location switch, but the app does not collect your location. If Wi-Fi Direct is unavailable, use the same Wi-Fi network with client isolation disabled.

## Installing apps

Both editions open `.apk`, `.apk.1`, `.apks`, `.xapk` and unencrypted `.apkm` files. Review the package ID, version, signature comparison and selected splits before installing. For common bundletool APK sets, the app selects splits for the Android version, CPU architecture, display density and system languages. Convert AAB files to signed APKs first.

The system installer is the default. Under **Settings → Files & permissions → APK installer**, choose [Shizuku](https://shizuku.rikka.app/) 13 or later, a compatible Sui service, an activated [Dhizuku](https://github.com/iamr0s/Dhizuku) or **Root**. Root installation requires `su` access from your superuser manager and works independently of root browsing. Open a trusted package and tap **Install directly**. Switching methods in the preview only affects that installation. Device policy may still require confirmation. Origami Files updates continue to use the system installer.

**XAPK expansion files** — After a successful install, the app extracts OBB files to the current user’s `Android/obb/<package-name>/`. It verifies the data before replacing matching files, preserving other files. Keep the original XAPK until extraction finishes. If Android blocks access, choose **Retry OBB only** and authorize Shizuku or Root to finish without reinstalling the app.

## Installation and updates

Requires **Android 9 (API 28) or later**. The interface is available in English, Simplified Chinese, and Japanese. Download the APK from [GitHub Releases](https://github.com/qwasd7680/OrigamiFiles/releases/latest). Choose `arm64-v8a` for most phones or `universal` if unsure. You can enable automatic update checks on startup under **Settings → About & updates**.

| Edition | Features |
| --- | --- |
| **Lite** | File management, regular compression and extraction, APK analysis and browsing, media playback, online lyrics and playback of existing word-level timestamps |
| **Full** | All Lite features plus in-place extraction, the APK Toolkit and [on-device automatic lyric timing](docs/lyric-alignment.md) |

Both editions use the same application ID. The updater matches your current edition and device architecture. You can switch editions with a compatible package signed by the same key and keep your settings. Only one edition can be installed at a time. Automatic lyric timing requires a supported 64-bit device and a separate model download.

Build from source with `./gradlew :app:assembleLiteDebug` or `./gradlew :app:assembleFullDebug`. To produce both release editions, run `./gradlew :app:assembleLiteRelease :app:assembleFullRelease -PenableAbiSplits=true` and look in `app/build/outputs/apk/<lite|full>/release/`.

Lite release APKs compress native libraries to reduce download size. Android extracts them at install time. Full release APKs store page-aligned libraries uncompressed so Android can load them directly from the APK without creating a second copy. Use `-PcompressNativeLibs=true` or `-PcompressNativeLibs=false` to override both defaults for directly built release APKs.

The first Full APK build downloads and verifies pinned HatchZip sources and the Rust installer. Gradle provisions a private toolchain in `.gradle/hatchzip` and compiles four ABIs with the Android NDK. Windows hosts need Visual Studio C++ Build Tools and the Windows SDK. Lite-only builds and JVM tests skip the HatchZip build.

---

Built with Kotlin, Jetpack Compose, and Material 3 Expressive. Design inspired by [prism_ui](https://github.com/chen08209/prism_ui). Licensed under [GPL-3.0](LICENSE).

<sub>Captured on an Android phone with music and video streamed over SMB. The artwork, lyrics, and media shown belong to their respective owners.</sub>
