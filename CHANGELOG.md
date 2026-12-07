# Changelog

**简体中文** · [English](CHANGELOG.en.md) · [日本語](CHANGELOG.ja.md)

版本号按语义化：修 bug 只升 PATCH，加功能升 MINOR，破坏兼容才升 MAJOR。
`versionCode` 简单 +1（当前 0.32.1 = 42），不套 `主*10000+次*100+修订` 那套。

## [0.32.1] - 2026-12-07

0.32.0 的指南是「读一遍」的，这一版把它改成「带着做」：**每章拆成一步一步，屏幕上永远只有当前这一步，
一条动作指令加一条「做完会看到什么」，按掉「做完了，下一步」才翻页。**

### 变更

- 指南正文从段落改成步骤：九章共 42 步。每步一张卡，写清「现在按哪里」和「做完应该看到什么」——
  后者让用户自己判断这一步成没成，而不是点完按钮也不知道对不对。
- 已完成步骤折成一行一行的对勾留在上方，滚下去不会忘记自己做到哪。
- 每章最后一步的按钮变成「这一节学完了」，给出收尾提示 + 直达按钮 + 「重看这一节」。
- 首次询问的文案改成第一人称的承诺：「我一步一步带你做」，而不是「跟着九节走一遍」。
- 步骤文案放在三语 `string-array`，一条 item 用 `§` 分「动作 / 提示」，缺哪一半都只影响那一步，不会错位；
  解析与步进在 `GuideSteps`（纯 JVM）。

### 测试

新增 `GuideStepsTest` 9 例（解析两半、无分隔符、末尾分隔符、提示里再出现分隔符、越界钳制、空章保护、
最后一步不回绕、百分比），全量 **97 例** 通过。

## [0.32.0] - 2026-12-07

第一次打开应用的人，不用再自己猜菜单了：**多了一份九节的操作指南，从「打一句话」一路讲到「把声库借给电脑」**，
可以顺着看，也可以直接跳到任意一节。首次启动问一次要不要看，选跳过就不再打扰，指南永远能从菜单和设置页叫回来。

### 新增

- **应用内操作指南**（`GuideActivity`）：目录与正文同一页。首次进来是目录，点哪节进哪节；
  「上一节/下一节」只在这一节序列里走，走到最后一节是「完成」，不强制从头。
- **九节内容**：一句话出声、卡片与连续播放、声库（内置/下载/导入自己的）、单句合成与三个参数、
  唱歌与钢琴帘、三种工程文件、系统朗读、本地 API、设置与许可。每节按「先能出声、再能换声、最后借给别人」排。
- **每节末尾的直达按钮**：讲完声库就给「打开声库管理」，讲完唱歌就给「打开唱歌页」——看完不必自己翻菜单。
- **首次启动询问**：`ChatActivity` 在引擎热启动之后弹一次，选「从第 1 节开始」直接进正文，选「跳过」记下标记不再问。
- **两个常驻入口**：对话页溢出菜单的「操作指南」（打开目录），设置页新增一张「操作指南」卡。跳过的人不会找不到它。

### 变更

- 「问过一次」和「看完了」分开记（`UiPrefs.guideAsked`）：弹窗只出现一次，指南本身永远可重开。
- 章节下标统一过 `GuideCatalog.clamp`：旋转屏幕时 Bundle 里带回的旧下标、或从外部传进来的 `-1`，
  都不会把页面顶到越界；目录用 `-1` 单独表示，不掺进章节序列。
- 文案全部走三语 `strings.xml` 的 `guide_` 系列（每章一个 `string-array`，`# ` 开头的项渲染成小标题），
  `GuideActivity` 只负责排版，不加硬编码中文。

### 测试

`GuideCatalogTest` 8 例（章节数量与唯一性、首尾章节、合法下标、越界钳制、上一节/下一节的端点、
过期下标不会逃出范围），全量 **88 例** 通过。

## [0.31.0] - 2026-12-07

自己的声库终于装得进来了：**声库页多了一个「导入声库…」，选一个 `.vvm` 就能用；
在文件管理器里点 `.vvm` 也会直接进本 App 并开始导入。**

### 新增

- **导入本地 `.vvm`**：系统文件选择器（SAF）选文件 → 拷进 `filesDir/voicevox/models/` → 解析校验 →
  热加载进正在跑的引擎，不用重启。导入的角色立刻出现在朗读页、唱歌页与系统 TTS 的声库列表里。
- **系统级文件关联**：`AndroidManifest` 为 `.vvm` 注册了独立的 VIEW 过滤器（带/不带 MIME 各一条），
  文件管理器、下载通知、聊天 App 的「用其他应用打开」都能把文件送进来，落到声库页自动开始导入。
  桌面仍只有一个图标，工程那几条过滤器不受影响。
- **「我的声库」分组**：不在官方目录里的 `.vvm`（自己导入的、从 GitHub 页装的）单独成组，
  带数量标题，可单独删除，统计里也算体积。

### 变更

- 导入走的是与下载同一套安全边界：先写 `.part` 再改名（中途被杀不会留下半个文件）、
  落盘前用 CORE 的 `VoiceModelFile` 真解析一次（随手选的 zip / 图片在这里就被挡回去，
  不会等到下次启动把角色表带崩）、按 model id 去重。
- 名字先规范化再落盘：provider 的 `DISPLAY_NAME` 可能带整条路径、可能没有后缀、可能有非法字符，
  统一取末段、清洗字符、补 `.vvm`（主体最长 64 字符，后缀一定保留）。
- 与内置包（`0.vvm` 等）同名一律拒绝：覆盖会让引擎里已加载的 model id 和内置 `s0.vvm` 撞车。
- 引擎新增 `isModelLoaded(UUID)`：同一个声库换个文件名再导一次会在这里被拦下，
  报「已经装过了，声库不支持热替换」，而不是抛一句 native 异常。

