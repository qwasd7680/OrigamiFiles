# Origami Files

基于 Jetpack Compose 与 Material 3 Expressive（M3E）构建的 Android 多格式文件管理器，视觉设计参考 [prism_ui](https://github.com/chen08209/prism_ui)。

- 仓库地址：<https://github.com/qwasd7680/OrigamiFiles>
- 当前版本：`v1.0.0`（`minSdk 26` / `targetSdk 36`）

## 核心特性

### 仪表盘首页与存储管理
- **便当式首页**：支持卡片排序、显隐编辑、存储空间占比条、动态扫描按钮与存储分析（大文件 / 可清理文件与 APK 一键直达）。
- **传输任务管理**：首页仅在存在任务时于顶部展示传输卡片，全局悬浮实时进度胶囊支持复制、移动、压缩、解压与远程下载进度及速率反馈。
- **自然序号排序**：自动识别 `1.jpg`、`2.jpg`、`10.jpg` 等同类数字文件名并按序号排序（文件浏览与分类页均支持排序与视图切换）。

### 本地、ROOT 与压缩包
- 支持内部存储、外部存储卷及 `ROOT /`（`/data/data`、`/sdcard/Android/data` 等受保护目录）访问与操作。
- 支持 `.zip` 虚拟目录浏览与按需解压。
- 统一的返回导航策略，保证顶部返回按钮与系统左滑返回在本地目录、ROOT 根目录、远程服务器与压缩包之间行为一致。

### 远程互联（SMB / FTP / SFTP）
- 支持 SMB2/SMB3、FTP、SFTP 连接管理与全屏编辑页，连接凭据使用加密存储（`ConnectionVault`），SFTP 支持主机指纹校验与信任管理（`SftpTrust`）。
- **免下载内存预览图片**：远程图片直连读取至内存解码（`ImageDecoder` / Coil 内存缓存），结合 64 KB EXIF 缩略图快路径与相邻图片预取，支持双指缩放与左右滑动切换。
- **远程文件直开**：远程音视频通过自定义 Media3 数据源流式播放；Office / PDF / 压缩包 / APK 等文件通过智能临时缓存自动打开与复用。

### 多格式预览与视频播放器
- **分栏视频播放器**（`VideoPreviewScreen`）：上方固定画面、下方展示同目录视频列表与控制项；支持横屏全屏、倍速、自动连播、进度条拖拽。
- **字幕与多音轨 / 杜比音频**：识别 MKV 内封字幕（SRT / ASS 等）与同目录同名外挂字幕，支持字幕大小调节；集成 Media3 FFmpeg 音频扩展，支持 AC-3 / E-AC-3 / TrueHD 等多声道音频软解兜底与音轨信息展示（杜比视界与全景声效果仍取决于设备与输出链路）。
- **更多格式**：音频波形播放、图片查看、PDF 分页预览、代码/文本高亮编辑、APK 信息解析与安装。

### 个性化与内置更新
- 支持 Material You 动态取色、4 种配色风格、深色 / 纯黑 OLED 模式、液态玻璃悬浮底部导航（支持拖动切换与三档玻璃强度）。
- 内置 **关于页面** 与 **GitHub Releases 更新检查**：支持语义化版本比对、按 ABI 自动筛选 APK 安装包、波浪进度条下载与调起系统安装器。

## 技术栈与架构

- **UI 与动效**：Kotlin、Jetpack Compose、Material 3 Expressive、Haze、Capsule、MaterialKolor
- **媒体与图像**：Coil 3、AndroidX Media3（ExoPlayer + UI + FFmpeg 音频扩展）、ExifInterface
- **网络与安全**：SMBJ、BouncyCastle、Apache Commons Net（FTP）、mwiede/JSch（SFTP）、本地加密凭据存储
- **架构组织**：`MainViewModel` 配合按职责拆分的控制器：
  - `BrowserController`（目录与压缩包浏览）
  - `StorageController`（存储卷、最近文件与扫描分析）
  - `CategoryController`（分类筛选与搜索）
  - `ConnectionController`（SMB/FTP/SFTP 连接与下载）
  - `PreviewController`（多格式预览路由与缓存）
  - `FileDetailsController`（文件详情、EXIF、MD5）
  - `SettingsController`（主题、偏好与子页面状态）
  - `AppUpdateRepository`（GitHub Releases 更新检查与下载）

## 本地构建

环境要求：JDK 17+、Android SDK（`compileSdk 37.2`）。

```powershell
# 运行单元测试
.\gradlew.bat :app:testDebugUnitTest

# 构建 Debug APK
.\gradlew.bat :app:assembleDebug

# 构建签名 Release APK（需先在本地配置签名文件）
.\gradlew.bat :app:assembleRelease
```

### Release 签名说明

为了避免泄露签名私钥，`/keystore.properties`、`*.jks`、`*.keystore` 均已加入 `.gitignore`，不会提交到 Git 仓库。如需构建签名 Release 包，请在项目根目录自行创建 `keystore.properties`：

```properties
storeFile=origami-release.jks
storePassword=你的密码
keyAlias=你的别名
keyPassword=你的密码
```

并将对应的 `.jks` 文件放在 `app/` 目录下。

## 设计与开源致谢

- [prism_ui](https://github.com/chen08209/prism_ui) — 视觉规范与圆角分层参考
- Jetpack Compose、Material 3、Haze、Capsule、MaterialKolor、Coil 3、AndroidX Media3、SMBJ、BouncyCastle、Apache Commons Net、JSch

## 已知说明

- 本项目仍在持续迭代中，部分真实 ROOT 环境、外置 SD 卡及不同厂商设备兼容性仍在验证完善。
- 如仓库尚未发布 Release，设置页与关于页的「检查更新」会提示暂未发布 Release。
