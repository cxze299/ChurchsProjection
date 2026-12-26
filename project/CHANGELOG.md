# 更新日志

## 未发布

### 2026-12-26

- 修复 macOS Apple Silicon (`macos-aarch64`) 打包阶段 `fetchBundledFfmpeg` 下载失败问题：
  - 将 `project/gradle/ffmpeg-builds.properties` 中的 `macos-aarch64` 镜像由已无法解析的 `www.osxexperts.net` 更新为上游稳定的 `martin-riedl.de` 固定版本镜像（FFmpeg 9.1，`1795207104_9.1/ffmpeg.zip` 及对应 SHA-256 校验值）。
  - 验证范围：已核对 `ffmpeg.zip` 响应 `HTTP/2 200` 与官方 `.sha256` 摘要一致，并在合入 `main` 后通过 GitHub Actions `Build Platforms` 工作流执行 `macos_arm64` DMG 打包验证。

- 修复 macOS（Apple Silicon / Intel）原生文件选择弹窗中视频及媒体文件变灰无法选中的问题：
  - `FileKitFileChooser` 在 macOS 上跳过向 `FileKit 0.17.0` 传递扩展名过滤列表（`toFileKitType` 返回无扩展名限制的 `FileKitType.File()`、`allowedExtensions` 返回 `null`），规避 `MacOSFilePicker.toNsStringArray` 调用 `NSArray arrayWithObjects:` 缺少 `nil` 结尾及已废弃 `setAllowedFileTypes:` 导致 `.mp4` 等合法文件变灰无法点击的缺陷；保存对话框仍保留默认扩展名并由 `FileChooser.save` 统一补全/规范化扩展名，Windows 平台过滤行为保持不变。
  - 验证范围：新增 `MacOsFileKitFilterTest` 回归测试（7 项），通过 GitHub Actions `Tests` 工作流（运行 `#51900177075`）完成 `:shared-ui` 编译、`:shared-ui:test` 全部单元测试及 `:shared-ui:jacocoTestCoverageVerification` 覆盖率门禁校验（`detekt` 作业因仓库基线中 `:bible-tab` 等既有问题提前中止，未运行到 `:shared-ui:detekt`；`workflow_dispatch` 无 `BASE_SHA`，未触发变更测试 3 连跑）；本机无 JDK 21，通过 GitHub Actions `Build Platforms` 工作流构建 `macos_arm64` 安装包，尚未在实体 Mac GUI 中打开新包实测。

- 所有开始播放的媒体自动推送到投影屏幕，且投影内容默认裁切铺满、各投影屏幕默认全屏铺满：
  - `MediaTabScope.togglePlayback` 不再限制于“独立窗口已打开且当前空闲”；点击媒体播放键或按空格开始播放时，无论投影窗口当前是否隐藏或正在显示其他内容，均自动确保投影输出目标可用（单屏无外接显示/DeckLink 时自动开启独立窗口）、切换到 `Presenting.MEDIA` 并显示投影窗口；已同源上屏后暂停再续播不重复记录历史。
  - `MainDesktopEffects` 监听 `mediaViewModel.isPlaying` / `mediaUrl`（`shouldAutoProjectPlayingMedia`），并在 `onCuePlaybackStarted` 与自动上屏路径复用 `ensureProjectionOutputTarget()`，统一覆盖右侧实时预览播放按钮、手机遥控器（`MediaRemoteWiring`）、日程线索及远端同步触发的媒体播放。
  - 视频与图片默认缩放改为 `OutputScaleMode.FILL` / `ContentScale.Crop`（`AppSettings`、`OutputProfile`、`PictureSettings`、`MediaPresenter`、`SharedVideoOutputDisplay`、`SoftwareVideoPlayer`、`PicturePresenter`），自动裁切溢出边缘铺满投影屏幕、消除黑边。
  - `PresenterWindows` 中各单屏投影输出（`ScreenOutputs` 与 `KeyOutputWindow`）默认使用 `WindowPlacement.Fullscreen` 无边框全屏铺满整块物理屏幕（多屏拼接输出保持合并矩形 `Floating` 铺跨）。
  - 验证范围：更新并新增 `MediaTabPlaybackTest`、`MediaTabKeysTest`、`MainDesktopBackgroundMediaTest`、`PresenterWindowsLayoutTest`、`OutputScaleModeTest`、`ProfileStylingMigrationTest` 与 `ProfileStylingResolutionTest`；通过 GitHub Actions CI 编译、修改文件零 Detekt 违规及受影响模块单元测试与覆盖率校验；本机无 JDK 21，尚未执行 `Build-Mac.sh` 与实体多屏 GUI 实测。

### 2026-12-25