### 测试

`VoicebankNamingTest` 8 例（普通名、大写后缀、带路径/带卷标的 DISPLAY_NAME、无后缀、空名兜底、
非法与控制字符、超长截断、保留名大小写不敏感），全量 **80 例** 通过。

## [0.30.1] - 2026-12-06

重新打包 0.30.0：功能一行没改，只是把版本号往前挪一格，好让站点的「更新」列表里有一条带说明的记录
（上一次是走资源 API 发出去的，版本建出来了，更新说明没能落到站点上）。从 0.30.0 升级无任何变化感。

`versionCode` 39。

## [0.30.0] - 2026-12-06

让系统知道这个 App 能开这些文件：**文件管理器里点 `.vvproj` / `.ustx` / `.vvmproj` 直接进来，
打开的是对的页面。**

### 新增

- **系统级文件关联（VIEW）**：新增透明路由页 `OpenWithActivity`，在清单里注册
  `.vvproj` / `.vvmproj` / `.ustx` / `.ust` 四种后缀。文件管理器、下载通知、聊天软件里点「用其他应用打开」，
  都能看到 VOICEVOX Mobile，界面上仍只有一个图标。带上 `content://` 和 `file://` 两种 scheme，
  有 MIME 与无 MIME 各一条过滤器（部分 provider 不报类型，Intent type 为 null 时只有不带 mimeType 的才命中）。
- **路由按内容判，不按扩展名**：`.vvproj` 一个扩展名装说话和唱歌两种工程，照扩展名只能猜「唱歌」，
  于是打开说话工程的用户会看到一个空钢琴帘。路由页读文件头（上限 16 MB）交给 `ProjectBinder.detect`，
  说话工程进说话页、唱歌工程（含 `.ustx` / `.ust` / `.vvmproj`）进唱歌页；内容判不出来（被截断、被改坏）
  才退回扩展名，至少把文件送到对的页面，由页面自己报解析失败。
- **不抢跑**：路由页只判类型，**不解析工程**。解析仍由目标页在引擎/歌手就绪后做（就是 0.29.0 那套
  `EXTRA_IMPORT_URI`），否则 styleId 会落回默认声、歌唱轨会整轨没歌手，导出就是静音。

### 变更

- `ProjectBinder` 把后缀表公开成 `EXTENSIONS` / `isSupportedName()` / `guessByName()`，清单里的
  `pathPattern` 与代码共用同一份后缀，免得日后各写一份走散。
- 没有注册 `ACTION_SEND` 过滤器：SEND 的 data 是空的（URI 在 `EXTRA_STREAM` 里），`pathPattern` 无 scheme
  可用、等于失效，写上去只会让本 App 出现在分享面板的每一项里。路由页仍然能处理 SEND，只是不从分享面板入口。

### 测试

- `ProjectBinderTest` 补 2 例（后缀白名单与清单过滤器一致、内容截断时退回扩展名），全量 **72 例**通过。

## [0.29.0] - 2026-12-06

把三种工程格式串起来：**一个入口全认，`.vvproj` 自己说清是说话还是唱歌，`.vvmproj` 记住它丢出去的外壳。**

### 新增

- **统一打开入口（"打开文件…（自动识别）"）**：`.ustx` / `.ust` / `.vvproj` / `.vvmproj` 都从这一个菜单进。
  判定只看**内容**（扩展名只在内容判不出来时兜底），因为扩展名可以随便改、而 `.vvproj` 一个扩展名装两种工程。
- **`.vvproj` 自动判断说话 / 唱歌**：数 `talk.audioItems` 里能念的文本条数、`song.tracks` 里的音符总数，
  哪边有内容算哪边；两边都有内容时取多的一边，并把「两种都有（talk N 条 / song M 音）」如实写进判定结果。
  判成说话工程却在唱歌页打开时，直接把 URI 交给说话页；反过来也一样——不用再自己猜该点哪个菜单。
- **`.vvmproj` 绑定 `.ustx` / `.vvproj`**：工程里多了 `links` 字段，导出这两种外壳时自动记住写到了哪个文件
  （名字 + URI，并尽量申请长期写权限）。之后菜单里直接出现「同步到 xxx.ustx」，点一下写回原文件，
  不再每次弹选择器、也不再堆出一地 `song-20261206-xxxx.ustx`。文件被删或权限失效时不装作成功：
  清掉绑定并提示重新选路径。

### 变更

- `.vvmproj` 只加了 `links` 一个可选段，**旧工程照常读**（没有这个字段就当没绑定）；
  `SongDraft` 与工程文件共用同一套序列化，所以草稿也一并带上绑定。
- `.ustx` / `.vvproj` 两种老格式的写出内容没有任何变化：绑定只活在 `.vvmproj` 里，别人的编辑器看不到也不受影响。

### 测试

- 新增 `ProjectBinderTest` 11 例（自家格式、USTX 按 YAML 认、talk/song 各自识别、两边都有取多、
  空工程兜底、空白文本不计数、UST 段识别、未知 JSON、扩展名仅兜底、页面转交用的能力位）。
- `ProjectFileTest` 补 2 例（绑定往返、空 URI 不落盘），全量 **70 例**通过。

## [0.28.0] - 2026-12-06

补上最后一块缺口：**颤音和力度终于能存下来了**。

### 新增

- **`.vvmproj`：本 App 自己的工程格式**。以前只有 `.ustx` 和 `.vvproj` 两条出口，两者都是别人家的
  格式，天然装不下这个 App 能编出来的表情——USTX 的 vibrato 是 OpenUtau 的语义，VVPROJ 连力度曲线
  都没有，两者都没有「逐点的音量倍率」。于是「调了半天颤音和强弱，一导出就变回直音」，只能靠自动保存
  的那一份草稿续命，换台机器就没了。现在第三种格式专管这件事，**两种老格式照旧能读能写**，
  互通的用途一点没丢。
