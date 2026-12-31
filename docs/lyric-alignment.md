# 设备端歌词打轴（实验功能）

## 使用

在 Full 版前往「设置 → 播放与歌词 → 自动逐字打轴」开启功能。Lite 版可以显示已有的逐字歌词。支持在设置页直接在线下载约 8.7 MB 的模型和读音表，或导入 [NeriPlayer 官方 v3 离线包](https://github.com/cwuom/NeriPlayer/releases/download/lyric-alignment-v3/nla-offline-v3-arm64-v8a.zip)（请保留 ZIP 原样），也可查看与清空打轴缓存、移除已安装模型。应用只从校验通过的包中读取两个模型和读音表。ARM64 与 x86_64 共用模型，推理运行库来自应用自身。

开启后，打开本地或 NAS（SMB / FTP / SFTP / WebDAV）歌曲的播放页，会自动处理 15 分钟内、有至少两行文本且没有逐字时间的歌曲（NAS 歌曲上限 256 MiB）。支持普通话、粤语、日语和英语。需要提供歌词，可使用同名 TXT 或 LRC、内嵌歌词或已匹配的在线歌词。模型不会听写歌词。打轴本身不上传音频或文本，播放器原有的联网搜索设置独立生效。

NAS 歌曲严格复用播放器已经取回的音频缓存，不会向 NAS 发起第二条下载连接：SMB 直接复用分块缓存和预缓冲头部，FTP / SFTP / WebDAV 复用播放流中已读取的 1 MiB 分块（支持 M4A `moov` 尾部探测、OGG 探测等非顺序读取拼接，以及尾部跳过元数据的校验回退）。48 MiB 以内全程在内存中完成，超过 48 MiB 时在后台协程逐步落盘到临时文件并在完成后立即删除。播放器缓冲时会主动让出 CPU，解码和推理在后台线程优先级运行，避免影响正常播放。若中途开启或跳过了片段，歌词副标题会静默显示「等缓存」，重新打开本曲或从头播放补齐后自动继续。

在设置页关闭「自动逐字打轴」后会立即恢复原歌词。原始文件不会被改写。结果保存在应用缓存目录（含远程协议、连接、路径、大小与修改时间指纹），最多保留 500 首；二次播放命中缓存时无需等待音频缓存。切歌、切换歌词来源或退出播放页面会取消当前任务。解码或对齐失败时保留原歌词。低可信度行不显示逐字时间。

当前不处理压缩包内歌曲和需要 Root 的文件，不支持导出。仅在 Android 9 及以上的 64 位进程启用。ARM64 需要 CPU 支持 LSE，无法确认时跳过，避免上游 ExecuTorch 1.5.1 运行库在旧处理器上崩溃。

## 构建与测试

使用 JDK 17、Android NDK 28.2.13676358 和 CMake 3.22.1。运行 `gradlew :app:assembleFullDebug :app:testFullDebugUnitTest :app:assembleFullDebugAndroidTest`。测试用音频和模型不入库。

设备测试类为 `com.origami.files.media.alignment.OnDeviceAlignmentTest`。在安装 debug APK 和测试 APK 后，将自有测试录音 `sample.wav` 和每行一句的 `sample.txt` 放入应用私有的 files 目录。通过 instrumentation 参数 `-e nlaFixture sample` 启用推理和缓存回读测试，音频扩展名可用 `-e nlaFormat flac` 等参数替换。若使用离线包，将其作为 `files/nla-offline.zip` 并加 `-e nlaImport true`。未指定样本时仅测试原生桥接。

## 来源与许可证

- [NeriPlayer，cwuom 和贡献者，提交 4c3756d](https://github.com/cwuom/NeriPlayer/tree/4c3756dd80223b08a156e87f6a14d318ec2160b8)，按 [GPL-3.0](../LICENSE) 引用和修改。2026-12-26 移植。
- 原生文件来自 `modules/native/src/main/cpp/lyricalign` 和 `vocalsep/neri_vocalsep_fft.*`，独立构建并修改了 JNI 包名。Kotlin 代码来自 `modules/lyrics` 的 align 和 LyricCreditFilter、`modules/playback/runtime` 的 lyrics/align/engine、insight 和 OfflineFfmpegDecoder。修改了分包、时间映射、本地解码和运行时加载，适配 Origami 的歌词结构。模型安装、缓存和界面由 Origami 实现。
- [NeriPlayer NLA v3](https://github.com/cwuom/NeriPlayer/releases/tag/lyric-alignment-v3)，[DOI 10.5281/zenodo.25461416](https://doi.org/10.5281/zenodo.25461416)。两份未修改的权重由 cwuom 提供，采用 [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/)，仅供非商业使用。模型和读音表不随 APK 分发。[模型、训练数据和词典署名](../app/src/full/assets/licenses/nla-NOTICE.txt)。
- [ExecuTorch 1.5.1](https://github.com/pytorch/executorch/tree/v1.5.1) 使用 [BSD 许可](../app/src/full/assets/licenses/executorch-LICENSE.txt)。fbjni 和 NativeLoader 采用 Apache-2.0。