- 修复视频播放出现重复声音以及独立投影窗口不显示视频的问题：
  - 媒体主解码器统一托管到 `MainDesktopEffects` 单实例（不再在 `MediaTab` 与 `MainDesktopEffects` 之间重复挂载/切换销毁），并透传 `audioOutputDeviceId`；消除切换标签页时因 120ms 淡出过渡与 `PlayerReleaseThread` 异步停止导致的双 VLC 实例并发重音、进度跳回 0:00 与共享帧清空问题。
  - 在 `SoftwareVideoPlayer`、`EmbeddedPlayback` 与 `EmbeddedVideoDecoder` 的 `playing` 及 `elementaryStreamSelected(AUDIO)` 回调中二次加固静音，防止首帧解码缓冲期声音泄露；`PreviewBus` 预览总线禁用嵌入视频音轨，避免与主输出双声；舞台监听区 `StageZoneContent` 改为直接复用 `SharedVideoOutputDisplay`，消除多余解码器。
  - 修复独立窗口不显示视频：单屏无外接显示/DeckLink 目标时，媒体页“上屏”自动启用独立投影窗口；当独立窗口已打开且当前空闲时，点击媒体播放键/空格自动将视频上屏；先播放视频再打开空闲投影/独立窗口时（`MainDesktopEffects` + `shouldPresentPlayingMediaOnOutputOpen`）也自动将正在播放的视频切到投影输出；`SceneVideoCache` 改用 `openSoftwareVlc()`（macOS 使用 `CallbackMediaPlayerComponent`）并为循环背景视频传入 `:no-audio`，修复 macOS 视频背景与画布视频在独立窗口无画面或串音的问题。
  - 验证范围：新增并更新 `MainDesktopBackgroundMediaTest`、`MediaTabPlaybackTest`、`SoftwarePlayerEventsTest`、`EmbeddedPlaybackTest`、`EmbeddedVideoDecoderTest`、`EmbeddedVideoDecoderFramesTest`、`SceneVideoCacheTest` 与 `StageMonitorScreenTest`；本机环境无 JDK 21，已通过 GitHub Actions CI 对全部受影响模块（`output-api`、`canvas-engine`、`presenter`、`live-output`、`media`、`media-engine` 及 `composeApp`）完成编译、修改文件零 Detekt 违规及单元测试校验；尚未执行本机 `Build-Mac.sh` 与实体多屏 GUI 实测。

### 2026-11-29

- Windows、Mac Intel 和 Mac M-Silicon 统一通过 `cxze299/ChurchsProjection` 的 GitHub Releases 检查更新。新安装默认启动时检查，旧版尚未检查过的关闭状态自动迁移。
- 深度修复二进制 `.pps`/`.ppt` 快速展示诗歌文稿（`会务投影图片版2.0/05 选本新版712首` 全部 714 份 `.pps`）及 `.pptx` 的逐字间距、悬挂标点与折行排版问题：
  - 新增 `HslfMetroTextLayout` 解析二进制 PowerPoint 形状内嵌的 `[MS-ODRAWXML]` `groupshape.metroBlob`（`0x03A9` / `drs/shapexml.xml`），恢复传统 `StyleTextPropAtom` 无法保存的逐字字符间距（`<a:rPr spc="..."/>`）、`wrap="none"` 不折行属性、`normAutofit` 缩放、制表位及 `hangingPunct` 悬挂标点设置，使歌词逐字精确对齐简谱音符并彻底消除超宽折行撞入乐谱行的问题。
  - 修复 `KernedParagraph` 保留 HSLF 段落末尾 `\r` 导致的 8pt 伪宽度与 `metroBlob` 偏移错位问题，同时保持空段落原有运行字号；补齐 `.pptx` 从 `pPr`、`lstStyle`、`txStyles`、`defaultTextStyle` 继承的悬挂标点（`hangingPunct="1"`）支持，修复《永远不渴》等满行中文诗歌在行尾标点处错误折行的问题。
  - 幻灯片缓存渲染版本号升级至 `14`，旧缓存将自动重新生成。
  - 验证范围：新增 `metroBlob` 逐字间距与 `lstStyle` 悬挂标点回归测试，通过 `PowerPointScoreAndDualTrackTest`（12 项）、`org.churchpresenter.presentationengine.pptx.*` 及 `:composeApp:compileKotlinJvm`；全量扫描 `05 选本新版712首` 714 份 `.pps`（2,666 页、10,320 个歌词段落）并目视核对多首 `.pps`/`.pptx`，通过 `Build-Mac.sh 1.0.16` 完成 Apple Silicon 本机 App 与 DMG 构建校验。

### 2026-11-28

- macOS 放映 PowerPoint 文稿时优先使用内置渲染，避免外部转换进程阻塞首屏。静态页内置渲染失败时可回退到外部 PDF 导出。原幻灯片缓存将重新生成。已通过 PowerPoint 双轨渲染、文稿格式及磁盘缓存测试。

