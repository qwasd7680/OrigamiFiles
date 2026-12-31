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

- **Local storage** — Browse by file type, pin folders, find large files, and open or extract ZIP archives. On rooted devices, grant root access to browse protected directories.
  - On the Files tab, tap the folder title or choose **⋯ → Go to path**. Enter a file or folder path, including a relative path or `..`. On a remote server or in an archive, `/` means the root of that source.
  - Each category remembers your scroll position. Pull down at the top of the category to see files added or changed by other apps.
- **Remote access** — Connect over SMB, FTP, SFTP, or WebDAV to preview images, stream media, or download entire folders.
  - WebDAV defaults to HTTPS on port 443. If you used an account over HTTP, edit the saved server, enable HTTPS and check the port. HTTP is available only for anonymous access and leaves file transfers unencrypted.
- **File transfers** — In a remote folder, tap **+ → Upload files** to select multiple files. Copy or cut files and folders, then paste them on your device or on another server. Name conflicts get a numeric suffix so existing files stay intact.
- **Documents** — Preview PDFs, Office documents, and code. Read Markdown offline and switch to the source view to edit it. The EPUB reader loads bundled CSS, fonts, and images offline and supports chapter navigation, timed page turns, reading history, and automatic resume. Use the style button to switch between publisher and simple layouts.
  - Swipe left to advance in a PDF. Tap **⋯** in the top right to choose “Swipe right for next page (manga)” or open the PDF in another app. Tap the page to hide or show the controls, double-tap or pinch to zoom, and drag to pan while zoomed in.
- **Font preview** — Open TTF, OTF, TTC, OTC, WOFF or WOFF2 files to try your own text, adjust its size and inspect font details. Use the face selector at the top right to compare fonts in a collection with the same text. In **Characters**, search by character or Unicode code point (such as `U+0041`) and tap a glyph to copy it. Works with local files, ZIP entries and remote folders.

## Installing apps

Both editions open `.apk`, `.apk.1`, `.apks`, `.xapk` and unencrypted `.apkm` files. Review the package ID, version, signature comparison and selected splits before installing. For common bundletool APK sets, the app selects splits for the Android version, CPU architecture, display density and system languages. Convert AAB files to signed APKs first.

The system installer is the default. Under **Settings → Files & permissions → APK installer**, choose [Shizuku](https://shizuku.rikka.app/) 13 or later, a compatible Sui service, an activated [Dhizuku](https://github.com/iamr0s/Dhizuku) or **Root**. Root installation requires `su` access from your superuser manager and works independently of root browsing. Open a trusted package and tap **Install directly**. Switching methods in the preview only affects that installation. Device policy may still require confirmation. Origami Files updates continue to use the system installer.

**XAPK expansion files** — After a successful install, the app extracts OBB files to the current user’s `Android/obb/<package-name>/`. It verifies the data before replacing matching files, preserving other files. Keep the original XAPK until extraction finishes. If Android blocks access, choose **Retry OBB only** and authorize Shizuku or Root to finish without reinstalling the app.

## Installation and updates

Requires **Android 9 (API 28) or later**. The interface is available in English, Simplified Chinese, and Japanese. Download the APK from [GitHub Releases](https://github.com/qwasd7680/OrigamiFiles/releases/latest). Choose `arm64-v8a` for most phones or `universal` if unsure. You can enable automatic update checks on startup under **Settings → About & updates**.

| Edition | Features |
| --- | --- |
| **Lite** | File management, APK analysis and browsing, media playback, online lyrics and playback of existing word-level timestamps |
| **Full** | All Lite features plus the APK Toolkit and [on-device automatic lyric timing](docs/lyric-alignment.md) |

Both editions use the same application ID. The updater matches your current edition and device architecture. You can switch editions with a compatible package signed by the same key and keep your settings. Only one edition can be installed at a time. Automatic lyric timing requires a supported 64-bit device and a separate model download.

Build from source with `./gradlew :app:assembleLiteDebug` or `./gradlew :app:assembleFullDebug`. To produce both release editions, run `./gradlew :app:assembleLiteRelease :app:assembleFullRelease -PenableAbiSplits=true` and look in `app/build/outputs/apk/<lite|full>/release/`.

---

Built with Kotlin, Jetpack Compose, and Material 3 Expressive. Design inspired by [prism_ui](https://github.com/chen08209/prism_ui). Licensed under [GPL-3.0](LICENSE).

<sub>Captured on an Android phone with music and video streamed over SMB. The artwork, lyrics, and media shown belong to their respective owners.</sub>
