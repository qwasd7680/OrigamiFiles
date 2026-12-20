# Origami Files

基于 Jetpack Compose 与 Material 3 Expressive（M3E）的 Android 多格式文件管理器，视觉参考 [prism_ui](https://github.com/chen08209/prism_ui)。

- 仓库：<https://github.com/qwasd7680/OrigamiFiles>
- 版本：`v1.0.0`（`minSdk 26` / `targetSdk 36`）

## 主要特性

- **首页与存储管理**：可编辑便当式卡片、空间分析（大文件 / 可清理文件）、实时悬浮传输胶囊（复制/移动/压缩/解压/下载）。
- **自定义顶部快捷栏**：在文件页顶部固定常用本地、ROOT 或远程目录（如 `Download`）并自由调整顺序；支持同类数字文件名自然序号排序。
- **本地、ROOT 与压缩包**：支持内部存储、外置存储卷、`ROOT /` 受保护目录操作，以及 `.zip` 虚拟浏览与解压。
- **SMB / FTP / SFTP 互联**：加密保存凭据，SFTP 主机指纹校验；远程图片免下载直连预览，支持**按文件夹递归下载**与批量下载。
- **办公文档与 PDF 内置预览**：点击远程文档静默缓存直接预览（不创建下载任务）：
  - **Word**（`.docx` / `.doc` / `.odt` / `.rtf`）：A4 分页渲染、页眉页脚、表格合并、内嵌图片、双指缩放与白纸/夜间护眼切换。
  - **Excel**（`.xlsx` / `.xlsm` / `.xls` / `.csv` / `.tsv` / `.ods`）：多表切换、固定行列头、双指无级缩放、合并单元格、公式详情条与搜索。
  - **PowerPoint**（`.pptx` / `.ppt` / `.odp`）：按画幅渲染、左右翻页、缩放与演讲者备注。
  - **PDF**：分页缩放、加密提示与外部应用打开。
- **音视频播放器**：
  - **音频**：默认接入原生后台 `MediaSession` 媒体控制与通知卡片，FFmpeg 扩展支持 ALAC / FLAC / AC-3 / E-AC-3 / TrueHD 等解码，支持内嵌或同目录歌词与专辑图。
  - **视频**：分栏选集、MKV 内封与外挂字幕、多音轨、长按倍速、自适应比例与小窗播放（PiP）。
  - **播放历史与自动续播**：在设置中可开启/关闭及配置历史保存时间（`7 天` / `30 天` / `90 天` / `永久`）。
- **个性化与更新**：动态取色、纯黑 OLED、可拖动液态玻璃底部导航、关于页（含开发者介绍、开源组件详情页与 GitHub Releases 检查更新）。

## 本地构建

环境要求：JDK 17+、Android SDK。

```powershell
# 运行单元测试
.\gradlew.bat :app:testDebugUnitTest

# 构建 Debug APK
.\gradlew.bat :app:assembleDebug

# 构建签名 Release APK（需本地配置 keystore.properties 与 app/*.jks）
.\gradlew.bat :app:assembleRelease
```

`keystore.properties`、`*.jks`、`*.keystore` 均已在 `.gitignore` 中排除，不会提交至仓库。

## 设计与开源致谢

完整组件版本与许可详情见应用内「设置 → 关于 → 核心开源组件」。

- [prism_ui](https://github.com/chen08209/prism_ui)
- [MG Aide](https://github.com/Sennagi/mgaide)