- 优化 macOS 文稿/PDF 渲染清晰度与左右翻页快捷键体验：
  - 将演示文稿磁盘缓存 JPEG 压缩质量提升至 `0.95`，`SlideLoader` 渲染宽度保底不低于 `1920px`，PDF 渲染按 `cropBox` 计算比例，消除高密图文与简谱的模糊压缩伪影。
  - 优化文稿页左右方向键翻页：非搜索输入状态下由文稿页预览按键通道直接响应 `←`/`→`/`↑`/`↓`/`PageUp`/`PageDown` 翻页，并在快捷搜索选中或上屏后自动归还焦点，避免搜索框或子控件吞掉左右翻页快捷键。
  - 验证范围：通过 `PptxLineBreakingTest`、`PowerPointScoreAndDualTrackTest`、`SlideDiskCacheTest`、`:composeApp:compileKotlinJvm` 编译与 `PresentationTab` 英文环境 140 项交互测试，并运行 `Build-Mac.sh 1.0.14` 完成 Apple Silicon 本机 App/DMG 构建与校验。
- 全面修复 `会务投影图片版2.0` 全部 19 个目录（7,858 份 `.ppt`、`.pps`、`.pptx` 文稿）的字体与排版显示问题：
  - `PowerPointDeckSupport` 修复二进制 `.ppt`/`.pps` 中 16 字节 `OfficeArtClientAnchor`（`RectStruct`）被 Apache POI 误判为 Excel 单元格锚点的问题，恢复《选本附录二〇九首》整页曲谱图片、《选本新版七八〇首》作者栏及《圣徒诗歌歌词全集》标题与正文框的真实坐标与宽高。
  - `KernedParagraph` 修复段落内连续软换行（`<a:br/><a:br/>` 与 `\u000B\u000B`）被吞并的问题，支持 `wrap="none"` 不自动折行文本框，补齐母版页码 `SlideNumberMCAtom`（`0x0FD8`）替换，并将《圣徒诗歌》旧版造字编码 `U+E001` 自动映射为 `祢`（消除 `□` 缺字框）。
  - `SlideDrawFactory` 修复 `JianPu` 等超高下伸量乐谱字体将首行基线向上拉出文本框、撞入上一行歌词的问题。
  - `SlideFontRegistry` 自动发现并注册文稿库目录及父级 `Fonts/`、`使用说明/` 下的随附字体（含 `jianpu2.5.1.ttf`、`文鼎CS中黑`、`杨任东竹石体` 全字重、`MiSans` 等），补齐 `华文中宋`、`华文仿宋`、`华文新魏`、`方正黑体简体`、`FZDaHei-B02`、`FZZJ-HTZKJF` 及 OOXML 主题字体（`+mn-ea`/`+mj-ea`）回退；缓存渲染版本号升至 `12`。
  - 新增 16 字节大锚点、随库字体自动发现、连续软换行及 `wrap="none"` 回归测试，跨全部 19 个子目录抽样扫描与目视核对通过。
- 新增 `Build-Mac.sh` 本机构建入口。Apple Silicon 上使用当前源码构建 1.0.13 App 与 DMG，校验安装包并用包内引擎核对《至大医生》PPSX 的简谱渲染。
- 修复 macOS 的 PPT、PPS、PPSX 简谱投影。内置渲染直接使用文稿内嵌或本机已安装的简谱字体字形，避免 SimpMusic 音符被替换成希腊字母。PowerPoint 投影取消 Keynote 自动导出，静态文稿仍可使用 LibreOffice 无界面导出，已有 Mac PDF 和投影画面缓存会按新版本重新生成。
- 在 Apple Silicon Mac 上使用应用自带的 JVM，渲染截图对应的《至大医生》PPS、同曲图片版 PPT 和从同曲 PPTX 制作的 PPSX，各 7 页，并目视核对首页。另运行 53 项演示引擎相关测试，全部通过。

- 双轨修复 Windows 与 macOS 两端 `.ppsx`、`.pps`、`.ppt` 演示文稿中简谱乐谱与歌词渲染问题：
  - 新增 `PowerPointDocumentPdf` 高保真转换缓存管线：静态演示文稿（含 `.pps`、`.ppsx`、`.ppt`）在 Windows 优先调用本机 PowerPoint/WPS COM 或 LibreOffice，在 macOS 优先调用 LibreOffice 或 Keynote 导出缓存 PDF 并通过 `PDFBox` 精确渲染，页数不匹配或无外部套件时自动无感回退至内置引擎。
  - 深度修复内置 POI 渲染引擎：新增 `.odttf` GUID 混淆字体解码与文稿级内嵌子集字体隔离（避免多首诗歌同名子集字体互相覆盖）；补齐 `.ppt`/`.pps` 二进制字符间距与简谱符号框基线定位；支持 `normAutofit` 自动缩排字号与行距、真实水平制表位（`\t`）对齐、乐谱符号字体 PUA（`0xF000–0xF0FF`）字形探测、公式拍号组合形状回退及 WMF/EMF GB18030 中文乱码字体名恢复；缓存渲染版本号升至 `9`。
  - 通过 `PowerPointScoreAndDualTrackTest`、`EmbeddedFontTest`、`PptxEquationFallbackTest`、`PptxLineBreakingTest`、`PresentationLoaderFormatTest` 及 `:composeApp:compileKotlinJvm` 编译验证。

