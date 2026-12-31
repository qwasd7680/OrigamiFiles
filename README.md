<p align="center">
  <img src="docs/images/origami-files.svg" width="80" alt="Origami Files 图标">
</p>

<h1 align="center">Origami Files</h1>

<p align="center">
  一款可以切换到播放器模式的 Android 文件管理器。<br>
  管理手机和 NAS 上的文件，也能直接听歌、看剧。
</p>

<p align="center">
  <strong>简体中文</strong> · <a href="README.en.md">English</a>
</p>

<p align="center">
  <a href="https://qwasd7680.github.io/OrigamiFiles/">官方网站</a> ·
  <a href="https://github.com/qwasd7680/OrigamiFiles/releases/latest"><strong>下载 APK</strong></a> ·
  <a href="https://github.com/qwasd7680/OrigamiFiles/releases">更新日志</a> ·
  <a href="https://github.com/qwasd7680/OrigamiFiles/issues">反馈问题</a>
</p>

<p align="center">
  <img src="docs/images/screenshots/home.webp" width="32%" alt="Origami Files 首页，查看存储占用和文件分类">
  <img src="docs/images/screenshots/audio.webp" width="32%" alt="通过 SMB 播放 ALAC 音乐，界面随专辑封面取色">
  <img src="docs/images/screenshots/lyrics.gif" width="32%" alt="真机录屏，日文歌词与罗马音同步逐字点亮，长音浮起并泛出辉光">
</p>

## Origami Player

在「设置 → 播放器模式」中切换到 **Origami Player**。选好手机或 NAS 上的媒体文件夹，应用会扫描子目录，把音乐和视频分别整理到媒体库。

- **音乐**　按专辑、歌手或文件夹找歌，创建歌单。收起播放页后，音乐继续播放，随时可用迷你播放条切歌。
- **歌词**　歌词随演唱逐字点亮，长音轻轻浮起，泛出辉光。支持在线匹配、翻译和日文罗马音对齐，点按歌词即可跳转。
- **视频**　按文件夹选集、连播，记住上次看到的位置。全屏时可切换音轨和字幕、长按加速，或切到画中画。
  - 电影或剧集不需要自动匹配时，打开详情页，点「⋯ → 不刮削」。重新扫描或清空缓存后选择仍然有效，可从同一菜单恢复。

<p align="center">
  <img src="docs/images/screenshots/fullscreen.webp" width="100%" alt="横屏播放 SMB 视频，底部可选集、切换音轨和字幕、调整倍速及画面比例">
</p>

<details>
<summary>查看播放器首页、专辑和竖屏选集</summary>

<p align="center">
  <img src="docs/images/screenshots/player.webp" width="32%" alt="Origami Player 首页，浏览 SMB 音乐和视频，底部显示迷你播放条">
  <img src="docs/images/screenshots/album.webp" width="32%" alt="专辑详情，包含发行年份、总时长和曲目列表">
  <img src="docs/images/screenshots/video.webp" width="32%" alt="竖屏播放页，显示同目录剧集和连播开关">
</p>

</details>

## 文件管理

- **本地存储**　按类型浏览文件，固定常用目录，查找大文件，浏览和解压 ZIP。已 Root 的设备可授权访问受保护目录。
  - 在「文件」页点目录标题或「⋯ → 跳转到路径」，输入文件或文件夹路径。支持相对路径和 `..`。在远程服务器或压缩包内，`/` 表示当前来源的根目录。
  - 切换分类时会保留各自的浏览位置。其他应用新建或修改文件后，可以在分类页顶部下拉刷新。
- **远程访问**　通过 SMB、FTP、SFTP 或 WebDAV 连接服务器，直接预览图片、播放影音，或批量下载整个文件夹。
  - WebDAV 默认使用 HTTPS（端口 443）。如果之前用账号通过 HTTP 连接，请编辑服务器，开启 HTTPS 并确认端口。HTTP 仅支持匿名访问，传输的文件不会加密。
