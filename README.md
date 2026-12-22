<p align="center">
  <img src="docs/images/origami-files.svg" width="88" alt="Origami Files 图标">
</p>

<h1 align="center">Origami Files</h1>

<p align="center">
  内置音乐和视频播放器的 Android 文件管理器。<br>
  打开手机或 NAS 上的文件夹，就能听歌、看视频、接着上次的进度播放。
</p>

<p align="center">
  <a href="README.en.md">English</a> · <strong>简体中文</strong>
</p>

<p align="center">
  <a href="https://github.com/qwasd7680/OrigamiFiles/releases/latest"><strong>下载 APK</strong></a> ·
  <a href="#安装与更新">安装说明</a> ·
  <a href="https://github.com/qwasd7680/OrigamiFiles/issues">反馈问题</a>
</p>

## 音乐与视频

<p align="center">
  <img src="docs/images/screenshots/audio.webp" width="32%" alt="音乐播放页，显示专辑封面、FLAC 音质和两行歌词">
  <img src="docs/images/screenshots/lyrics.webp" width="32%" alt="同步歌词页，当前播放的歌词加粗显示">
  <img src="docs/images/screenshots/video.webp" width="32%" alt="深色模式下的视频播放器，显示中文字幕、同目录选集和连播开关">
</p>

**听音乐**　点按专辑封面切换到同步歌词，再点任意带时间戳的歌词跳到那一句。播放列表收录同目录曲目，支持列表循环、单曲循环和随机播放。切到后台后，可通过系统媒体通知控制播放。

**看视频**　在画面下方选择同目录的其他视频，打开「连播」后自动播放下一集。全屏时可以切换音轨与字幕、调整画面比例，或进入画中画。长按画面临时加速，松开后恢复原速。

<p align="center">
  <img src="docs/images/screenshots/fullscreen.webp" width="100%" alt="横屏全屏播放，显示中文字幕、进度条、音轨、倍速和画中画控件">
</p>

**接着上次播放**　在「设置 → 播放历史与自动续播」里管理本地和远程音视频的播放进度。记录可保留 7 天、30 天、90 天或永久，也可以手动清除。

<details>
<summary>查看播放列表、字幕切换和倍速设置</summary>

<p align="center">
  <img src="docs/images/screenshots/queue.webp" width="32%" alt="同目录音频列表，高亮当前曲目">
  <img src="docs/images/screenshots/subtitles.webp" width="32%" alt="字幕设置，可切换中英文外挂字幕并调整字号">
  <img src="docs/images/screenshots/speed.webp" width="32%" alt="倍速面板，可分别设置正常播放速度和长按倍速">
</p>

</details>

### 封面、歌词和字幕怎么放

播放器可以读取音频内嵌的封面、歌词和 MKV 内封字幕。使用独立文件时，把它们和媒体文件放在同一目录即可。

**逐字歌词**　把带逐字时间戳的 `纸船.ttml`、`纸船.yrc` 或增强版 `纸船.lrc` 放在 `纸船.flac` 旁边。播放时文字会随演唱进度逐字亮起，延长音会轻轻浮起并发光。普通 LRC 仍按行滚动。

如果 TTML 包含多语言译文，播放器会自动匹配当前界面语言或显示第一种可用译文，并把 `x-roman` / `romalrc` 罗马音标注在歌词正上方；也可通过歌词页的「切换歌词」搜索在线歌词或恢复本地歌词。

| 文件 | 同目录示例 | 播放效果 |
| --- | --- | --- |
| `纸船.flac` | `纸船.lrc`、`纸船.jpg` | 显示歌曲封面，按 LRC 时间戳滚动歌词 |
| 整张专辑 | `cover.jpg` | 没有单曲封面的歌曲共用专辑图 |
| `沿海列车 EP01.mp4` | `沿海列车 EP01.zh.srt`、`沿海列车 EP01.en.srt` | 在「字幕」面板切换中文和英文 |

外挂字幕支持 SRT、VTT、SSA、ASS 和 TTML。音频解码使用 Media3 与 FFmpeg 扩展，支持 FLAC、ALAC、AC-3、E-AC-3、TrueHD 等格式。

## 文件管理与远程访问

<p align="center">
  <img src="docs/images/screenshots/home.webp" width="32%" alt="首页的存储占用、空间分析与文件分类">
  <img src="docs/images/screenshots/files.webp" width="32%" alt="文件列表中的目录导航、图片、视频缩略图和音频封面">
  <img src="docs/images/screenshots/remote.webp" width="32%" alt="添加远程服务器，可选择 SMB、FTP 或 SFTP">
</p>

- **整理存储空间**　自定义首页卡片，按类型浏览文件，扫描大文件、临时文件和 APK。
- **浏览本地文件**　访问内部存储与外置存储，直接浏览 ZIP 内容，支持压缩与解压。已 Root 的设备可在授权后访问受保护目录。
- **快速定位目录**　把常用的本地、Root 或远程目录固定在文件页顶部。按序号排列文件名，识别 `EP03`、`S01E04` 和 `第12话` 等集数。
- **连接 NAS**　从「文件 → 远程」添加 SMB、FTP、SFTP 或 WebDAV 服务器，直接预览图片、播放音视频，或批量下载文件和整个文件夹。连接凭据加密保存，SFTP 支持校验主机指纹。
- **预览文档**　内置 PDF 分页与缩放、文本与代码预览，也能查看 DOCX、XLSX、PPTX、CSV 等文件。
- **跟踪传输进度**　复制、移动、压缩、解压或下载时，悬浮进度条会显示任务进度。点开「设置 → 传输任务队列」可查看详情。
- **调整外观与语言**　支持动态取色、深色与 OLED 纯黑模式，可在悬浮和停靠式底部导航之间切换，并内置简体中文、English、日本語界面。

<sub>以上界面均截自运行 Origami Files 的 Android 模拟器。歌曲、歌词和视频为演示素材，专辑图与视频画面由 AI 生成。</sub>

## 安装与更新

1. 在 **Android 8.0（API 26）或更高版本**的设备上，从 [GitHub Releases](https://github.com/qwasd7680/OrigamiFiles/releases/latest) 下载 APK。大多数新款手机可选 `arm64-v8a`，不确定架构时选 `universal`。
2. 首次打开后，按需在「设置 → 权限与存储」授予「所有文件访问权限」。未授权时可以先浏览应用的沙盒演示目录。
3. 后续可在「设置 → 关于 → 检查更新」获取新版本。

如需反馈播放问题，请在 [Issues](https://github.com/qwasd7680/OrigamiFiles/issues) 中附上应用版本、Android 版本、文件格式、存储位置（本地或远程协议）和复现步骤。

## 技术与致谢

Origami Files 使用 Kotlin、Jetpack Compose 和 Material 3 Expressive 构建，界面设计参考 [prism_ui](https://github.com/chen08209/prism_ui)。项目的[设计规范](DESIGN.md)和[依赖版本](gradle/libs.versions.toml)可在仓库中查看。第三方组件的许可信息见「设置 → 关于 → Origami Files → 核心开源组件」。

## 许可证

本项目基于 [GNU General Public License v3.0](LICENSE) 协议开源。