### 2026-11-27

- 修复 Windows PowerPoint 简谱投影。使用文稿自带的公式兼容图片恢复母版拍号，按简谱符号框定位连线和延长记号。用《离弃宝座，撇下王冕》的 PPTX 样例核对实际渲染，并运行 15 项相关测试。
- PowerPoint 对缺失字形逐段使用可用字体。Mac 上放映前完成字体索引，识别 Office、WPS 和系统下载字体，兼容简繁中文字体名和 macOS 的 `.dfont` 字体容器。
- 演示文稿搜索支持格式前缀、简繁体歌名以及编号与歌名的组合，例如 `pps 奇异恩典`、`002 奇异`。诗歌页按完整配置目录刷新歌库，支持拼音首字母和带前导零的歌号，跳过 macOS 元数据文件。
- Mac 更新器识别 `M-Silicon` 和 `Intel` 安装包。投影窗口支持 `⌃⌘F` 切换全屏，常用菜单、撤销与重做默认使用 `Command`。
- 为 Mac 安装包添加外置磁盘、网络卷、用户目录和麦克风的权限用途描述。支持 Finder 启动时发现用户安装的 VLC 和 Homebrew 安装的 LibreOffice。
- DeckLink 原生构建脚本生成并检查 ARM64 和 Intel 通用库。
- 在 Windows 上完成应用编译和 228 项相关测试，验证字体回退、诗歌目录切换、扩展名检索、快捷键和安装包选择。检查 macOS 权限配置的 XML 格式和字段。
- PowerPoint 投影读取 `.pps` 和 `.ppsx` 的内嵌字体，包括压缩简谱字体。macOS 上可使用系统、用户及 PowerPoint 自带的字体，常见中文字体缺失时优先选择同类字体。已有演示文稿缓存会重新渲染。
- 诗歌搜索覆盖全部已配置的演示文稿目录。默认歌本优先排序，可输入 `002.pps`、`qyed ppsx` 或 `.pdf` 按格式查找。扫描支持通过符号链接配置的挂载目录，跳过 macOS 生成的伴随文件，并提示无法读取的位置。
- macOS 上可使用安装在用户“应用程序”目录里的 LibreOffice 投影 Word 文档。
- 在 Windows 上运行 59 项字体、简谱排版、目录扫描和演示文稿交互测试，零失败。用《离弃宝座，撇下王冕》PPSX 核对内嵌简谱字体和实际渲染画面。
- PowerPoint 投影保留原文稿的字符间距，改善简谱中歌词与音符的横向排版。
- 经文搜索和高亮兼容汉字间的普通空格与全角空格。搜索预备可匹配预 备，译本文件与经文原文保持不变。
- 经文历史记录新增“复制引用”，选中条目后可复制书名、章节和节号范围。标题栏增加引用样式按钮，可选择无括号、〖〗、「」或 []，并记住选择。
- 修复经文样式设置应用后投影画面仍使用旧样式的问题。预览读取投影配置，应用后更新投影屏幕使用的经文样式。
- 全面重构 ust-project/ 原生 Rust 桌面界面，1:1 对齐原版 ChurchPresenter Material 3 视觉体系与多标签功能布局：新增 8 套原版配色主题（Dark / Light / Studio / Midnight / Forest / Ocean / Warm / Slate）、圆角卡片与凹陷搜索栏组件库；完整还原 6 个核心标签页（圣经三栏卡片+历史记录卡片、诗歌表格+金色徽标歌词段落卡片、文稿 16:9 幻灯片缩略图网格、图片 16:9 缩略图网格、布告+倒计时器+九宫格位置选择器、卡片式设置与多目录管理）以及带彩色徽标卡片的程序单和带红框实时预览的右侧工具栏。通过 cargo test --workspace 共 62 项测试（含全标签无头渲染测试）与 cargo clippy 零警告检查，单文件 Release 产物 ChurchPresenter.exe 大小仅 10.01 MB。
- 在仓库独立目录 `rust-project/` 下使用纯原生 Rust（`eframe` / `egui` Workspace，包含 `cp-core`、`cp-bible`、`cp-library`、`cp-app` 四个 crate）完整重写 ChurchPresenter 核心主力桌面软件，与原 Kotlin 工程 `project/` 并存：涵盖 `.spb` 圣经解析、66 卷拼音首字母与多书卷连续速投、段选紧凑引用与连续上屏自动去重、多音字诗歌检索与优先格式排序、`.pptx`/`.pdf`/`.docx`/`.song` 解析渲染、9 类多目录配置与快捷键录制、左右边栏统一尺寸（`36.dp` 分隔条、`32.dp × 40.dp` 按钮、`24.dp` 箭头）及带右键菜单与 `F11`/`B`/`T`/`Esc` 快捷键的双窗口投影系统。通过 `cargo test --workspace` 共 58 项测试与 `cargo clippy` 零警告检查，生成单文件原生可执行程序 `D:\churchpre\rust-project\target\release\ChurchPresenter.exe`（体积仅 `9.67 MB`，较原 Kotlin+JRE 解压目录 `638.58 MB` 缩减 98.5%）。
- 经文投影样式设置增加字号和间距滑块。设置区内容超出窗口时显示滚动条。修改可在窗口内实时预览，点击“应用”后保存并更新投影，点击“取消”则放弃修改。