- 格式是一份**能进 git、能手改**的 JSON 文本（`format: "voicevox-mobile-project"`, `version: 1`）：
  音符用对象（`position` / `duration` / `tone` / `lyric`，颤音只在真的颤的时候写 `vibrato`），
  曲线点写成 `{"position":0,"semitone":-0.5}` / `{"position":0,"gain":1.35}`，
  音频轨只存文件名、时长、峰值和路径——**不内嵌音频本体**，否则一个几百 KB 的工程会变成几十 MB，
  还不能 diff。
- 唱歌页菜单新增「导入工程 / 导出工程」（`.vvmproj`），导入后状态栏会报「几轨、几个音、几个颤音、
  几个力度点」，一眼就知道表情有没有跟着进来。
- 导出 `.ustx` / `.vvproj` 时，如果工程里有颤音或力度曲线，会先提醒一句「这两种格式存不下这些表情，
  想要完整保存请另存一份 `.vvmproj`」——不再让人默默丢掉成果。

### 变更

- **草稿和工程文件共用同一套序列化**（`ProjectFile`）。以前草稿自己写一份 JSON，0.26 就吃过一次亏：
  草稿存了颤音、导出格式没存，两边字段慢慢对不上。现在改一处两边同时生效，也就不会再分叉。
- 读文件一律「**未知字段忽略、缺失字段给默认值**」：老版本打开新文件不崩，新版本打开老文件能读。
  音频缓存被系统清掉、或工程来自另一台机器时，只跳过那条音频轨并计数，歌唱轨照常打开；
  0 长度的音符读入时直接丢弃（引擎会拒唱，留着只会让渲染崩）。

### 测试

- 新增 `ProjectFileTest` 10 例（往返、二次保存文本稳定、无颤音时不写 `vibrato` 块、老草稿紧凑数组、
  未知字段、0 长度音符、音频缺失、非本格式 JSON 报错、力度夹取、空工程），全量 **57 例**通过。
- 单测要真跑 JSON，而 `android.jar` 里的 `org.json` 是 mock 过的（`put`/`opt` 全抛 not mocked），
  所以给 test 编译路径单独加了 `org/json`（`app/testlibs/`，只在单测 classpath，不进 APK）。

## [0.27.0] - 2026-12-06

导出这条链路整个重写了，顺手把「导出到一半闪退」真正的原因挖出来。

### 修复

- **导出唱歌 WAV 到一半必闪退（真机也一样）**：以前以为是内存不够，其实是切段算错了。
  `SongScore.chunks()` 在算一个段能吃多少帧时，**只把音符的时长加起来**，音符之间的休止一天也不计。
  一首有前奏、间奏、句间空拍的歌，总会在某个位置切出一个「音符没几个、谱面却长达好几分钟」的段；
  补成休止后这个段要合成上万帧，`frameSynthesis` 的注意力是 O(n²)，原生层申请不到内存就直接
  abort —— Java 层连异常都收不到，崩溃日志也写不出来，用户只看到「导出着导出着就没了」。
  播放从不闪退，是因为播放按**真实时间**切窗（`SongProject.windows()`），窗口永远不超标。
- 现在 `chunks()` 的预算按**段的真实跨度**算，不再只看音符：长休止被切成若干「纯静音段」，
  `render()` 遇到这种段直接写 16bit 静音、根本不进引擎。纯静音段的长度按**绝对时间**对齐，
  不会因为逐段取整把整首歌悄悄唱短（实测 11 个段会丢 13 帧 ≈ 0.14 秒）。

### 新增

- **「+」延音（OpenUtau 同款）**：歌词写成 `+`（全角 `＋` 也认）的音符不重新发音，只把前一个音
  拉长——UST/USTX 里一直这么写，OpenUtau 的钢琴帘也是浅色块加一个 `+`。这一版把它做成了完整的一条链：
  - 数据层：`SongNote.isContinuation` + `SongScore.effectiveNotes()`，切段、切窗口、导出、送引擎
    **全都看合并后的音符**，所以「前音 + 它的延音」永远不会被劈成两段（劈开就会重新起音）；
  - 合并规则对齐 OpenUtau：**不看 `+` 自己的音高**（延音不参与合成，用它自己的音高只会骗人）、
    连续写几个 `+` 依次接到同一个音上、`+` 被拖开一点也不会把前音撑过头（按终点差算，不按时长相加）；
  - 没有前音可延的 `+` 退化成可唱的「ー」，而不是变成一个静音黑洞；
  - 单个音合并后夹到 30 秒：`frameSynthesis` 是 O(n²)，一次误操作把音拉到几分钟，原生层会直接 abort；
  - 编辑：菜单「延音（＋）」一键把选中音符变成延音（自动贴到前音末尾、音高跟随前音、清掉它自己的颤音），
    选中的已经是延音时同一个菜单项变成「取消延音」，改写回可唱的「ー」；
  - 手打 `+` 也行（编辑框里 `+` 一直是合法歌词），导入 UST/USTX 会保留原有的 `+` 并自动贴合。
- **导出 MP3**：24 kHz / 立体声 / 128 kbps。Android 只有 MP3 解码没有编码器（MediaCodec 不给编码），
  所以内置 LAME 3.98.4 的纯 Java 移植 jump3r。文件不写 Xing/ID3 头，播放器按 CBR 估算时长。
- **导出改成流式**：按 512 帧（≈5.5 秒）一个窗口 —— 渲染这一窗 → 混音 → 直接喂给编码器 ——
  不再先把每条轨整轨写成一个临时 WAV 再读回来混。峰值内存是一块 4096 采样，磁盘上只剩最终成品。
- **单窗失败不再毁掉整次导出**：某个窗口合成失败只丢那一窗（静音顶上），导出完会提示「有 N 段没合成成功」。
  以前只要有一处失败，前面几分钟就白等了。
