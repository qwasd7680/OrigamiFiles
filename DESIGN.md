# Origami Files：设计规范 v2（Jetpack Compose · 类 M3 Expressive）

> **用途**：这是写给 AI 编码助手的**唯一设计依据**。生成或修改任何 UI 代码前，必须先读完本文档。
> **技术栈**：Kotlin + Jetpack Compose + Material 3（启用 Expressive API）。
> **视觉参考**：结合 Material You 设计与 Apple 式交互，组件语言参考 [prism_ui](https://github.com/chen08209/prism_ui)。
> **一句话风格**：**Material You 动态取色 + M3 Expressive 的形状与动效 + iOS 式的连续圆角、分组列表、吸附面板和悬浮玻璃导航。**
> **产品定位**：Android 文件管理器，主打 ① 多格式支持 ② 美观界面。

> [!IMPORTANT]
> prism_ui 采用 GPL-3.0 协议。本规范只借鉴其**设计语言和数值**，Compose 代码要自己实现，**不要逐行翻译其 Dart 源码**。

---

## 0. 给 AI 的硬性规则

1. **只用令牌**：颜色、字号、圆角、间距、时长、弹簧参数一律从 `ui/theme/` 下的令牌中取（第 11 节）。禁止在组件里写 `Color(0xFF…)`、`16.dp`、`tween(300)` 这类魔法值；缺令牌时先补到令牌文件里。
2. **颜色只取语义角色**：用 `MaterialTheme.colorScheme.*` 加本规范扩展的 `AppTheme.colors.*`（表面层级、状态色、文件类型色）。浅色、深色、纯黑三种模式必须同样精致。
3. **默认 `MaterialExpressiveTheme`**：启用 `MotionScheme.expressive()`。能用 M3E 现成组件的就用，再按本规范覆盖形状和颜色；没有现成组件时才自己实现。
4. **所有矩形圆角都用连续曲率圆角（squircle）**；圆形、胶囊、M3E 装饰形状（Cookie、Sunny 等）除外。
5. **嵌套圆角要同心**：外层圆角 = 内层圆角 + 内边距（例：按钮组外框 26 = 内层胶囊 18 + 内边距 8）。
6. **状态变化优先用“形状变形 + 颜色变化”表达**（M3E 精髓），例如开关的图标底板开启时从圆形变成 6 瓣饼干形。不要只换个图标了事。
7. **悬浮层（导航栏、顶栏操作按钮、多选操作条、横幅）才用玻璃或模糊**，内容层不用。
8. **触控目标 ≥ 48dp**；数字统一用等宽数字（`fontFeatureSettings = "tnum"`）。
9. **文件类型的颜色和图标只能来自第 6 节的映射表。**
10. 每完成一个界面，对照第 13 节的验收清单逐项检查。

---

## 1. 设计原则

| 原则 | 说明 | 落地 |
|---|---|---|
| **一色成系** | 用户只选一个种子色（或用壁纸取色），全局跟着变 | 设置里提供 8 个预设色、壁纸动态色、4 种配色风格 |
| **便当卡片（Bento）** | 首页是大圆角卡片拼成的仪表盘，卡片可半宽、可整行 | 存储、分类、最近、传输任务都做成卡片，用户可以编辑排序（第 9.1 节） |
| **形状有生命** | M3E 形状会变形、旋转、呼吸，用来表达状态 | 清理按钮从圆形变成 9 瓣饼干形；传输进度用波浪进度条 |
| **数字是主角** | 大号粗体数字配小号灰色单位 | `128.4 GB`、`42% 已用`、`3 项任务` |
| **内容为主，控件悬浮** | 内容铺满全屏，导航和操作浮在上面 | 悬浮胶囊导航栏，列表滚到它下面时透过玻璃可见 |
| **每个设置都可预览** | 外观设置用缩略图让用户直接看效果，不是一排文字单选 | 主题模式、纯黑、导航栏样式、玻璃效果都配迷你屏幕预览（第 9.5 节） |

---

## 2. 颜色

### 2.1 种子色

- **默认：跟随系统动态色**（Android 12+ 壁纸色，浅色和深色可以有不同种子）；系统不支持时使用默认品牌色。
- **品牌默认种子色**：`#F44847`（默认品牌红，可按需更换）。
- **预设色（按顺序）**：`#F44847` 品牌 · `#007AFF` 蓝 · `#CB30E0` 紫 · `#FF2D55` 粉 · `#FF8D28` 橙 · `#FFCC00` 黄 · `#34C759` 绿 · `#8E8E93` 灰，外加一个自定义色板。
- 实现：用 [MaterialKolor](https://github.com/jordond/MaterialKolor)（Compose 版的 material-color-utilities），通过 `rememberDynamicColorScheme(seedColor, isDark, style, isAmoled)` 生成配色。

### 2.2 四种配色风格（对应 prism_ui 的 `ColorStyle`）

| 风格 | 特点 | MaterialKolor 实现 |
|---|---|---|
| **鲜明 vivid**（默认） | 种子色本身就是强调色 | `PaletteStyle.Content`；然后把 `primary` 改成种子色本身（明度限制在 35–60，深色模式限制在 50–75），`onPrimary` 为白色 |
| **沉浸 tinted** | 背景也带上种子色的色相 | 同上，另外所有中性表面的彩度设为 `min(种子彩度/6, 10)` |
| **柔和 soft** | 低饱和、温和 | `PaletteStyle.TonalSpot` |
| **单色 monochrome** | 只剩明度 | `PaletteStyle.Monochrome` |

全局约束（在生成后修正）：
- 中性表面彩度上限：纸面 1.5（浅色）/ 3（深色），容器 3，`outlineVariant` 4。背景只能**极轻微**地带一点色相。
- 深色模式：`onSurface` 明度 97；`surfaceContainer` / `High` / `Highest` 的明度分别固定为 **15 / 21 / 27**。
- `primaryContainer` 彩度上限 48。
- **纯黑模式**：深色下 `surface = #000000`，其余容器整体下移相同的明度（MaterialKolor 的 `isAmoled = true` 再做微调即可）。

### 2.3 表面层级（层次的核心）

扩展令牌 `AppTheme.colors.surfaceLevel`：

| 层级 | 浅色 | 深色 | 用途 |
|---|---|---|---|
| `page` | `surfaceContainer` | `surface` | 页面底色（浅色是淡灰，卡片因此显得“白”） |
| `card` | `surfaceBright`（≈白） | `surfaceContainer` | 便当卡片、分组列表 |
| `block` | `surfaceContainer` | `surfaceContainerHigh` | 卡片内的子块（例如速度卡片里的两个小块） |
| `inset` | `surfaceContainerHighest` | `surfaceContainerHighest` | 字母头像、进度条轨道、未选中的分段按钮、输入框 |

- 子元素层级 = 父层级的下一级（page → card → block → inset）。
- 底部面板和对话框在深色下**整体抬一级**；面板里再弹面板时不再继续抬。
- 进度条第二序列色 = `primary` 以 45% 不透明度叠在 `card` 上。

### 2.4 状态色

| 状态 | 鲜明 / 沉浸风格 | 柔和 / 单色风格 | 文件管理器用途 |
|---|---|---|---|
| success | `#34C759` | 由 `#4CAF50` 生成的色调板，明度 40/80 | 复制完成、“● 已连接”的 USB |
| warning | `#FF8D28` | 由 `#FF9800` 生成的色调板，明度 40/80 | 存储剩余 < 10% |
| error / destructive | `#FF383C`（深色 `#FF4245`） | M3 error | 删除、失败 |

- 状态容器（徽标胶囊的底色）彩度上限 16。
- **状态胶囊**：`● 运行中` 样式，底色用 successContainer，文字和圆点用 success，`caption1` 加粗，圆角为 full。

### 2.5 透明度令牌

`0.80 / 0.60 / 0.55（编辑模式下压暗其他卡片）/ 0.50 / 0.38（禁用） / 0.30 / 0.15 / 0.12 / 0.10 / 0.08（选中标记） / 0.04（悬停）`

---

## 3. 字体排版

prism_ui 用的是 iOS Dynamic Type 字阶，1pt 对应 1sp。字间距一律为 0，**大数字除外**（字间距 = −0.02 × 字号）。字体用系统默认，设置里允许用户选择字体，并把字号缩放限制在 **0.8–1.4**。

| 令牌 `AppText` | 字号 / 行高 | 常规 / 强调字重 | 映射到 M3 `Typography` | 用途 |
|---|---|---|---|---|
| `display` | 40/44 | 400/700 | `displaySmall` | 存储总量大数字 |
| `largeTitle` | 34/41 | 400/700 | `headlineLarge` | 一级页面大标题 |
| `title1` | 28/34 | 400/700 | `headlineMedium` | 小卡片里的数字 |
| `pageTitle` | 24/30 | 600/700 | `headlineSmall` | 顶栏折叠后的标题 |
| `title2` | 22/28 | 400/700 | `titleLarge` | 预览页标题 |
| `title3` | 20/25 | 400/600 | — | 面板标题 |
| `headline` | 17/22 | 600 | `titleMedium` | 列表强调文字 |
| `body` | 17/22 | 400/600 | `bodyLarge` | 文件名（列表） |
| `callout` | 16/21 | 400/600 | `labelLarge`（600） | 开关卡片标题、按钮 |
| `subheadline` | 15/20 | 400/600 | `bodyMedium` / `titleSmall`(600) | **默认文字**、手机上的卡片标题（600） |
| `footnote` | 13/18 | 400/600 | `bodySmall` | 元信息、分组标题（600，`onSurfaceVariant`） |
| `caption1` | 12/16 | 400/600 | `labelMedium` | 卡片内标签（等宽数字，`onSurfaceVariant`） |
| `caption2` | 11/13 | 400/600 | `labelSmall` | 角标、时长 |

**仪表盘文字角色**（`DashboardText`）：

| 角色 | 规格 |
|---|---|
| `cardTitle`（手机） | `subheadline` 强调 |
| `cardTitle`（平板 / 桌面） | `footnote` 强调 + `onSurfaceVariant` |
| `figure` 数字 | 指定字阶的强调字重 + 等宽数字 + 字间距 −0.02em |
| `unit` 单位 | `subheadline`（或 `footnote`）强调 + `onSurfaceVariant`，和数字基线对齐 |
| `label` 标签 | `caption1` + 等宽数字 + `onSurfaceVariant` |
| `rowTitle` 行标题 | `subheadline` 强调 |

数字过宽时先等比缩小，最多缩到 0.75 倍；再放不下就截断，并在长按时用提示气泡显示完整内容。

---

## 4. 形状

### 4.1 圆角令牌（连续曲率圆角）

| 令牌 | 值 | 用途 |
|---|---|---|
| `xs` | 4 | 标签 |
| `sm` | 8 | 列表里的小缩略图 |
| `tableHeader` | 12 | 表头 |
| `badge` | 14 | 卡片内小徽标 |
| `md` / `tab` | 16 | 菜单项、输入框、分段控件里的选项 |
| `lg` | 20 | 设置预览卡片、桌面端卡片内的块 |
| `block`（手机） | **22** | 卡片内的子块 |
| `xl` | 24 | 弹出菜单卡片（16 + 8） |
| `listGroup` | **26** | 分组列表、按钮组外框 |
| `xxl` | 28 | |
| `card` | **34（手机）/ 32（平板、桌面）** | 便当卡片（比面板还圆） |
| `alert` | 34 | 对话框 |
| `sheet` | 38 | 底部面板 |
| `full` | 胶囊 | 状态胶囊、分段按钮、开关、悬浮导航栏 |

**Compose 实现**：
- 首选：[Kyant0/Capsule](https://github.com/Kyant0/Capsule) 的 `ContinuousRoundedRectangle(radius)`（连续曲率，带 G2 平滑）。
- 备选：用 `androidx.graphics:graphics-shapes` 的 `RoundedPolygon.rectangle(rounding = CornerRounding(r, smoothing = 0.6f))`，再 `.toShape()`。
- 统一封装为 `AppShapes.card`、`AppShapes.block` 等，同时把 M3 的 `Shapes(extraSmall…extraLarge)` 也覆盖成对应的连续曲率圆角，保证 M3 组件风格一致。

### 4.2 M3 Expressive 装饰形状（`MaterialShapes`）

| 形状 | 用途 |
|---|---|
| `Circle` ↔ `Cookie9Sided` | **主操作按钮的状态变形**：空闲时是带图标的圆形，执行中（扫描、清理、传输中）变形为 9 瓣饼干形，同时旋转 2π/9；变形时长 450ms |
| `Circle` ↔ `Cookie6Sided` | **开关卡片的图标底板**：关闭时圆形（`inset` 色），开启时 6 瓣饼干形（`primary` 色），尺寸 48 |
| 12 瓣形（`Cookie12Sided` / `Sunny`） | **英雄卡片的背景装饰**：放在卡片右侧半出血位置，用 `primary` 10% 不透明度，执行中时放大 12% 并缓慢旋转 |
| `Pill` / `Clover4Leaf` / `SoftBurst` 等 | 空状态插画、文件类型大图标的底板（只在预览页和空状态里用，列表里不用） |

- 变形用 `Morph(start, end)`，配合 `toPath(progress)` 在 `drawWithCache` 里绘制。路径要缓存，不要每帧重新生成。
- 加载状态用 M3E 的 `LoadingIndicator` / `ContainedLoadingIndicator`（形状轮换），**不要**用传统的转圈。

---

## 5. 间距、尺寸与布局

### 5.1 断点

| 视图 | 宽度 | 导航 | 首页列数 |
|---|---|---|---|
| mobile | < 600 | 底部悬浮导航栏 | 1 列（内容最宽 560，居中；侧边距 = `max(16, (宽 − 560) / 2)`） |
| laptop | 600–839 | 导航栏 / 侧边导航（`WideNavigationRail`） | 2 列 |
| desktop | ≥ 840 | 侧边栏（可模糊背景） | 宽度 < 860 时 2 列，≥ 860 时 4 列 |

### 5.2 间距令牌

| 令牌 | 值 |
|---|---|
| 卡片间距 `cardGap` | **8（mobile）/ 12（laptop）/ 16（desktop）**，按 `mAp` 缩放 |
| 大卡片内边距 | 窄屏：水平 20 / 垂直 18；宽屏：水平 22 / 垂直 20 |
| 小卡片 / 块内边距 | 左 16、上 14、右 16、下 12 |
| 卡片头 | 高 26（手机）/ 24；图标 18；图标、标题、行尾元素之间间距 8；行尾箭头 18 |
| 卡片内行距 | 12（大行）/ 8 / 6（标签与数值） |
| 页面区块间距 | 16；区块标题到内容 8 |
| 分组列表 | 页边距 16（屏宽 < 400）/ 20；分组间距 35；分组标题到第一行 6 |
| 列表行 | 最小高 44（点击区补足到 48）；单行垂直内边距 15.5，双行 10；前导徽章 30（图标 20），与标题间距 12 |
| 顶栏 | 一级页面 72（大标题），面板里 48/68；顶栏到内容 12 |
| 列表底部留白 | 32 + 导航栏高度 + 系统手势区高度 |

> `ap` / `mAp`：尺寸随系统字号缩放的系数为 `1 + (fontScale − 1) × 0.5`；`mAp` 取 `min(该系数, 1)`，即只缩小不放大。

### 5.3 阴影（只给便当卡片用）

仪表盘卡片带非常淡的多层阴影，按 CSS 参数给出：

| 级别 | 浅色 | 深色 |
|---|---|---|
| `e1`（静止卡片） | `0 0.5 1 #0000000D`, `0 2 6 #0000000A`, `0 12 32 −6 #00000017` | `0 1 2 #00000080`, `0 10 28 −6 #0000008C` |
| `e2`（编辑时被拖起的卡片） | `0 1 3 #0000000F`, `0 10 24 #00000014`, `0 32 64 −12 #00000038` | `0 2 6 #00000080`, `0 32 64 −12 #000000B3` |
| `mark`（卡片上的悬浮小按钮） | `0 1 2 #00000014`, `0 4 10 #00000024` | `0 1 2 #00000036`, `0 4 10 #0000005C` |

- Compose 1.9+ 用 `Modifier.dropShadow(shape, Shadow(radius, spread, color, offset))` 逐层叠加。CSS 的 blur 是 sigma 的两倍，接入时先对照截图校准，**宁可偏淡**。
- 分组列表、设置项**不加阴影**，只靠表面层级区分。

### 5.4 控件尺寸

| 控件 | 规格 |
|---|---|
| 悬浮导航栏 | 高 62，内边距 4，距屏幕边缘 21，图标 28，标签 10/12sp，最多 5 项；选中项背后有一个胶囊“透镜”，切换时带弹性滑动 |
| 按钮组 / 分段 | 外框圆角 26，内边距 8；选中项为 `primary` 实心胶囊 + `onPrimary` 文字，未选中项为 `inset` 底色；图标在上、文字在下（手机）或图标在左（宽屏） |
| 开关 | 52×32（M3E `Switch` 默认尺寸接近，滑块按下时会拉伸） |
| 开关卡片 | 图标底板 48（圆形 / 6 瓣饼干形）+ `callout` 强调标题 + `footnote` 状态 + 行尾开关，左右内边距相等，保证同心 |
| 字母头像 | 圆角 `badge`，`inset` 底色，`caption1` 强调字重，1–2 个字母（例如 `SD`、`U`） |
| 波浪进度条 | 线宽 4，振幅 3，波长 12，已完成段与轨道间隔 6，末端圆点 4（直接用 `LinearWavyProgressIndicator`，按这些参数调整） |
| 弹出菜单 | 宽 160–280，卡片内边距 8，菜单项内边距 12，图标 20 |
| 横幅 | 最小高 52，最大宽 556，最多叠 3 条 |

---

## 6. 文件类型视觉体系（多格式支持的核心）

### 6.1 类型徽章

**底板色 + 线性图标**，连续曲率圆角（约为边长的 0.27 倍）。列表里尺寸 40，分类网格里 48，详情页 72。

- **“彩色图标”开关**（`filledPrefixIcons`）：开启时显示彩色底板加白色图标；关闭时只显示 `onSurfaceVariant` 色的线性图标、没有底板，更素雅。
- 单色风格下：所有底板变成同色相的灰阶，不同类别使用不同明度。
- 和种子色冲突时：任何类别色与 error 色相相差小于 35° 时，改为偏移 45° 避开，防止被误读成报错。

| 类别 | 扩展名 | 底板色（浅 / 深） | 图标（Material Symbols Rounded） |
|---|---|---|---|
| 文件夹 | — | `primary`（随主题） | `folder` |
| 图片 | jpg png webp heic gif svg raw | `#34C759` / `#30D158` | `image` |
| 视频 | mp4 mkv mov avi webm | `#FF2D55` / `#FF375F` | `movie` |
| 音频 | mp3 flac wav aac ogg m4a | `#FF8D28` / `#FF9F0A` | `music_note` |
| PDF | pdf | `#FF3B30` / `#FF453A` | `picture_as_pdf` |
| 文档 | doc docx odt rtf md | `#007AFF` / `#0A84FF` | `description` |
| 表格 | xls xlsx csv ods | `#30B158` / `#32D74B` | `table_chart` |
| 演示 | ppt pptx key odp | `#FF6B00` / `#FF7A1A` | `slideshow` |
| 压缩包 | zip rar 7z tar gz | `#A2845E` / `#AC8E68` | `folder_zip` |
| 代码 / 文本 | txt json xml kt py js log | `#5856D6` / `#5E5CE6` | `code` |
| 安装包 | apk apks xapk | `#00C7BE` / `#63E6E2` | `android` |
| 电子书 | epub mobi azw3 | `#CB30E0` / `#BF5AF2` | `menu_book` |
| 字体 | ttf otf woff | `#8E8E93` / `#98989D` | `font_download` |
| 未知 | * | 种子色相、彩度 ≤ 12 的灰色 | `draft` |

图标统一使用 **Material Symbols Rounded**，可变字体参数为 weight 400、grade 0、optical size 24，未选中 FILL = 0，选中或强调时 FILL = 1（导航栏选中项切换到填充样式）。

### 6.2 缩略图

- 图片 / 视频：显示真实缩略图（Coil 3 + 自定义 Fetcher）。列表里圆角 `sm`，网格里 `md`；视频右下角显示 `caption2` 时长胶囊（黑色 55% 不透明度）。
- 音频：显示专辑封面，没有封面时显示徽章。PDF / 电子书：渲染首页，加 0.5dp `outlineVariant` 描边。APK：显示应用自带图标，不加底板。
- 加载中：同尺寸的骨架屏（1600ms 微光动画）。加载失败：退回到类型徽章。

### 6.3 预览器

| 类别 | 方式 | 交互 |
|---|---|---|
| 图片 | 全屏，支持双指缩放和双击放大 | 左右滑动切换；下滑返回（背景跟随手势变淡，图片缩回列表中的原位置） |
| 视频 / 音频 | Media3 ExoPlayer，控件放在玻璃悬浮条上 | 音频显示大封面，进度条用 **波浪进度条**（播放中有波浪，暂停后变平） |
| PDF / 电子书 | `PdfRenderer` 分页渲染，顶部显示页码胶囊 | 目录用侧边面板 |
| 文本 / 代码 | 语法高亮，等宽字体，显示行号 | 页内查找、自动换行 |
| 压缩包 | 当作虚拟文件夹浏览 | 解压时用传输卡片显示进度 |
| APK | 信息卡：图标、包名、版本、权限 | 安装按钮用 M3E 大号实心按钮 |
| 未知 | 空状态（M3E 形状插画）+ 用其他应用打开 | — |

---

## 7. 材质：悬浮玻璃

设置项“液态玻璃”有三档：**无 / 标准 / 超高**。

| 档位 | 实现 | 适用设备 |
|---|---|---|
| 无 | 不透明的 `card` 色 + 0.5dp `outlineVariant` 描边 + `mark` 阴影 | 全部设备 / 省电模式 |
| 标准 | 背景模糊（[Haze](https://github.com/chrisbanes/haze)，或 API 31+ 的 `RenderEffect.createBlurEffect`）+ 半透明着色 + 顶部 1px 高光 | API 31+ |
| 超高 | 折射、边缘高光、色散（[Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) 的 backdrop 方案，基于 AGSL） | API 33+ |

着色参数参考 prism_ui：
- 浅色：常规玻璃 `#FDFDFD` 54%，饱和度 ×2.08，对比度 +0.4；胶囊玻璃 `#F4F4F4` 58%，雾化 0.72，雾化模糊 15.6。
- 深色：常规玻璃为卡片色 62%，饱和度 ×2.84，对比度 −0.4；胶囊玻璃 48%。

另外，“导航栏样式”设置可选**悬浮**（默认，胶囊形，内容可以滚到它下面）或**停靠**（贴底的实色栏，这一模式下不用玻璃）。

---

## 8. 动效

### 8.1 基础：M3 Expressive 的动效方案

全局使用 `MotionScheme.expressive()`，组件内部用 `MaterialTheme.motionScheme.*Spec()` 取值：

| 规格 | 参数（阻尼比 / 刚度） | 用途 |
|---|---|---|
| `fastSpatialSpec` | 0.6 / 800 | 按压缩放、开关、小元素位移 |
| `defaultSpatialSpec` | 0.8 / 380 | 卡片展开、导航栏选中项移动、面板 |
| `slowSpatialSpec` | 0.8 / 200 | 整页转场、大形状变形 |
| `fast/default/slowEffectsSpec` | 1.0 / 3800 · 1600 · 800 | 颜色、透明度（效果类动画**不回弹**） |

> 空间类动画（位置、尺寸、形状）可以回弹，效果类动画（颜色、透明度）不回弹，这是 M3E 的核心约定。

### 8.2 场景参数（参考 prism_ui，用 `duration + bounce` 换算成弹簧）

| 场景 | 参数 |
|---|---|
| 页面进入 / 返回 | 300ms，无回弹；被覆盖的页面左移 30% 并压暗 10%；支持系统预测性返回手势（Predictive Back） |
| 卡片 → 详情页（容器变换） | 340ms，形状和圆角同步变形（`SharedTransitionLayout` + `sharedBounds`） |
| 主按钮的圆形 → 饼干形变形 | 450ms，同时旋转 2π/9 |
| 英雄卡片背景辉光 | 扩散 700ms，着色 450ms，关闭 420ms，曲线 cubic(0.2, 0.9, 0.3, 1) |
| 底部面板 | 500ms；吸附档位为屏高的 9/16 和 0.9；越界时橡皮筋效果（系数 0.55） |
| 弹出菜单 | 从锚点“水滴”形态展开，450ms；关闭 500ms，缩到 0.8 |
| 导航栏透镜 | 移动 400ms，回弹 0.15；稳定 500ms，回弹 0.32；拖拽时透镜被拉伸（果冻效果） |
| 卡片编辑模式 | 卡片轻微摇摆（旋转约 ±0.0075 圈），被拖起的卡片放大 10%、换用 `e2` 阴影；新卡片从 0.92 倍缩放出现 |
| 列表首次进入 | 每项错开 60ms，上浮 12dp 并淡入 |
| 标签页切换 | 用户可选“滑动”或“淡入淡出”（220ms，easeInOut） |
| 按压 | 列表行按下 150ms 后才显示高亮（避免滑动时误闪）；卡片按下缩小到 0.97 |

> 换算公式：`stiffness = (2π / duration秒)²`，`dampingRatio = 1 − bounce`。
> 加载状态至少显示 400ms。系统关闭动画（`ANIMATOR_DURATION_SCALE = 0`）时，所有动画直接跳到终态。

---

## 9. 关键页面

### 9.1 首页（便当仪表盘）
顶部是大标题“Origami Files”，右上角放一个圆形玻璃按钮（✎ 编辑卡片）。卡片按下表从上到下排列（mobile 下单列，宽屏下半宽卡片两两并排）：

| 卡片 | 宽度 | 内容 |
|---|---|---|
| **存储英雄卡** | 整行 | 卡片头：图标 + “内部存储” + 状态胶囊 `● 健康`（剩余 < 10% 时变为 warning `● 空间不足`）；`display` 大数字 `86.2` + 单位 `GB 已用`；`label` 显示“共 128 GB · 剩余 41.8 GB”；右侧是 12 瓣形背景装饰和 **主按钮（圆形扫描图标）**，点击后变形为 9 瓣饼干形并旋转，开始“扫描 / 清理” |
| **分类占比** | 整行 | 卡片内两列子块（`block` 色，圆角 22）：大文件、重复文件、可清理垃圾等，每块显示 `title1` 数字 + `footnote` 单位 |
| **分类网格** | 整行 | 4 列：类型徽章 48 + `footnote` 名称 + `caption2` 数量 |
| **快捷开关** | 整行 / 半宽 | 开关卡片：“显示隐藏文件”“FTP 局域网共享”，图标底板圆形 ↔ 6 瓣饼干形 |
| **存储设备** | 半宽 | 设备名 + “42% 已用” + **波浪进度条** + `42 GB / 100 GB`；有 SD 卡或 USB 时每个设备一张 |
| **传输任务** | 半宽 | 最多 2 行 `inset` 子行：文件名 + 波浪进度 + 速度；点击打开任务面板 |
| **最近文件** | 整行 | 子行：字母头像或缩略图 + `rowTitle` 文件名 + `label` 路径；卡片头右侧显示数量胶囊和箭头 |

- **编辑模式**：卡片进入摇摆状态，可以拖拽排序、移除，或通过“替换卡片”面板更换；其他卡片压暗到 55%。
- 卡片头统一使用 `DashboardCardHeader`：图标 18 + 标题 + 可选的前置元素（例如状态胶囊）+ 行尾元素（操作按钮 / 箭头）。

### 9.2 文件浏览页
- 顶部：大标题为当前文件夹名，滚动后折叠；下方是面包屑（胶囊 Chip，可横向滚动，最后一级用 `primaryContainer`）。
- 右上角两个玻璃圆按钮：视图切换（列表 / 网格，M3E `ToggleButton` 带形状变形）、排序菜单。
- 列表：分组列表风格（`card` 色，圆角 26），按“文件夹 / 文件”分为两组；行高按 5.2 节计算。
- 网格：列数 = `floor(可用宽度 / 110)`，最少 3 列；每格是缩略图（1:1，圆角 16）+ 两行 `subheadline` 文件名（超长时省略中间部分，保留扩展名）。
- **多选**：长按进入。悬浮导航栏**变形**为 M3E `HorizontalFloatingToolbar`（玻璃胶囊），包含：复制 · 移动 · 分享 · 压缩 · 删除（destructive 色）。顶栏变成“已选 N 项”。
- 悬浮按钮：M3E `FloatingActionButtonMenu`（新建文件夹 / 新建文本 / 从相机导入）。
- 下拉刷新：使用 M3E `PullToRefreshBox`，指示器用 `LoadingIndicator`。

### 9.3 文件详情（底部面板）
初始停在 9/16 档位，可上拉到 0.9。内容依次为：72dp 缩略图或徽章（圆角 24）→ `title3` 文件名 → 一排 M3E `ButtonGroup`（打开 / 分享 / 收藏 / 更多）→ 分组信息列表（类型、大小、路径、时间、MD5；图片额外显示 EXIF，媒体额外显示时长、码率、分辨率）。

### 9.4 传输任务面板
每个任务一行：类型徽章 + 文件名 + 波浪进度条 + `label` 速度和剩余时间 + 暂停 / 取消。全部完成后显示一条 success 横幅。

### 9.5 外观设置（`ThemeView` 结构）
从上到下依次是：

1. **实时预览卡**：一个迷你首页缩略图，随下面的所有选项实时变化。
2. **主题模式**：自动 / 浅色 / 深色，每个选项是一张 `MiniScreen` 缩略图（“自动”选项显示左浅右深的分屏）。
3. **纯黑模式**：标准 / 纯黑，两张深色缩略图对比。
4. **主题色**：动态色 + 8 个预设色圆点 + 自定义；下方是 4 种配色风格选择。
5. **导航栏样式**：悬浮 / 停靠。
6. **标签页动画**：滑动 / 淡入淡出（缩略图定格在切换到一半时的画面）。
7. **液态玻璃**：无 / 标准 / 超高。
8. **列表图标**：彩色图标开关。
9. **字体**：显示 “Aa” 预览，点击后以容器变换方式打开字体列表。
10. **文字大小**：0.8–1.4 的滑块，带实时预览。

每一项都是一个“区块标题（线性图标 + 标签）+ 内容”，区块间距 16。选项卡片使用 `lg` 圆角，选中时加 `primary` 描边并显示勾选标记。

---

## 10. 无障碍与适配

- 对比度 ≥ 4.5:1（大字 ≥ 3:1）；徽章图标的颜色根据底板亮度自动选择黑或白。
- 字号 200% 时布局不溢出；卡片固定高度要乘以字号缩放系数。
- TalkBack：文件行朗读“名称，类型，大小，修改时间”；卡片用 `semantics(mergeDescendants = true)` 合并为一个可读单元。
- 边到边显示（`enableEdgeToEdge()`），用 `WindowInsets` 避开系统栏；兼容预测性返回手势。
- 平板、折叠屏：用 `NavigationSuiteScaffold` 和 `ListDetailPaneScaffold`（目录 + 文件 + 详情）。
- 键盘 / 鼠标：焦点环 2dp `primary` 色（如果元素本身是 primary 填充，焦点环改用 `onSurface`），焦点环与元素间隔 1dp；鼠标悬停叠加 0.04 不透明度。

---

## 11. Compose 工程映射

```
app/src/main/java/.../ui/
  theme/
    AppTheme.kt         // MaterialExpressiveTheme 封装 + CompositionLocal 提供扩展令牌
    ColorSeed.kt        // 动态色 / 种子色 / ColorStyle / 纯黑 → ColorScheme（MaterialKolor）
    SurfaceLevel.kt     // page/card/block/inset，LocalSurfaceLevel
    StatusColors.kt     // success / warning / destructive 及其容器色
    AppText.kt          // 第 3 节字阶 + toTypography() + DashboardText
    AppShapes.kt        // 连续曲率圆角令牌 + M3 Shapes 覆盖
    AppSpacing.kt       // 第 5 节令牌，ap()/mAp()
    AppShadows.kt       // e1 / e2 / mark
    AppMotion.kt        // 第 8.2 节场景弹簧
    FileTypeStyle.kt    // 扩展名 → 类别 → (底板色, 图标)
  components/
    DashboardCard.kt  DashboardCardHeader.kt  StatusPill.kt  FigureText.kt
    MorphButton.kt (Circle↔Cookie9)  ToggleTile.kt (Circle↔Cookie6)
    WavyMeter.kt  LetterAvatar.kt  FileTypeBadge.kt  FileRow.kt  FileGridCell.kt
    GlassSurface.kt  FloatingNavBar.kt  SnapSheet.kt  MiniScreen.kt  PreviewChoiceGroup.kt
```

**依赖（版本以实际最新为准）**：
- `androidx.compose.material3:material3`（包含 Expressive API 的版本，需加 `@OptIn(ExperimentalMaterial3ExpressiveApi::class)`）
- `androidx.graphics:graphics-shapes`（`MaterialShapes`、`Morph`）
- `com.materialkolor:material-kolor`（种子色取色）
- `com.kyant.capsule`（连续曲率圆角）/ `dev.chrisbanes.haze`（模糊）/ `com.kyant.backdrop`（液态玻璃，可选）
- `androidx.compose.material:material-icons-extended` 或 Material Symbols 可变字体
- Coil 3（缩略图）、Media3（播放）

**主题骨架**：
```kotlin
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppTheme(settings: ThemeSettings, content: @Composable () -> Unit) {
    val dark = settings.resolveDark()
    val scheme = rememberAppColorScheme(settings, dark)   // 第 2 节
    CompositionLocalProvider(
        LocalAppColors provides AppColors.from(scheme, dark),
        LocalAppSpacing provides AppSpacing.forWidth(),
        LocalGlassMode provides settings.liquidGlass,
    ) {
        MaterialExpressiveTheme(
            colorScheme = scheme,
            typography = AppText.toTypography(settings.fontFamily),
            shapes = AppShapes.material,
            motionScheme = MotionScheme.expressive(),
            content = content,
        )
    }
}
```

---

## 12. 不要做的事（Don't）

- ❌ 使用 M3 默认的直角或普通圆弧圆角卡片、`Card(elevation = …)` 的默认重阴影。
- ❌ 用传统圆形转圈当加载指示（改用 `LoadingIndicator`）。
- ❌ 在列表行、分组列表上加阴影或描边。
- ❌ 在内容层使用模糊或玻璃。
- ❌ 给效果类动画（颜色、透明度）加回弹。
- ❌ 同一屏幕上出现多个高饱和的大色块（彩色只给徽章、主按钮、选中态和进度）。
- ❌ 临时自创文件类型颜色或图标。
- ❌ 在顶栏使用 M3 默认的 `TopAppBar` 小标题样式作为一级页面标题（应使用大标题，滚动后折叠）。

---

## 13. 验收清单

- [ ] 浅色、深色、纯黑；动态色 + 3 个预设色；4 种配色风格：所有组合都截图检查过
- [ ] 代码里没有硬编码的颜色、尺寸、时长
- [ ] 卡片、块、列表分组、面板都用连续曲率圆角，嵌套圆角同心
- [ ] 便当卡片使用 `e1` 阴影；列表不带阴影
- [ ] 至少有一处 M3E 形状变形（主按钮或开关卡片）和一处波浪进度条
- [ ] 数字使用等宽数字，并按“大数字 + 灰色单位”排版
- [ ] 文件类型颜色和图标与第 6 节一致；缩略图有骨架屏，加载失败有回退
- [ ] 玻璃效果“无 / 标准 / 超高”三档都能正常工作；API < 31 降级正常
- [ ] 空间动画可以回弹、效果动画不回弹；关闭系统动画后不卡顿
- [ ] 字号 0.8 / 1.4 / 系统 200% 下布局都正常；触控目标 ≥ 48dp
- [ ] 空状态、加载、错误、无权限（所有文件访问权限）四种状态都有设计
- [ ] 平板 / 折叠屏使用侧边导航和双栏布局
- [ ] TalkBack 能完成浏览、多选、复制、删除这几个核心流程