### 2026-11-26

- 将本会话的功能需求、用户选择、执行约束、构建发布流程、历史验证及既有优化记录同步至两份 `agentswork.md`，并在 README、AGENTS.md、CLAUDE.md 中补充 Codex 与 Antigravity 的共同维护入口。
- 统一左右边栏在收起与展开状态下的分隔条及按钮尺寸：分隔条宽度统一为 `36.dp`、切换按钮统一为 `32.dp × 40.dp`（使用 `secondaryContainer` 底色）、箭头图标统一为 `24.dp`，并同步更新面板宽度上限预留空间计算。通过 `MainDesktopPanelsUiTest` 与 `PanelResizeHandleTest` 共 16 项界面与拖拽测试验证。
- 缩减 Windows 与 macOS 安装包体积并加速三平台手动构建流程：移除未使用的 OpenJFX 依赖与启动预热；新增打包期 JAR 裁剪任务 `shrinkPackagedJars`（按字节码常量池闭包精简 `material-icons-extended-desktop`，并剥离 `sqlite-jdbc` 与 `junixsocket-native-common` 中非当前目标平台的原生库）；排除未使用的 Netty QUIC/HTTP3 原生库；按需配置 JDK 21 运行时模块（包含 `java.se`、`jdk.management`、`jdk.httpserver` 等运行时模块，剔除编译器与调试工具模块）；对内置背景图库进行视觉无损 JPEG 优化（保留截图测试基线图片不变）；macOS 端对 `libomt.dylib` 执行 `lipo -thin` 单架构裁剪，并新增单遍 `ULFO` (LZFSE) 压缩任务 `packageFastDmg` 消除双重 DMG 压缩耗时；`build_all.py` 先行完成本机 Windows 构建再通过 8 线程并发幂等重试上传变更文件与 Windows MSI 草稿并手动触发云端双 Mac 构建；将 `nightly`、`render-benchmark`、`omt-linux`、`monkey`、`mutation-test`、`soak` 工作流统一改为仅手动 `workflow_dispatch` 触发。通过 19 项构建脚本测试与 35 项背景资源库测试验证。
- 经文引用使用紧凑范围格式：连续段选按起止节号显示，书卷文本中缺少中间节号时保持完整范围；非连续选节合并相邻区间，历史记录采用与投影一致的引用。
- 主界面每次启动时收起程序单和投影预览边栏，展开箭头及点击区域加大，并使用醒目的按钮底色。
- 主窗口以居中的普通窗口启动，根据屏幕可用区域自适应尺寸，避开任务栏和系统菜单区域；小屏幕上的窗口及最小尺寸均限制在可用范围内。
- 通过 256 项相关测试及应用编译，覆盖缺号段选引用、非连续选节、边栏展开与缩放、启动默认状态及不同屏幕区域的窗口边界计算；核对收起状态下展开按钮的实际渲染截图。
- 连续投影在新增或修改经文后自动滚动到最新内容；保留手动向上滚动查看已投影经文的操作。
- 在“连续上屏”旁增加“样式设置”按钮，可按译本调整字体、正文字号、引用字号、文字颜色及粗体等效果，并设置连续经文的行距和段间距；修改实时应用并随软件设置保存。
- 通过 67 项相关测试及应用编译，覆盖新增内容自动跟随、手动回看、样式设置入口、字号与间距实时更新、译本独立修改及设置保存；核对中文设置窗口的实际渲染截图。

### 2026-11-25

- 连续上屏支持在快速输入框中连续填写多本书卷的经文，书卷之间可直接连接或用空格分隔；实时显示各段引用，停顿后统一上屏，修改输入时更新对应内容，倒序节号自动转换为升序，不设置段数上限。
- 连续经文按输入顺序从上向下排列，沿用各译本的字体、字号、颜色及引用样式；内容超出投影区域时显示右侧滚动条，可滚动查看全部经文及引用。
- 通过 66 项相关测试及应用编译，覆盖两种输入格式、128 段经文解析与读取、输入修改及清除、鼠标段选、多译本顺序、样式保持和滚动；核对投影顶部与底部的实际渲染截图。
- Release 说明统一使用中文：后续发布从版本间新增的中文 changelog 提取更新项，保留源码对比链接；下载提示、Mac 芯片说明及本地 Windows 发布草稿说明改为中文。通过 18 项脚本测试，并验证 v1.0.2 至 v1.0.3 的实际中文更新提取。
- 构建脚本显示开始时间、结束时间及总耗时（时:分:秒），失败或手动中断后仍显示计时；使用 NoWait 时明确说明不包含后续云端打包耗时。通过 15 项构建脚本测试，未启动安装包构建。
- 修复右侧投影预览空白：独立投影窗口在没有副屏时也显示实时预览；选择主屏或指定显示器后，预览使用实际投影目标与输出配置，切换目标时同步更新，避免额外生成开发模拟窗口预览。
- 通过 79 项预览回归测试及应用编译，覆盖正式版独立窗口、输出开启与关闭、经文和诗歌实时更新、指定显示器及原有布局和合并预览；核对实际预览渲染截图。未进行实际多屏硬件验证。