- **导出可以取消**：菜单里多一个「取消导出」，取消后删掉半成品，不留垃圾。
- **导出过程落盘**（`filesDir/diag/export.log`）：每个窗口写一行，含 tick 区间、帧数、音符数、源数、
  耗时和堆占用。原生 abort 时进程内的日志会跟进程一起消失，只有这个文件能留下「死在哪个窗口」；
  「分享诊断日志」会把最后 80 行一起带出去。
- **f0 与力度加了安全夹取**：曲线里出现 NaN/Inf（旧草稿、手改坏的 JSON）或离谱倍率时，现在夹到
  40–2000 Hz / 0–4 倍，不再把非法数值直接交给原生合成器——这也是 aborts 的一条来源。

### 变更

- 导出窗口从「整轨一次」变成 512 帧一窗，和播放的 2048 帧窗口不是同一个尺寸，
  缓存键因此不共享：导出会把整首重新合成一遍。换来的是原生内存峰值从上百 MB 降到几 MB。
- `SongRenderer.renderProject()` 删掉（旧导出路径），新增 `mixTo()` / `openSource()` 等流式接口。
- 新增 LGPL-2.1 组件 jump3r：`app/libs/jump3r-1.0.5.jar` 原样编译进包，条款全文随包
  （`assets/legal/licenses/JUMP3R-LGPL-2.1.txt`），App 内「许可与署名」页可读。

## [0.26.0] - 2026-12-06

这一版把「手机上调一首歌」缺的编辑手感补齐了，对标 OpenUtau 手机端的工具栏思路。

### 新增

- **撤销 / 重做**：底部工具条两个按钮，一次手势（拖动、画曲线、橡皮划过）算一步，最多 60 步。
  以前拖错音高只能靠手感拖回去，或者整轨「清除调音」。
- **多选**：`选择` 工具点音符单选、再点另一个变成加选；`框选` 工具拉矩形批量选。
  状态栏显示「N 个音符 · 已选 M」。
- **复制 / 粘贴 / 删除选中 / 批量移调**：菜单里。粘贴落在播放头（没有就落在视口左侧）并对齐网格。
- **编辑工具条**：选择、框选、音符、擦除、音高、力度六个工具，替代原来只有一个「调音」开关。
  `音符` 工具点空白新建音符，`擦除` 划过即删。
- **吸附网格**：1/8 → 1/16 → 1/4 → 关 循环切换，选择会记住。拖动、新建、改时长都按它对齐。
- **力度曲线**：和调音曲线同一种画法，纵向 0～2 倍（中线 = 原音量），逐帧乘到引擎的
  `FrameAudioQuery.volume` 上，能做渐强、重音、收尾。菜单可整轨清除。
- **颤音**：给选中的音符（没选就整轨）统一设置深度 / 速率 / 延迟，渲染时按音符叠加正弦到 f0：
  头段按延迟保持平直、尾部 12% 收回。音符上会显示 `~` 角标。
- **循环播放**：开启后以「选中音符的区间」为循环段（没选就整首），播完直接用已渲染的段重播，
  不重新合成。
- **双击音符**直接打开编辑框，比长按 500ms 快；长按仍然保留。
- **渲染波形**：播放/渲染过的段落会在钢琴帘底部画一条波形，段落有没有对齐一眼能看出来。

### 改进

- 曲线应用改成**按帧一次采样**（指针推进），不再每帧 `sortedBy` 一遍曲线；
  两万个点的调音曲线以前会让播放卡成幻灯片。
- 草稿增加了力度曲线与颤音的持久化，老草稿缺字段时按「不颤、音量 1.0」读取。
- 合成缓存键纳入颤音与力度参数，改了这些不会再拿到旧音频。

### 已知

- 颤音与力度曲线暂不写入 `.ustx` / `.vvproj`（只在 App 内与草稿里有效）；
  导出 WAV 会带上它们。

## [0.25.2] - 2026-12-06

### 修复

- **中文界面里的角色名改用萌娘百科的译名**：以前的表是一套自创音译，很多和社区叫法对不上。
  现在按萌娘百科「VOICEVOX」条目的角色列表与各自条目重写：
  `四国玫碳`（原四国梅坦）、`春日部䌷`（原春日部紬，字也不同）、`九州宇宙`（原九州空）、
  `模型娘饼子`（原麻糬子）、`NurseRobot TypeT`（原护士机器人 Type T）、`樱歌Miko`（原樱歌美子）、
  `冥鸣Himari`、`小夜`、`猫使R`／`猫使B`、`春歌Nana`、`栗田栗子`、`IL碳`、`满别花丸`、`琴咏Nia`、
  `夜语帷`、`里石Yuka`、`安可萌`、`VV·Cobaco`、`玄武`（玄野武宏）、`东北切蒲英`、`东北伊达子` 等。
- **萌娘百科本身没给中文名的角色保持日文原名**（`ちび式じい`、`ぞん子`、`中部つるぎ`、`暁記ミタマ`、
  `ユーレイちゃん`），不硬造音译；表里没有的名字照旧回落引擎原文。
- 英文名、风格名、界面其余文案都没动。

## [0.25.1] - 2026-12-06

### 修复

- **桌面上显示的应用名统一为「VOICEVOX Mobile」**：`app_name` 原来是 `VOICEVOX mobile`（小写 m），
  和商店/仓库里的写法不一致；现在三种语言都是 `VOICEVOX Mobile`。
- README 三语标题从 `VOICEVOX for Android` 改为 `VOICEVOX Mobile`，并补上当前版本号。

## [0.25.0] - 2026-12-06

### 新增

- **一个音符可以写多个音节（自动拆音）**：音符编辑框里能直接写 `か え る` 这样的多音节，
  保存时自动按音节拆成三个音符、均分原来的时长，除不尽的余量给最后一个音——拆前拆后总时长
  一模一样，后面的音符不会被挤歪。写了没空格的连串假名（`かえる`）也一样按拍拆，
  `きょ / っ / ー` 这类小假名和长音符跟着前一个走，不会被切成半截。