- **文件传输**　在远程目录点「＋ → 上传文件」可多选上传。也可以复制或剪切文件和文件夹，在本地与远程目录之间或不同服务器之间粘贴。遇到重名会自动加序号，保留已有文件。
- **文档预览**　查看 PDF、Office 文档和代码，离线阅读 Markdown，随时切换到源码编辑。EPUB 阅读器可离线加载书内 CSS、字体和图片，支持目录跳转、定时翻页和自动续读。点顶部样式按钮可在原书排版与简洁排版间切换。
  - PDF 默认左滑看下一页。点右上角「⋯」可切换到「右滑看下一页（日漫）」或用外部应用打开。轻点页面可隐藏或显示工具栏，双击或双指缩放，放大后单指拖动查看细节。
- **字体预览**　打开 TTF、OTF、TTC、OTC、WOFF 或 WOFF2 即可试写、调整字号和查看字体信息。点右上角的「字体 1/…」切换字体集内的字体，保留试写文字。在「字符表」输入文字或 Unicode 编码（如 `U+0041`），点按字形即可复制。支持本地文件、ZIP 和远程目录。

## 安装应用

Full 和 Lite 均可打开 `.apk`、`.apk.1`、`.apks`、`.xapk` 和未加密的 `.apkm`。预览中可查看包名、版本、签名对比和选中的分包。对于常见的 bundletool APKS，会按 Android 版本、CPU 架构、屏幕密度和系统语言选择分包。AAB 需要先转换为已签名的安装包。

默认使用系统安装器。在「设置 → 文件与权限 → APK 安装方式」可选择 [Shizuku](https://shizuku.rikka.app/zh-hans/)（13 及以上）、兼容的 Sui、已激活的 [Dhizuku](https://github.com/iamr0s/Dhizuku) 或 **Root**。Root 安装需要设备提供 `su` 并在超级用户管理器中授权，与浏览受保护目录的开关相互独立。打开可信安装包，核对信息后点「直接安装」。在预览中切换方式只影响本次安装。设备策略仍可能要求确认。应用自身更新继续使用系统安装器。

**XAPK 数据包**　安装成功后会自动将 OBB 解压到当前用户的 `Android/obb/<包名>/`，校验通过后替换同名文件，其他文件保留。解压完成前请保留原始 XAPK。如果 Android 限制写入，可点「仅重试 OBB」选择 Shizuku 或 Root，无需重新安装应用。

## 安装与更新

支持 **Android 9 (API 28) 及以上**，提供简体中文、英语和日语界面。从 [GitHub Releases](https://github.com/qwasd7680/OrigamiFiles/releases/latest) 下载 APK，大多数手机可选 `arm64-v8a`，不确定时选 `universal`。可在「设置 → 关于与更新」开启启动时自动检查更新。

| 版本 | 功能 |
| --- | --- |
| **Lite** | 文件管理、APK 分析与浏览、影音播放、在线匹配歌词、按已有时间戳逐字点亮歌词 |
| **Full** | 包含 Lite 的全部功能，另有 APK 工具箱和[设备端自动逐字打轴](docs/lyric-alignment.md) |

两版使用相同包名，应用内更新会匹配当前版本和设备架构。使用相同签名的安装包可覆盖切换并沿用设置，无法同时安装。Full 在支持的 64 位设备上提供自动打轴，所需模型另行下载。

从源码构建时，使用 `./gradlew :app:assembleLiteDebug` 或 `./gradlew :app:assembleFullDebug`。发布构建使用 `./gradlew :app:assembleLiteRelease :app:assembleFullRelease -PenableAbiSplits=true`，产物位于 `app/build/outputs/apk/<lite|full>/release/`。

---

基于 Kotlin、Jetpack Compose 和 Material 3 Expressive 构建，设计参考 [prism_ui](https://github.com/chen08209/prism_ui)。采用 [GPL-3.0](LICENSE) 许可证。

<sub>截图和录屏来自 Android 真机，音乐和视频通过 SMB 播放。封面、歌词与影音内容归各自权利人所有。</sub>