### 2026-11-24

- 优化投影侧栏按钮：图标与文字合并为整块可点击的紧凑描边按钮，常用动作在宽侧栏两列等宽、窄侧栏单列排列，清除图层默认占底部整行；移除重复悬停文字，保留辅助功能名称，菜单按钮增加下拉标识，清除与恢复状态使用统一选中样式。
- 本次布局调整通过 17 项交互与布局回归测试，并核对 160、280 宽度下的中文实际渲染截图；覆盖整块文字点击、无重复悬停文字、菜单操作、文字恢复及配置集操作。
- 修复目录迁移后旧 Kotlin 编译缓存导致 QAPresenter、QAQRCodePresenter 无法导入的问题：为 JVM 编译任务增加可跨机器复用的相对源码布局标识，布局变化时重建编译结果；继续保留增量编译和构建缓存。
- 已复现导入失败并验证局部干净重编可恢复；修复后默认配置下 live-output、profiles 和整个应用编译通过，重复编译 7 秒完成，presenter、两个报错模块及应用编译任务均命中 UP-TO-DATE。
- 按界面标注新增“清除经文”按钮，清空连续上屏累计内容和段选起点，并清除正在投影或预览的经文；保留连续上屏开关和其他演示内容。投影侧栏的五个按钮增加简短文字说明，清除文字后说明同步变为“恢复文字”。
- 本次界面修改通过经文动作与输出动作共 41 项回归测试及相关编译验证；验证时重建本地资源缓存并使用一次非增量编译，日常构建配置保持不变。
- 加速后续 Mac 构建：CMD 改为复用 codex/build-release 固定分支，解决每次新建时间戳分支造成 Gradle 缓存无法跨构建复用的问题；保留源码树校验、手动调度及自动合并，分支仅快进更新，并阻止已有打包任务运行时复用分支。
- 本次缓存优化通过 12 项构建脚本测试，覆盖固定分支创建、复用、禁止强制更新、运行中任务拦截及原有发布流程；新的完整打包耗时尚未实测，首次固定分支构建仍需生成缓存。
- 修复 Mac 安装包已构建成功但发布失败的问题：生成发布说明时排除草稿及预发布版本，避免引用草稿中尚不存在的标签，并将说明截止点明确设为当前构建提交。
- 后续发布改用 1.0 系列，从 1.0.0 开始，按已有发布标签递增补丁号；本地 CMD、Actions、应用版本和 Windows MSIX 使用统一版本，Apple Silicon 安装包及发布说明中的 MSilicon 改为 M-Silicon。
- 验证版本生成与构建脚本共 9 项测试、平台工作流配置及版本步骤语法；实际检查安装包版本的默认值 1.0.0、显式值 1.0.7 和两段版本 1.0 的规范化均通过，未启动安装包构建。
- 将仓库根目录 README 全文翻译为中文，涵盖入门、构建、测试、模块说明和开源许可；保留技术名称、命令、路径及链接，并明确命令在 project/ 内执行。
- 将 README 移回仓库根目录，修正文档、源码及标志图片的相对路径，移除 .github 中的重复首页；工程及构建入口继续保留在 project/。
- 按用户选择将完整工程及剩余根目录文件统一迁入 project/；仓库根目录保留 Git 数据、GitHub 自动化和 Git 钩子。手动构建入口改为 project/Build-All.cmd，应用输出随工程迁移，更新 CI、模块识别、源码快照、文档与忽略路径。
- 验证迁移后 7,103 个原有项目文件完整，应用编译、架构检查、27 项 CI/构建脚本测试、工作流与 Shell 语法检查通过，104 处原有有效文档链接检查通过；未启动安装包构建。
- 分类根目录文件：开发规范、产品说明、接口文档、平台说明与第三方声明迁入 docs 对应目录，辅助脚本迁入 scripts；同步文档链接、CI 和构建输入，保留根目录手动构建入口、许可证、更新日志及 Gradle 配置。
- 本次目录整理验证：受版本管理文件完整、122 处相对文档链接无新增失效，脚本及工作流语法检查通过，构建与 CI 脚本 26 项测试、接口文档契约测试通过；未执行安装包构建。

- 按现有架构将 63 个源码模块迁入 modules/core、engines、features、output、integrations，平台文件归入 platform，独立辅助工具归入 tools；保留 Gradle 模块名及 composeApp 固定软件入口。
- 新增模块物理路径清单，同步构建、CI、截图、覆盖率、图标生成与架构检查路径，并更新目录索引；仅整理目录，不改变业务功能。