- **菜单「自动拆音」**：选了音符就只拆它，没选就整轨扫一遍，把每个多音节音符都摊开。
  音符短到「每个音不足 1 tick」时跳过（0 长度音符引擎会拒唱），编辑框里保存则直接提示先拉长音符。

### 实现

- `LyricSplit.kt`：`tokens()`（先按半角/全角空格切，只有一个 token 时按拍切假名）、
  `morae()`、`explode()`（均分时长，余量归尾音）。
- 编辑框校验改成**逐音节** `Kana.isSingable`，整串自然就允许空格了。
- 测试 `LyricSplitTest`（5 例）：空格/全角空格、拗音促音长音、单音节原样、总时长守恒、
  过短不拆。

## [0.24.0] - 2026-12-06

### 新增

- **从钢琴帘左侧开始播放**：点「播放」不再总是从第 0 tick 起，而是以**画布当前左侧**（键盘右沿对应的
  tick）为起点。改一个尾音、听一遍副歌，滚过去按下就播，不用把前半首重新合成一遍。
  起点若落在某个音符中间，会先退回该音符的音头——窗口切片只保留完整落在窗内的音符，从音符中间切会把
  第一个字整段丢掉。播放头同步跳到起点，状态栏提示「从 1:12.3 开始播放」。
- **菜单「从头播放」**：保留原来的整曲播放，走同一套渲染；分段合成缓存（`RenderCache`）仍按窗命中，
  中途起播能直接复用已经算过的窗。

### 实现

- `PianoRollView.tickAtLeftEdge()`：把私有 `xToTick` 在键盘右沿取值，即 `offsetX / pxPerTick`。
- `SongProject.playbackStartAt(tick)`：起点吸附到音符音头；滚过整首则回落到 0（否则会渲染出一个
  零长度空窗再报 `empty song`）。
- `SongProject.windows(maxFrames, from)` / `SongRenderer.renderSegments(startTick = ...)`：切窗从
  `from` 开始，安全点只取 `>= from` 的那些，窗口依旧首尾相接。
- 测试 `PlaybackStartTest`（3 例）：音头吸附、滚过整曲回落 0、`windows(from)` 起点与接缝、
  空工程不出空窗。

## [0.23.0] - 2026-12-06

### 新增

- **`.ust` 导入（UTAU 老工程）**：唱歌页菜单新增「导入 .ust」。UST 没有 position 字段，位置靠每块
  `Length` 顺序累加；`Lyric=R`（有的工具写 `-`）的休止只推进位置、不产音符，导入后自动变成静音；
  `を → お / ゐ → い / ゑ → え` 归一；编码按 BOM → UTF-8 → Shift-JIS 自动降级
  （日文老工程大量是 Shift-JIS）。`PBS/PBW/PBY` 弯音不转，理由和 `tools/ust2ustx.py` 一致。
- **`.ust` 可多选合并**：文件选择器一次挑几个 `.ust`，就按文件名合成几条轨——把
  ミク／雨衣／AI 三个工程并成一首，现在在手机上直接完成，不必先去电脑上转。
- **钢琴帘跟随播放**：播放头跑出视口时画布自动滚过去。横向是翻页式（播放头落到视口左侧 25%，
  不是每 40ms 微调几像素，否则整首歌画面都在抖），纵向跟着当前音符的音高居中，主歌副歌音域
  差得大也不用手动上下找。菜单新增「跟随播放：开/关」，状态存 `ui_prefs`；用户自己拖动画布后
  2.5 秒内不抢滚动（和朗读页 `auto_follow` 同一套手感）。

### 测试

- 新增 `UstFileTest`：位置累加与休止、Shift-JIS、UTF-8 BOM、空工程四个用例。
- 实测三个真实 UST（ミク／雨衣／AI）：472 / 359 / 50 音符、164 BPM、末 tick 181049 / 181732 / 131125，
  与 `tools/ust2ustx.py` 的 PyYAML 直读结果一致。

## [0.22.1] - 2026-12-06

### 修复

- **导入真正的 OpenUtau 工程必报 `no note found in .ustx`**：`UstxFile.parse` 原来只认 C# 属性名
  （`voiceParts` / `TrackName` / `trackNo` / `snapFirst`），而 OpenUtau 写盘用的是 snake_case
  （`voice_parts` / `track_name` / `track_no` / `snap_first`），段名对不上，一个声部都建不出来。
  现在键名先去 `_` / 空格再小写比较，两套写法都能读（`normKey`）。
- **`tracks` / `voice_parts` 的列表项顶格时被当成顶层标量吞掉**：顶层 `xxx: value` 分支加了
  「不以 `-` 开头」的判断。这条不修，即使段名认对了，part 与 track 也一个都建不出来，
  轨名还会全变成「無名トラック」。
- **音符里的嵌套列表被误判成音符/声部/轨道**：`phoneme_expressions` 的
  `- {index: 0, abbr: mod, value: 0}`、轨道里的 `voice_color_names: - ""` 现在按缩进归位后直接跳过；
  音符判定也从「缩进 ≥ 首个音符」收紧成「缩进相等」，part 与 track 各自记一个列表项缩进。
- **调音点判定改用 `data:` 的缩进**：`pitch.data` 只认比 `data:` 更深或同层的 `- {x: …}`，
  不再吞掉音符内部其它嵌套列表。

### 修复（导出）

- **导出的 .ustx 在电脑上打开是空工程**：`UstxFile.build()` 改成写 OpenUtau 原版键名
  （`ustx_version` / `track_name` / `voice_parts` / `track_no` / `snap_first`），调音点补上 `shape: io`。
  以前写的是 `ustxVersion` / `TrackName` / `voiceParts`，OpenUtau 全部忽略：轨名空白、声部整段丢失。

