<p align="center">
  <img src="docs/images/origami-files.svg" width="88" alt="Origami Files icon">
</p>

<h1 align="center">Origami Files</h1>

<p align="center">
  An Android file manager with built-in music and video players.<br>
  Open folders on your phone or NAS to listen, watch, and pick up right where you left off.
</p>

<p align="center">
  <strong>English</strong> · <a href="README.md">简体中文</a>
</p>

<p align="center">
  <a href="https://github.com/qwasd7680/OrigamiFiles/releases/latest"><strong>Download APK</strong></a> ·
  <a href="#installation--updates">Installation</a> ·
  <a href="https://github.com/qwasd7680/OrigamiFiles/issues">Report an Issue</a>
</p>

## Music & Video

<p align="center">
  <img src="docs/images/screenshots/audio.webp" width="32%" alt="Audio player screen showing album artwork, FLAC quality, and synced lyrics preview">
  <img src="docs/images/screenshots/lyrics.webp" width="32%" alt="Full-screen synced lyrics view with the active line highlighted">
  <img src="docs/images/screenshots/video.webp" width="32%" alt="Video player in dark mode with subtitles, folder episodes, and auto-next toggle">
</p>

**Music** — Tap the album cover to switch to full-screen synced lyrics, then tap any timestamped line to jump straight to it. The playlist automatically gathers sibling tracks in the same folder with repeat-all, repeat-one, and shuffle modes. Background playback is supported with system media notification controls.

**Video** — Browse other videos in the same folder beneath the player and toggle Auto-next to play sequentially. Switch audio tracks and subtitles, adjust aspect ratio, or enter Picture-in-Picture from fullscreen mode. Long-press the video for temporary speed boost, and release to return to normal speed.

<p align="center">
  <img src="docs/images/screenshots/fullscreen.webp" width="100%" alt="Landscape fullscreen playback with subtitles, seek bar, audio tracks, speed, and PiP controls">
</p>

**Resume Playback** — Manage playback progress for both local and remote media in **Settings → Playback history & auto-resume**. Keep entries for 7 days, 30 days, 90 days, or forever, or clear them manually at any time.

<details>
<summary>View playlist, subtitle picker, and playback speed controls</summary>

<p align="center">
  <img src="docs/images/screenshots/queue.webp" width="32%" alt="Folder audio playlist with the current track highlighted">
  <img src="docs/images/screenshots/subtitles.webp" width="32%" alt="Subtitle picker supporting external subtitles and font size options">
  <img src="docs/images/screenshots/speed.webp" width="32%" alt="Speed sheet with independent normal speed and long-press boost controls">
</p>

</details>

### Cover Art, Lyrics & Subtitles

The player reads embedded audio covers, embedded lyrics, and embedded MKV subtitles. For standalone sidecar files, simply place them in the same folder as your media.

**Word-synced lyrics** — Place a word-timed `paper-boat.ttml`, `paper-boat.yrc`, or enhanced `paper-boat.lrc` next to `paper-boat.flac`. Words light up as they are sung, and held notes lift and glow. Standard LRC files scroll line by line.

When TTML files include translations, the player automatically matches the active interface language (or falls back to the first available translation) and displays `x-roman` / `romalrc` romanization above the lyrics. You can also search online lyrics or restore local lyrics from the **Switch lyrics** sheet.

| Media File | Sidecar Example | Behavior |
| --- | --- | --- |
| `paper-boat.flac` | `paper-boat.lrc`, `paper-boat.jpg` | Displays track artwork and scrolls lyrics by LRC timestamps |
| Whole album | `cover.jpg` | Shared album cover for tracks without individual artwork |
| `coastal-train EP01.mp4` | `coastal-train EP01.zh.srt`, `coastal-train EP01.en.srt` | Switch between tracks in the Subtitles panel |

External subtitles support SRT, VTT, SSA, ASS, and TTML. Audio decoding uses Media3 with an FFmpeg extension, supporting FLAC, ALAC, AC-3, E-AC-3, TrueHD, and more.

## File Management & Remote Access

<p align="center">
  <img src="docs/images/screenshots/home.webp" width="32%" alt="Home dashboard with storage usage, analysis, and categories">
  <img src="docs/images/screenshots/files.webp" width="32%" alt="File browser with folder navigation, photo/video thumbnails, and audio covers">
  <img src="docs/images/screenshots/remote.webp" width="32%" alt="Add remote server screen for SMB, FTP, SFTP, and WebDAV">
</p>

- **Organize Storage** — Customize dashboard cards, browse by file category, and scan for large files, temp files, and APK installers.
- **Browse Local Files** — Access internal and external storage, browse inside ZIP archives virtually, and compress or extract archives. Rooted devices can inspect protected directories after granting `su` access.
- **Pin Frequent Folders** — Pin local, Root, or remote folders to the quick bar at the top of the Files tab. Smart numeric sorting recognizes sequences like `EP03`, `S01E04`, and `第12话`.
- **Connect to Your NAS** — Add SMB, FTP, SFTP, or WebDAV servers from **Files → Remote** to preview images directly, stream audio/video, or download files and whole folders. Credentials are stored encrypted, and SFTP verifies host key fingerprints.
- **Preview Documents** — Built-in paginated PDF viewer with zoom, syntax-highlighted text/code viewer & editor, and previews for DOCX, XLSX, PPTX, ODF, and CSV files.
- **Track Transfers** — A floating progress pill tracks active copy, move, compress, extract, and download jobs. Tap **Settings → Transfer queue** for full details.
- **Customize Appearance** — Supports dynamic wallpaper color, dark & pure black OLED modes, floating or docked navigation bar, and three interface languages: English, Simplified Chinese, and Japanese.

<sub>Screenshots above were captured on an Android emulator running Origami Files. Sample songs, lyrics, and videos are demo assets; artwork and video frames were AI-generated.</sub>

## Installation & Updates

1. On a device running **Android 8.0 (API 26) or later**, download an APK from [GitHub Releases](https://github.com/qwasd7680/OrigamiFiles/releases/latest). Most modern phones should use `arm64-v8a`; pick `universal` if unsure.
2. After first launch, grant **All files access** under **Settings → Permissions & Storage** as needed. Without it, you can still explore the built-in sandbox demo workspace.
3. Check for new releases anytime under **Settings → About → Check for updates**.

When reporting a playback issue on [Issues](https://github.com/qwasd7680/OrigamiFiles/issues), please include the app version, Android version, file format, storage source (local or remote protocol), and steps to reproduce.

## Tech Stack & Credits

Origami Files is built with Kotlin, Jetpack Compose, and Material 3 Expressive, taking design inspiration from [prism_ui](https://github.com/chen08209/prism_ui). See the [design specification](DESIGN.md) and [dependency versions](gradle/libs.versions.toml) in this repository. Open-source component licenses are listed inside the app under **Settings → About → Origami Files → Core open source components & licenses**.

## License

Licensed under the [GNU General Public License v3.0](LICENSE).