- Build-All.cmd 默认在本机构建 Windows 程序及 MSI，并显式手动调度 macOS MSilicon、Intel 的 Actions 打包；源码推送不触发打包，各平台固定使用同一源码和版本号。
- 自动合并不再等待打包结果；Windows MSI 先上传 Release 草稿，Mac 打包成功后加入并正式发布，构建状态与分支合并独立。

- 停止推送构建分支时自动运行三平台 Actions 打包任务，保留手动入口；本地 CMD 构建方式按平台环境配置。

- 解决构建分支与 main 的换行符及重复修改合并冲突，保留最新目录分类、自动合并规则、正式图标与文档内容。

- 整理项目目录：打包文档移入 docs/packaging，历史规范移入 docs/archive/legacy；标志探索稿、个人笔记及历史临时软件保留到忽略的 .local 目录，并从 Git 树移除无关草稿和笔记。
- 新增 docs/architecture/DIRECTORY_LAYOUT.md 分类索引；修正 scripts 被整体忽略的问题，补充本地归档、临时软件、Python 缓存和临时文件忽略规则，保留正式源码、图标、许可证及构建所需资源。

- 正式采用 05“见证之窗”标志：蓝灰底配米白标志，统一 Windows ICO、macOS ICNS、Linux PNG、窗口多尺寸图标与应用内矢量图标；README 增加项目标志，并提供仓库分享预览图。

- 新增十套教会投影标志方向（映光、启卷、光门、共聚、见证之窗、道之印、双幕、破晓、信舟、合一），附编号总览、单色与配色 SVG、小尺寸和桌面图标示意；仅新增设计稿，未替换应用图标。

- 针对教会投影用途补充恩典光幕、十架传光两套标志概念及单色、小尺寸、配色预览；仅新增设计稿，未替换软件图标。

- 新增十字光窗、恩光、道与十架三套十字架标志概念，附温润配色、单色和 64/32/16 像素比较，仅保存设计稿，尚未替换应用图标。

- 按“现代简洁、温润雅致”方向新增隙光、同心、启晨三套标志概念，附低饱和配色、单色、小尺寸及桌面图标示意；设计稿尚未应用到软件。

- 标志设计增加“话语之灯、城与光、生长的道”三套圣经意象概念及 64/32/16 像素预览；仅新增设计稿，尚未替换软件图标。

- 新增 ChurchsProjection 标志黑白设计概念（光页、投影 C、共光）与小尺寸预览，位于 docs/branding/logo-concepts；尚未替换软件图标，待选定设计方向。

- 修复自动合并流程的仓库 PR 创建权限；构建成功后自动合并到 main，合并绑定已验证的提交。构建快照分支直接创建于最终提交，避免同一次构建重复触发两套任务。

- 补齐中文界面缺少的 412 条资源文案，汉化连续上屏、投影菜单等英文回退项及部分中英混合提示；保留产品名称、文件格式和实际键名，校验参数占位符一致。
- 本次段选去重与汉化通过经文模块编译；中文资源缺项、重复键、参数占位符校验通过，尚未进行安装包及实际投影回归。

- 连续上屏时，段选自动移除同一译本、书卷及章节中被该段包含的已有单节，避免首节重复显示，保留其他经文。

- 圣经模块新增连续上屏开关：开启后主动上屏的不同书卷经文累积显示于同一画面，每段附带出处；浏览不追加，关闭后恢复替换，再次开启开始新一组。
- 连续上屏功能验证：经文模块编译通过，尚未构建安装包及进行实际跨书卷投影验证。

- 完整 Tests（依赖、静态检查及模块测试）和 Screenshots 改为手动触发；自动合并等待同一提交现有的三平台构建发布结果，不再重复启动完整测试。

- macOS 安装包名称改用 MACOS-MSilicon 和 MACOS-Intel，更新说明和软件自动更新识别同步适配，兼容旧 arm64 包名。

- 修复 Esc 隐藏投影后无法再次上屏；隐藏状态统一由主控管理，屏幕选择菜单标记当前目标。
- 投影恢复验证：Windows 固定入口构建通过，已实测两块屏幕及独立窗口的显示、Esc 隐藏和恢复流程。

- 修复连续经文段选点击上屏后被选区监听覆盖为单节的问题：手动上屏保留完整多节选区，适用于上屏按钮、回车及双击上屏。
- 本项验证范围：段选发布与选区监听调用链检查、`:bible-tab:compileKotlin` 编译通过；尚未完成实际投影回归。

- 修复直接选择投屏屏幕仍被旧禁用屏幕或合并输出配置拦截的问题。

- 点击预览区显示器按钮可选择指定屏幕或独立投影窗口。

- 经文候选、诗歌速放输入框、放映选项及快捷键设置采用软件现有主题控件。

- 一键构建在三个平台全部成功后自动发布正式 GitHub Release，标签指向实际构建源码；失败或取消时不发布。
- 构建快照沿最近构建递增提交历史，避免重复使用相同的提交计数版本号。