### 测试

- 新增样本 `samples/ustx/openutau-0.7.ustx`，由 `tools/make-test-fixtures.py` 生成：照抄 USTX 0.7 的写盘格式
  （snake_case + 列表项顶格 + 音符内嵌套列表 + 轨道内 `- ""` 列表），把上面三个坑一次覆盖。
- `UstxParseTest` 新增 `openUtauDialect`（2 轨、7 + 2 音符、调音点非空、-6 dB / -30 声像、`skipped == 0`）
  与 `buildUsesOpenUtauKeys`（导出必须是 OpenUtau 键名，且能再读回来）。
- 用一份真实工程实测（3 轨、881 音符、164 BPM）：472 / 359 / 50 与 PyYAML 直读一致；导出再导入音符数不变。

## [0.22.0] - 2026-12-06

### 新增

- **合成加速可切换（CPU / GPU）**：设置页新增「合成加速」卡片，单选 CPU / GPU，偏好存 `engine_prefs`（默认 CPU）。
  `VoicevoxEngine.switchAcceleration()` 原地重建底层 `Synthesizer`（放掉旧句柄 → 按目标模式重建 → 把已加载的 `.vvm`
  逐个装回并重取 metas），引擎对象身份不变，各界面与服务持有的引用立即生效，不需要重启。
- **GPU 不可用时自动回退**：Android 上 ONNX Runtime 通常不带 CUDA / DirectML，构建 GPU 会话会抛
  `GpuSupportException`；捕获后回落到 CPU，把异常信息写进 `gpuFallbackReason`，设置页如实显示
  「当前后端：CPU（GPU 不可用：…）」，并把偏好与勾选一起退回 CPU，避免每次启动重复一次必然失败的尝试。
- **句子合成缓存**：`synthesizeWav` / `synthesizeEdited` / `synthesizeForTts` 三个文本→WAV 入口先查缓存，命中直接读盘、
  不再进 native。新目录 `filesDir/sentencecache`，上限 256 MB，复用 `RenderCache` 的 LRU（超限删到 80%）。
  缓存键含入口类型、实际后端、style、全部参数与文本；编辑带整份 `VoiceEdit`（map 排序后序列化），TTS 带 `TtsPrefs.Conf`
  全部字段。设置页新增「合成缓存」行：显示占用体积 + 清理按钮（清理后提示释放量）。

### 变更

- `VoicevoxEngine` 从「构造时 build synthesizer」改为「先建对象再 init」，字段 `synth` 可为空，切换期间其它合成调用
  在同一把锁上排队，不会读到半初始化句柄。
- `switchAcceleration()` 在已知 GPU 不支持时直接返回，不再重复构建必然失败的会话。

### 说明

- 本机没有 Android 设备，GPU 会话能否真正建立未做真机验证；「失败 → 回退」链路在代码上闭环。

## [0.21.0] - 2026-12-06

### 发布

- **首个正式签名版**：发布用 keystore（RSA 4096 / SHA384withRSA / 有效期 10000 天，别名 `voicevox`）已生成，
  私有保管在仓库外；四个 secret（`ANDROID_KEYSTORE_BASE64`、`VOICEVOX_STORE_PASSWORD`、`VOICEVOX_KEY_ALIAS`、
  `VOICEVOX_KEY_PASSWORD`）已配置。打 `v*` tag 出来的就是**签名正式版**，不再走 prerelease。
  CI 在打包后跑 `apksigner verify --print-certs`，证书 SHA-256 `44:56:4a…d6:c9`（subject `CN=styisme`）。
- **从测试版升级要先卸载**：debug 包与正式包签名不同，Android 不允许同包名换签名覆盖安装。

### 构建

- `assembleRelease` 关掉 `lintVital`（`lint { checkReleaseBuilds = false }`）。它要额外下载 `lint-gradle`，
  离线环境直接编不动，而本项目从未把 lint 放进 gate（见 `docs/DEVELOPMENT-CONSTRAINTS.md`），
  关掉后离线也能出正式包。

## [0.20.2] - 2026-12-06

### 修复

- **带调音点的 `.ustx` 只能导入第一个音符**：音符里的 `pitch.data` 之后，解析器把后面每个音符的
  `- position:` 都当成调音点吞掉，整首只剩一个音（时长被反复覆盖）。根因是判断调音点时只看「行首是 `-`」，
  没看缩进；现在要求缩进深于音符行，并在新音符开始时收掉 `pitch` 状态。这条以前没被发现，
  是因为回归样本里**没有一个带调音点**。

### 仓库

- **公开仓库**：代码是 MIT，随包的音源/运行时条款都在 `licenses/`，可以公开。
  为此把 `samples/ustx/` 里 4 个**真实歌曲**转换的工程移出仓库（本地 `.samples-private/`，已 gitignore）——
  它们含他人作品的旋律与歌词，公开分发会有著作权问题。
- 换成 `tools/make-test-fixtures.py` 程序生成的音阶/和弦样本（音阶、双 part、三轨、调音点各一份），
  与 MIT 一并分发；顺带把 `UstxParseTest` 从「找不到文件就静默跳过」改成**缺失即失败**，
  以前 CI 上这 5 个用例其实什么都没测。

## [0.20.1] - 2026-12-06

### 修复

- **唱歌工程自动保存草稿**：工程以前只存在内存里，进程一被杀（低内存回收、模拟器切后台、原生 abort、
  保存对话框弹出时 Activity 被重建）就全没了——表现就是「保存到一半软件自己重启」，回来只剩示例旋律。
  现在改动后 1.5 秒落盘到 `filesDir/drafts/song.json`，切后台立刻落盘，下次进入唱歌页自动恢复并提示
  「已从自动保存恢复（时间）」。草稿用独立格式而不是 `.vvproj`，因为 VVPROJ 按规范不存音频轨，音频轨会被丢掉；
  音频缓存文件被清掉时只跳过那条轨，不影响其余工程。
- **导出/保存加入断点日志**：`save ustx/vvproj begin/end`、`wav copy begin/end`、导出开始时的
  `heap=已用/上限`。进程被系统杀掉抓不到堆栈，这几行是唯一能看出「断在哪一步」的证据。
- **诊断日志可复制**：设置页新增「复制诊断日志」。模拟器里没有任何 App 能接收 `ACTION_SEND`，
  点「分享」只会弹「没有应用可执行此操作」；现在分享失败会自动退化成复制到剪贴板。

## [0.20.0] - 2026-12-06

### 新增

- **随包内置ずん子系音源本体条款**（`licenses/ZUNKO-VOICE-TERMS.txt`，出处 <https://zunko.jp/con_ongen_kiyaku.html>，
  2026-12-06 取得）：VOICEVOX 的 `voicevox_vvm_TERMS.txt` 在每个角色节只写「详细请看 zunko.jp」并留链接，
  真正规定「署名怎么写、哪些用途禁止、免署名商用的价格」的是那一页。App 是全离线的，只给链接等于没给条文，
  所以把正文一并打进 APK，「许可与署名」页新增一栏可读全文。中文/英文参考译本随仓库提供（非正式，以日文原文为准）。
- 法务自检 `tools/check-legal.sh` 增加 `assets/licenses/ZUNKO-VOICE-TERMS.txt` 必检项；
  `tools/check-docs.sh` 增加该条款的译本、出处 URL、共通规约正文校验。

## [0.19.1] - 2026-12-06

### 文档与流程

- **采纳 [AI 开发规范](docs/AI-DEVELOPMENT-GUIDELINES.md) v1.0.0**（CC BY 4.0，署名 styisme）：规范与约束说明按原文
  收进 `docs/`，条款未改、只裁语种并改内部链接。新增 [AI 参与声明](AI_DISCLOSURE.md) 与
  [开发环境约束](docs/DEVELOPMENT-CONSTRAINTS.md)（写清哪些结论只是"编译通过"），
  PR 模板加入「AI 参与已声明 / 目标平台已编译 / 安全敏感代码已审」三项检查，
  `tools/check-docs.sh` 增加规范版本、上游地址、披露日期与 PR 模板的校验。三份新文档均为中/英/日。

### 修复

- **导出唱歌 WAV 闪退的排查与加固**：
  - 分段合成的帧预算 4096 → 2048（原生内存峰值约 140 MB → 35 MB），低内存机多轨导出时不再容易失败；
  - 每段合成包在 try/catch 里，失败时错误信息带上「第几段 / tick 区间 / 音符数 / 帧数」，
    不再是只有一句 `Failed: ?`；
  - 导出前自动停止播放，避免 MediaPlayer 与合成线程同时占用引擎；
  - 混音改成整块打包后一次写出（以前每个采样点 4 次 `RandomAccessFile.write`，三分钟的歌要三千多万次系统调用，
    导出看起来像卡死）。
- 新增**崩溃日志落盘**：`VoicevoxApp` 装 `UncaughtExceptionHandler`，把崩溃前的日志快照与完整堆栈写到
  `filesDir/diag/last-crash.txt`；设置页新增「分享诊断日志」，把崩溃日志 + 本次日志 + 机型信息一次性发出去。

## [0.19.0] - 2026-12-06

### 新增

- **应用内「许可与署名」页**（`LicenseActivity`，设置页入口）：把 MIT、`LICENSE-SCOPE.md`、
  `THIRD-PARTY-NOTICES.md`、两份 VOICEVOX 利用規約原文、Open JTalk `COPYING` 按原文渲染，
  并提供「复制署名」按钮（`VOICEVOX:角色名` 模板，可粘贴到视频简介）。
  法务文本由 `copyLegalDocs` 在构建时从仓库根目录复制进 `assets/legal/`，单一来源、不会漂移。
- **文档**：全部文档补齐 English / 日本語 两版并加语言切换行；`LICENSE` 增补中文/日文参考译本；
  `licenses/` 下四份第三方条款各配参考译本（音声モデル 44 个角色全量）；新增 `tools/check-docs.sh` 三语自检。

### 变更

- `tools/check-legal.sh` 增加三项 `assets/legal/*` 检查：许可页读的路径不在包里就拒绝发布。
- `versionCode` 21。CI 打到 `v*` tag 时自动建 Release（未配签名 secret 则出 debug 预发布包）。

## [0.18.1] - 2026-12-06

### 修复

- **导出 WAV 时前奏空白与段间空拍被吃掉**：`SongScore.chunks()` 以前用「本段第一个音」当段起点，
  音符平移到 0 后各段首尾相接写入，前奏和长空拍在数据层面就消失了。现在第 0 段从 tick 0 起、
  之后每段从上一段终点起，空白交由 `toEngineScore()` 补成休止。
- **边渲染边播的分段长度**：`renderSegments` 每段长度以前取「所有源里最长的」，歌唱轨短了整段就短，
  后面的段整体提前；现在固定为窗口帧数 × 256。

### 测试

- 新增 `ChunkTimelineTest`（4 例）：首段起点、段间衔接、末段终点、窗口内空白。

## [0.18.0] - 2026-12-06

### 新增

- **分段合成缓存**（`RenderCache`）：键为「速度 + tpq + 歌手 + 教师 + 该段音符 + 该段调音曲线」的
  SHA-256，值存完整 WAV；目录 `filesDir/rendercache/`，上限 512 MB，LRU 淘汰；试听与导出共用；
  菜单可清除缓存，状态栏显示命中段数。