### 2026-11-23

- 拼音模糊候选仅剩一个时自动选中书卷，保留缩写输入并支持继续输入章、节范围。
- 经文快速输入支持从两个拼音首字母开始显示书卷候选，按精确、前缀、顺序缺字匹配排序，点击候选可继续输入章、节。
- 修复缩写范围速投上屏后被单节预览覆盖的问题，完整保留输入范围（如 mtfy 3 3 8）。
- 选中即上屏保留经文区间：第一次单击投一节，第二次单击投包含两端的片段，第三次开始新选择。
- 经文速投输入实时显示完整书卷、章和节范围，无需回车，保留原输入便于继续编辑。
- 新增本机一键构建脚本，统一发起 Windows、macOS arm64 和 macOS x64 构建。
- 设置中新增快捷键编辑入口，可为已有功能录制、替换和清除快捷键。
- 更新检查改为定制仓库，默认关闭自动检查，停止接收原项目发行更新。
- 新增“选中经文或演示文稿资源时直接上屏”开关，默认关闭。

### 2026-11-15

- 全部九类存储部分支持添加、移除额外目录与切换默认目录，兼容旧版单目录设置。
- 演示文稿可合并扫描多个目录，歌曲可合并读取多个资源目录，圣经模块可从多个目录选择和加载。
- 程序单、日历、布告及字幕条使用选定的默认目录读写。

- 投屏目标、默认格式和默认歌本横向移至顶部资源栏，窄窗口自动换行。
- 文件与目录选择合并为“选择资源”菜单，移除单独的手动刷新按钮，选择文件或目录后立即刷新资源列表。
- 切换资源目录时清除旧歌本筛选，避免新目录中的资源被旧筛选条件隐藏。

- 修复应用启动后自动全屏投影，默认启动时隐藏投影窗口。
- 将旧版配置迁移为启动隐藏，保留已选择的投屏目标，上屏时再显示。

### 2026-11-14

#### 诗歌检索与速放

- 修正搜索结果点击自动上屏，点击资源只加载预览，显式点击投屏或提交搜索才上屏。
- 顶部投屏图标直接投影当前预览，选择目标屏幕仅更新目标配置。

- 支持按歌名、文件名前置编号实时检索诗歌。
- 新增中文歌名拼音首字母搜索，支持大小写、空格、简繁体和多音字，例如 `qyed` 匹配“奇异恩典”。
- 搜索结果右侧增加可拖动滚动条，切换关键词、默认歌本或格式时回到结果顶部。
- 默认诗歌本按演示文稿目录的一级子文件夹选择，列表显示该歌本及其子目录中的匹配资源。
- 支持保存优先放映格式，包括 PPT/PPTX、PDF 和 Word，同名资源优先使用选定格式。
- 点击“投屏”加载并放映排序第一的匹配项，也可点击结果直接放映指定诗歌。
- 支持选择独立投影窗口或显示器，顶部投屏图标可打开目标屏幕菜单并投影当前演示文稿。
- 按界面反馈突出筛选按钮、投屏按钮和搜索结果，补充中文操作标签。

#### 文档资源

- 自动递归发现演示文稿配置目录中的 PDF、PowerPoint、Word 等文档，每 30 秒刷新。
- 提供目录选择和手动刷新操作，过滤 Office 临时文件与依赖、编译目录。
- Word 文档通过本机 Office 渲染器转换为 PDF 后放映，需要安装 Word、WPS 或 LibreOffice。

#### 经文投影

- 支持 66 卷书名拼音首字母速投，输入 `csj 1 12 16` 后按回车可投影创世记 1 章 12–16 节。
- 经文选择支持第一次点击选中单节，第二次点击选中两节之间的区间，下一次点击开始新选择。
- 支持反向区间选择，并校验速投经节范围。

#### 放映窗口与构建

- 投影窗口支持方向键、PageUp／PageDown、空格翻页，F11 切换全屏，B 临时黑屏，T 切换置顶，Esc 隐藏当前窗口。
- 移除搜索框旁的重复投屏按钮，上屏操作统一使用顶部按钮或搜索框回车。
- 顶部操作按钮增加可见文字说明，主界面显示器按钮按已连接屏幕和独立窗口轮转输出目标。

- 为每个应用投影窗口添加右键菜单，支持全屏、窗口模式、置顶和隐藏投影。

- 增加可移动、可缩放的独立投影窗口，单屏可投影经文、演示文稿和媒体资料。
- 所有本地功能持续合入同一套源码，并统一更新固定软件入口。
- 补齐 Git 提交历史，使本地构建版本号与源码提交计数一致。

本日志记录本地定制功能，发布状态与验证结果以实际构建为准。

## 2026-11-27 Rust 歌词解析

Codex 在 `project/modules/core/song-chords/rust` 添加了多语言段落标题识别与 SPS 文本歌词解析。Windows 上的两项 Rust 单元测试通过。桌面应用仍使用 Kotlin 实现。