- **官方 VOICEVOX ENGINE HTTP API**（`EngineApi`）：`/version`、`/speakers`、`/speaker_info`、
  `/engine_manifest`、`/supported_devices`、`/models`、`/setting`、`/audio_query`、`/accent_phrases`、
  `/validate_kana`、`/synthesis`、`/multi_synthesis`、`/cancellable_synthesis`、`/connect_waves`、
  `/sing_frame_audio_query`、`/frame_synthesis`、`/sing_frame_f0`、`/sing_frame_volume`、
  `/initialize_speaker`、`/is_initialized_speaker`。与 UtauTTS 的 `/v1/*` 并存，官方端点不校验 token。
- 钢琴卷纵向缩放：默认行高 34dp → 22dp，音域 24..108 → 0..127，连续滚动、双指捏合、
  `zoomVertical()`、`fitNotesVertically()`，菜单三项入口。
- 设置页补官方 API 说明；`MAX_BODY` 1 MB → 8 MB。

### 变更

- `LocalApiServer.dispatch()` 开始接收 query string（官方端点靠它拿 `text` / `speaker`）。

## [0.17.1] - 2026-12-05

### 修复

- **`.ustx` 导入必失败**：`when (key) { "notes:" -> ... }` 里 `key` 已按冒号切过，`inNotes` 永不置真；
  `voiceParts` 下所有 `-` 行都被当成新 part。改为按缩进区分 part / 音符，并补 `pitch.data` 读取。
- 导入后补 `fillSingers()`，`playSong()` 增加「无歌手指派」兜底，避免整首静音。

### 文档

- 新增 `THIRD-PARTY-NOTICES.md`：voicevox_core、voicevox_onnxruntime、open_jtalk、音源条款归属。

## [0.17.0] - 2026-12-05

### 新增

- **边渲染边播**：`SongProject.windows(maxFrames)` 按全轨静默点切窗，`SongRenderer.renderSegments()`
  逐窗渲染 + 混音，第一窗写完即开播，首声延迟从「整首」降到「一窗」。
- `renderToken` 自增实现停止/取消。

## [0.16.0] - 2026-12-04

### 新增

- **多轨工程**：`SongProject` / `SongTrack`，每轨独立歌手、增益、声像、静音/独奏。
- 音频轨：导入任意音频，经 `AudioImporter` 统一转成 24 kHz 单声道 PCM。
- 混音导出为 24 kHz 立体声 WAV。

## [0.15.0] - 2026-12-04

### 新增

- 长歌自动分段（按帧预算 4096 切段，切点落在音符边界）。
- 调音铅笔：在钢琴卷上按 1/16 拍格子画半音偏移，跨段自动补插值点。

## [0.14.0] - 2026-12-03

### 新增

- **唱歌**：钢琴卷帘编辑器、`createSingFrameAudioQuery` + `frameSynthesis` 链路。
- 导入导出 `.ustx` 与 `.vvproj`；乐器/歌手选择。

## [0.13.0] - 2026-12-02

### 新增

- 从 GitHub 官方 `voicevox_vvm` release 下载并安装声库（`GithubVoicebankActivity`）。

## [0.12.0] - 2026-12-01

### 新增

- 逐音节（mora）编辑：音高、音长、辅音时长。
- 批量编辑：整句统一调整。

## [0.11.0] - 2026-11-30

### 新增

- 绿色主题（Material 3 动态配色基底）。
- 整套系统朗读参数：语速、音高、抑扬、音量、前后停顿。

## [0.10.0] - 2026-11-29

### 变更

- 单句合成与设置分离为两个页面。

## [0.9.0] - 2026-11-28

### 新增

- `auto_follow`：朗读时自动跟随当前气泡滚动。

## [0.8.0] - 2026-11-27

### 新增

- 全声库按需下载（27 个 `.vvm`、53 角色、138 style）。
- 角色名按系统语言本地化。

## [0.7.0] - 2026-11-26

### 新增

- 卡片式对话页收尾：长按菜单（上移/下移/删除）、从该句开始播放。

## [0.6.0] - 2026-11-25

### 新增

- 卡片 + 头像 + ⋮ 的对话页骨架（对齐 UtauTTS 交互）。

## [0.5.0] - 2026-11-24

### 新增

- **本 App 当服务端**：`LocalApiServer` 在 `127.0.0.1:8765` 暴露 `/v1/health|info|voicebanks|synthesize`，
  供 UtauTTS 在「设置 → 外部声库引擎」登记。

## [0.3.0] - 2026-11-22

### 新增

- 多语言界面：英文 / 简体中文 / 日文。

## [0.2.0] - 2026-11-21

### 新增

- 注册为系统 TTS 引擎（`TtsService`），可被任意 App 调用。

## [0.1.0] - 2026-11-20

### 新增

- 首个可运行版本：官方 AAR `voicevoxcore-android:0.17.1` + `voicevox_onnxruntime 1.17.3`，
  内置 `0.vvm`，离线合成日语语音。

[0.18.1]: https://github.com/styisme/VoicevoxAndroid/compare/v0.18.0...v0.18.1
[0.18.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.17.1...v0.18.0
[0.17.1]: https://github.com/styisme/VoicevoxAndroid/compare/v0.17.0...v0.17.1
[0.17.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.16.0...v0.17.0
[0.16.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.15.0...v0.16.0
[0.15.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.14.0...v0.15.0
[0.14.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.13.0...v0.14.0
[0.13.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.12.0...v0.13.0
[0.12.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.11.0...v0.12.0
[0.11.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.10.0...v0.11.0
[0.10.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.9.0...v0.10.0
[0.9.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.8.0...v0.9.0
[0.8.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.7.0...v0.8.0
[0.7.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.6.0...v0.7.0
[0.6.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.5.0...v0.6.0
[0.5.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.3.0...v0.5.0
[0.3.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.2.0...v0.3.0
[0.2.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/styisme/VoicevoxAndroid/releases/tag/v0.1.0
