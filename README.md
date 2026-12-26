# VOICEVOX Mobile

**简体中文** · [繁體中文](README.zh-TW.md) · [English](README.en.md) · [日本語](README.ja.md) · [한국어](README.ko.md)

[![android](https://github.com/styisme/VoicevoxAndroid/actions/workflows/android.yml/badge.svg)](https://github.com/styisme/VoicevoxAndroid/actions/workflows/android.yml)
[![license: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![version](https://img.shields.io/badge/version-0.47.12-green.svg)](CHANGELOG.md)

把 [VOICEVOX CORE](https://github.com/VOICEVOX/voicevox_core) 的 JNI 层直接加载进 Android 应用进程，在手机上完成日语语音合成与歌唱合成：文本朗读、逐句对话、钢琴卷帘编曲、系统级 TTS 引擎、本机回环 API，全部离线推理，不依赖 Python、VOICEVOX ENGINE 或任何在线服务。

**文档**：[使用手册（Wiki，中 / 英 / 日）](https://github.com/styisme/VoicevoxAndroid/wiki) · [更新记录](CHANGELOG.md) · [本地 API](docs/API.md) · [参与开发](CONTRIBUTING.md) · [许可范围](LICENSE-SCOPE.md) · [第三方组件](THIRD-PARTY-NOTICES.md) · [条款译本](licenses/README.md) · [AI 参与声明](AI_DISCLOSURE.md)

> 源码是 MIT；随包的音源模型、VOICEVOX 自建 onnxruntime 与 Open JTalk 词典**不是** MIT。哪种用途可以、如何署名，以 [LICENSE-SCOPE.md](LICENSE-SCOPE.md) 为准。

## 概要

VOICEVOX 官方发行版面向桌面端（Windows / macOS / Linux），由 Electron 外壳调起本机运行的 ENGINE HTTP 服务。本项目采用另一条路径：把 CORE 的 Java API 通过 JNI 加载进应用进程，合成完全发生在手机本地，没有独立的后台服务和端口依赖。

由此，一个 APK 同时承担三种角色：

| 角色 | 内容 |
| --- | --- |
| 朗读应用 | 输入文本，选择角色与风格，调整语速 / 音高 / 语调，边合成边播放，导出 WAV |
| 歌唱应用 | 钢琴卷帘录入音符与假名歌词，绘制音高与力度曲线，多轨合成，读写 OpenUtau / UTAU / VOICEVOX 工程 |
| 系统组件 | 注册为 Android TTS 引擎供任意应用调用，并在本机回环端口上提供外部声库接口（UtauTTS）与 MCP 端点 |

适用场景：手机上离线朗读日语、用日语声库演唱、给其他应用提供离线日语朗读引擎、在没有 GPU 的设备上运行 VOICEVOX。

不适用场景：朗读标准普通话（见[中文读音](#中文读音实验)）、GPU 级批量合成、需要与桌面编辑器同等精细的调音工作流。

## 功能

### 朗读

| 能力 | 说明 |
| --- | --- |
| 对话页 | 一条消息一张卡片，每张卡片可单独选声库、改文本、朗读、拖动排序、删除；草稿自动保存 |
| 单句合成 | 文本框 + 语速 / 音高 / 语调 + 自动断句 + 自动分行，合成后播放或导出 WAV |
| 批量编辑 | 多选卡片后叠加或覆盖整句参数，可统一换声库，可清空恢复自动韵律 |
| 连续播放 / 导出 | 全部卡片按序朗读；导出为逐条 WAV 的 zip 包 |
| 参数预设 | 把语速 / 音高 / 语调 / 音量 / 前后静音连同声库存为一套，点一下套用；长按删除 |
| 用户词典 | 登记「写法 → 片假名读音」，合成前按最长匹配替换；可导入导出官方格式的词典 JSON |
| 自动追踪 | 朗读时把当前卡片滚入视野并给正在读的句子加底色，手动翻阅后 2.5 秒内不抢滚动 |

### 韵律编辑

长按卡片头像进入编辑页，编辑对象是可回存的 `ProsodyModel`，与官方编辑器的语义一致：短语（accent phrase）由若干 mora 组成，`accent` 是 1 起算的声调核位置。

| 能力 | 说明 |
| --- | --- |
| 句界切分 | 在选中的 mora 前切一刀，左句声调核夹取到左句末，右句声调核按偏移折算；停顿与疑问语气随右句 |
| 句界合并 | 相邻两句合并，声调核按 `a1 + a2 − 1` 折算并夹取，停顿取右句 |
| 声调核移动 | 核前移 / 后移一位，音节条上核之前的音节加粗显示 |
| 逐音节时长 | 辅音 0–300 ms、元音 20–1000 ms、停顿 0–2000 ms；无辅音的音节自动禁用辅音滑块 |
| 生效范围 | 编辑结果进入 `VoiceEdit`，朗读、导出 `.vvproj` 与草稿恢复都按同一份数据重建 AudioQuery |
| 恢复 | 「重置」回到自动分析结果，未改动时不写入工程文件 |

### 歌唱

| 能力 | 说明 |
| --- | --- |
| 钢琴卷帘 | 音域 MIDI 24–108，一拍默认 96 px（可缩放 0.25×–4×），点空白加音符，拖动改位置与时长，横向吸附 1/16 拍、纵向吸附半音 |
| 歌词 | 只接受假名，平假名存盘、送引擎前转片假名；一个音符可写多个音节，保存时按拍（mora）自动拆开并均分时长 |
| 调音铅笔 | 在音符上拖动写入逐帧 f0 偏移，范围 ±12 半音，按 1/16 拍 + 0.1 半音取整；可一键清除 |
| 逐音素长度 | 对选中音符设辅音倍率与元音倍率（0.2–4.0），按 `FramePhoneme.noteId` 落到对应音素，改长度后重建 f0 与音量曲线 |
| 力度与颤音 | 力度曲线逐帧可画；颤音有深度、频率与相位三个参数 |
| 编辑手感 | 撤销 / 重做、多选、复制粘贴、循环区间、吸附开关、双击定位、延音「＋」合并音符 |
| 多轨 | 多条歌唱轨 + 音频轨，逐轨音量 / 声道 / 静音 / solo；卷帘上方每轨一条泳道，音频轨单独一行波形（可拖起点、裁头裁尾，泳道可隐藏），混音后输出 |
| 长歌 | 按 4096 帧（约 43.7 秒）自动分段，段界只落在音符起点，合成时首尾只留约 1 帧静默；分段结果进缓存，改一个音只重算受影响的段 |
| 播放 | 边渲染边播，可从画布任意位置起播，也可「从头播放」 |

### 声库

| 能力 | 说明 |
| --- | --- |
| 内置 | `0.vvm`：四国めたん / ずんだもん / 春日部つむぎ / 雨晴はう，共 10 个风格；`s0.vvm`：约 30 个角色的歌唱模型 |
| 目录 | core 0.17.1 全量目录 27 个包、53 个角色、138 个风格，按需下载到应用私有目录，下完热加载，不用重启 |
| 官方仓库 | 可从 `VOICEVOX/voicevox_vvm` 的 Release 拉取目录之外的新包，支持断点续传与 sha256 校验 |
| 名字本地化 | 简体中文用社区（萌娘百科）译名，日文用原名，英文用罗马字 / 意译；表里没有的回落引擎原文 |

### 界面

| 能力 | 说明 |
| --- | --- |
| 语言 | 简体中文 / 繁體中文 / English / 日本語 / 한국어，应用内切换或跟随系统；技术日志固定英文 |
| 外观 | 深 / 浅色 + 动态取色（Android 12+），或固定绿色基线主题 |
| 首次设置 | 九页引导：欢迎、条款、设置导入、语言与外观、默认声库、朗读声音、加速与更新、功能导览、完成；可随时重跑 |
| 页面对照引导 | 遮罩盖在真实界面上，一步步指向要点控件，而非另做一份图文说明 |
| 设置搬家 | 导出 / 导入 JSON（不含本地 API 令牌），换设备不必重配 |
| 更新 | 同时检查 GitHub 与 HiWear，下载源可自选，启动时每天自动查一次 |

## 安装

APK 可从 [GitHub Releases](https://github.com/styisme/VoicevoxAndroid/releases) 或 [HiWear 资源页](https://bbs.hiwear.net/resources/3506/) 取得：

| 资产 | 适用 |
| --- | --- |
| `VoicevoxAndroid-<版本>-arm64-v8a-release.apk` | 绝大多数真机（约 226 MB） |
| `VoicevoxAndroid-<版本>-x86_64-release.apk` | 模拟器与 x86 设备（约 227 MB） |
| `SHA256SUMS-<版本>.txt` | 校验用，下载后可 `sha256sum -c` 核对 |

要求：Android 8.0（API 26）及以上，arm64-v8a 或 x86_64。首次启动会把内置词典与模型解压到应用私有目录（约 290 MB），建议预留 1 GB 空间；若下载全部声库，另需约 1.65 GB。

首次打开进入九页引导：选择语言与外观、接受使用条款、按需导入旧设置、确认内置声库、调好朗读声音，然后进入主界面。引导可在设置页重跑。

> 换签名版本（测试包转正式包、或来自其他构建渠道）需先卸载：Android 不允许同包名换签名覆盖安装。应用内自动更新使用同一证书，可直接覆盖。

## 使用

### 朗读

对话页是主界面。底部输入框写一条消息并「发送」，生成一张卡片；卡片顶部可为该条消息单独指定声库，正文可直接编辑，改完点「朗读」生效。朗读按句推进，正在读的句子高亮。

卡片上的 ⋮ 菜单提供朗读、从这句开始播放、上移、下移、删除。多选卡片后可批量叠加或覆盖整句的音高与速度，也可统一换声库。长按头像进入[韵律编辑](#韵律编辑)。

「单句合成」是更短的路径：一段文本、一次合成、一个 WAV，适合快速试听或需要一段干净音频。

### 系统朗读（TTS 引擎）

应用注册了 `TextToSpeechService`。安装后可在系统「设置 → 系统 → 文字转语音 → 首选引擎」中选择 `VOICEVOX（离线引擎）`，之后任意应用（阅读器、浏览器、笔记）的朗读按钮都走本地推理。

- 每个「角色 / 风格」都注册成一个系统 Voice，可在系统设置里直接挑音色。
- 语速 `speechRate` 映射为 `speedScale = rate / 100`（限制 0.3–2.0），音高 `pitch` 映射为 `pitchScale = log₂(pitch / 100)`（限制 ±1.0）。
- 长文本按句末标点切块（每块 60 字，最多 64 块），合成一块送一块 PCM，首字出声不必等整段。
- 部分 ROM（华为 EMUI / HarmonyOS）在保存首选引擎前会先发 `CHECK_TTS_DATA` 询问语音数据是否就绪，本应用由无界面 Activity 直接应答「已就绪」，否则设置会被回退。
- 若系统页显示「不支持中文（中国）」或「聆听示例」置灰：0.42.2 起默认音色名不再随引擎预热状态变化。升级后在系统页把首选引擎切到其他引擎再切回本应用一次；仍无效则打开设置页日志，取 `tts` 开头的若干行排查。

### 唱歌

入口在对话页菜单与设置页。钢琴卷帘上点空白加音符（默认歌词「ら」，沿用上一个音符），拖音符主体移动、拖右边缘改时长、长按弹窗修改歌词 / 音高 / 删除。

歌词必须是假名，汉字或拉丁字母会被引擎拒收。一个音符内写多个音节（空格分隔或连串假名均可）时，保存时按拍自动拆开并均分时长，余数给最后一个音，拆分前后总长不变。

走带条上的「调音」开关把手指变成铅笔：在音符上横向拖动，纵向决定相对该音符升高或降低多少半音（±12，按 1/16 拍 + 0.1 半音取整）。调音值随音符保存，导出时换算成逐帧绝对 Hz。

「音素长度」对话框（0.45.0）对选中音符设辅音倍率与元音倍率：辅音拉伸 k / s / t 段，元音拉伸演唱段，取值范围 0.2–4.0，「重置 1.0」恢复引擎默认。倍率在 `createSingFrameQuery` 之后、调音写入之前应用到帧序列，因此调音曲线仍落在正确的帧号上。

播放从画布左侧起播，滚到副歌按播放只渲染后半段；「从头播放」用于整曲试听。

### 工程文件

| 格式 | 来源 | 支持 |
| --- | --- | --- |
| `.vvmproj` | 本应用自有格式 | 完整保存音符、歌手、多轨、力度、颤音、调音、逐音素倍率，往返无损 |
| `.vvproj` | VOICEVOX 编辑器 | 读写朗读与歌唱轨道；导入时保留每个 mora 的明细，导出优先 |
| `.ustx` | OpenUtau | 读写音符、音高、歌词、拍号、BPM、多轨；导出文件可直接在桌面 OpenUtau 打开 |
| `.ust` | UTAU | 以只读为主：按块累加还原位置，`R` / `-` 作休止，编码按 BOM → UTF-8 → Shift-JIS 降级 |

上述文件已注册 `VIEW` intent，在文件管理器中点击即可打开，三种格式共用一个入口，按扩展名分流。

### 声库

「声库」页列出全部 27 个官方包：内置包标「内置」且不可删，其余可下载、可删除。下载先写 `.part`，长度与 sha256 对上才改名，随后热加载进当前引擎。「从 GitHub 安装」用于拉取目录里没有的新包，按三条路径降级取清单（REST API → `releases.atom` → 展开的资源页），三者都失败时使用上次缓存。

### 本地 API 与 MCP

开启后在本机回环地址上提供 HTTP 服务（默认端口 8765，可选令牌），同一端口并存三套协议：

| 协议 | 前缀 | 用途 |
| --- | --- | --- |
| 官方 VOICEVOX ENGINE API | `/` | 供 VOICEVOX 生态客户端直接连接 |
| UtauTTS 外部声库协议 | `/v1/` | 让 UtauTTS 把本应用登记成「外部声库引擎」 |
| MCP（JSON-RPC 2.0） | `/mcp` | 让 MCP 客户端列出角色、取 query、合成、管理用户词典 |

字段、状态码与示例见 [docs/API.md](docs/API.md)。UtauTTS 侧若报 `Cleartext HTTP traffic to 127.0.0.1 not permitted`，是该客户端缺少 `networkSecurityConfig` 白名单，与本应用无关。

### 中文读音（实验）

内置中日对照表（26,704 字、3,365 词）让日语音库读中文：汉字转假名，再按假名发音合成，实现的是「字→音」映射，接近日本人读汉字的效果，不是标准普通话。

0.42.0 起可选「中文语调」：把普通话四声写进音高目标，并把每个音节切成独立短语、自插 60 ms 停顿，以免音高目标被同一短语内的插值抹平。默认关闭，强度 0–2，仅作用于朗读（对话、单句、系统朗读），不影响歌唱。

### 更新与备份

设置页可检查更新：同时查 GitHub Releases 与 HiWear，默认启动时每天一次，也可随时手动检查，下载源可选定 GitHub 或 HiWear，安装走系统安装器。

设置导出与导入使用同一个 JSON 文件，涵盖朗读与歌唱参数、外观、语言、默认声库、加速与更新开关；本地 API 令牌不在其中，换设备后需重新填写。

## 技术实现

| 层 | 组件 |
| --- | --- |
| Java API | `jp.hiroshiba.voicevoxcore.blocking.*`：`Onnxruntime` / `OpenJtalk` / `Synthesizer` / `VoiceModelFile` |
| JNI + core | `libvoicevox_core_java_api.so`，随官方 AAR 打包（arm64-v8a / x86_64） |
| 推理后端 | `libvoicevox_onnxruntime.so`（VOICEVOX 自建版 1.17.3） |
| 数据 | `open_jtalk_dic_utf_8-1.11` 与 `*.vvm`，置于 assets，首次启动解压到私有目录 |

官方自 0.16 起同时发布 Java / Kotlin 绑定与 Android AAR，并在 `Dll.loadLibrary()` 中显式支持 ART，因此这条路径为上游认可。工程重心在资产落盘、生命周期、合成调度与界面，而非重写 native 层。

三个必须绕开的硬约束：

1. **0.17 的 `.vvm` 是 vv-bin 量化格式**，微软版 `onnxruntime-android` 无法加载，必须使用 VOICEVOX 自建的 `voicevox_onnxruntime`。
2. **ORT 版本窗口是硬约束**：`LIB_MIN_REQUIRED_MINOR_VERSION = 17`、`MAX_SUPPORTED_MINOR_VERSION = 29`，自建版只发布到 1.17.3，落在下沿但可用。
3. **Android 上只接受真实文件路径**：`OpenJtalk(字典目录)` 与 `VoiceModelFile(path)` 不接受 assets 条目，必须先解压；`OpenJtalk.useUserDict()` 还要求先设 `TMPDIR`。100 MB 的 `sys.dic` 需用 1 MB 缓冲拷贝，否则首次启动明显变慢。

合成是串行的（单引擎单实例，界面与 TTS 服务共用，避免两份模型撑爆内存）。歌唱按 4096 帧分段，段界只切在音符起点，段内首尾静默压到约 1 帧；拼接时按 chunk 定位 `data` 段回填 RIFF 长度。渲染速度约为实时的 3 倍：50 秒的曲子约 17 秒出结果，5 分钟的歌约 100 秒。

## 构建

```bash
git clone https://github.com/styisme/VoicevoxAndroid.git && cd VoicevoxAndroid
tools/fetch-assets.sh                       # 拉词典、0.vvm、s0.vvm、onnxruntime
./gradlew :app:assembleDebug                # 需要 JDK 17 与 SDK 34
```

产物在 `app/build/outputs/apk/debug/`，按 ABI 分为两个包：

```bash
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
```

正式包需要仓库根目录的 `keystore.properties`（已 gitignore，格式见 `app/build.gradle.kts` 顶部注释）；没有 keystore 时构建 debug 包即可，功能一致，只是签名不同、两者不能互相覆盖。

以下资产不入库（单文件超过 GitHub 100 MB 上限），由 `fetch-assets.sh` 拉取：`app/src/main/assets/models/*.vvm`、`app/src/main/assets/dict/`、`jniLibs/*/libvoicevox_onnxruntime.so`。

### 持续集成

推送 `main` 或提交 PR 会触发 `.github/workflows/android.yml`：JDK 17 + SDK 34 → 单测 → 拉资产（带缓存）→ 打包两个 ABI → `zipalign` / `aapt2` 校验 → `tools/check-docs.sh` 与 `tools/check-legal.sh` 自检 → 上传 artifact。

签名凭据走 secrets（`ANDROID_KEYSTORE_BASE64`、`VOICEVOX_STORE_PASSWORD`、`VOICEVOX_KEY_ALIAS`、`VOICEVOX_KEY_PASSWORD`），仓库中不放 keystore。缺失时自动退回 debug 包并标记 prerelease。打 `v*` tag 会自动创建 Release 并附两个 APK 与 `SHA256SUMS.txt`。

### 自检

```bash
./gradlew --offline testReleaseUnitTest    # 单元测试（0.47.12 共 217 例）
bash tools/check-docs.sh                   # 五语文档齐备性、切换行、版本与用例数一致
bash tools/check-legal.sh <apk>            # 包内条款原文是否齐全
```

## 目录结构

```
app/src/main/java/com/styisme/voicevoxport/
├─ VoicevoxEngine.kt     引擎初始化与合成封装（ORT → OpenJtalk → Synthesizer → .vvm）
├─ VoicevoxRuntime.kt    进程级单例，界面与 TTS 服务共用
├─ Prosody.kt            韵律数据层：句界 / 声调核 / 音素长度，AudioQuery 与 .vvproj 互转
├─ VoiceEdit.kt          逐句编辑状态（音高、时长、韵律模型）
├─ MoraEditorActivity.kt 韵律编辑页
├─ AssetInstaller.kt     assets 解压到私有目录，带版本标记
├─ TtsService.kt         系统 TTS 引擎实现
├─ TtsCompat.kt          系统与引擎的握手细节（语言 / 国家码 / 占位音色）
├─ ChatActivity.kt       对话朗读页
├─ SettingsActivity.kt   设置页
├─ PianoRollView.kt      钢琴卷帘绘制与手势
├─ SongProject.kt        多轨工程模型
├─ SongScore.kt          乐谱 → 引擎 Score（含逐音素倍率）
├─ SongPhonemes.kt       歌唱逐音素长度与帧重采样
├─ SongRenderer.kt       分段渲染、缓存与拼接
├─ ProjectBinder.kt      格式识别与分发（.vvmproj / .vvproj / .ustx / .ust）
├─ LocalApiServer.kt     回环 HTTP 服务
├─ Mcp.kt                MCP（JSON-RPC 2.0）端点
├─ PresetStore.kt / UserDict.kt  预设与用户词典
└─ ZhJa.kt / ZhTone.kt   中文读音与四声语调
```

## 已知限制

- 中文只能用日语音韵读，四声语调是实验功能，效果不等同普通话。
- 歌唱依赖日语假名音系，歌词写汉字或拉丁字母会被拒收。
- 调音是逐帧 f0 偏移加逐音素倍率，没有 OpenUtau 的音素级包络与韵律标签工作流。
- 逐音素长度依赖 core 把 `Score` 的音符 id 回填到 `FramePhoneme.noteId`；若某条链路的 id 未回填，倍率静默不生效（单测只覆盖纯计算部分）。
- 切分 / 合并后的 AudioQuery 校验失败时静默回退，不弹错误提示。
- 合成串行：一条朗读请求在途时，第二条排队。
- 长歌分段后，段与段之间是极短静默而非连续波形，听感上是一帧换气。
- 官方目录固定在 core 0.17.1；更新的官方包可经「从 GitHub 安装」拉取，但目录表不会自动更新。
- `.ust` 的弯音（`PBS/PBW/PBY`）不转换，跨工具纵轴量纲不统一；一个 `.ust` 文件对应一条轨。
- 繁體中文界面的声库名来自简体译名的字符转换，日语角色名未做繁体专用转写；韩语界面使用英文角色名（官方无韩文名称）。
- 引擎端口 / 线程数 / 后台启停、声库目录自动更新尚未实现。

## 许可与署名

代码是 MIT。一个 APK 里不止有代码：

| 组件 | 条款 | 要点 |
| --- | --- | --- |
| 本项目源码 | MIT | 保留版权与许可声明 |
| `voicevox_core` | MIT（© 2021 Hiroshiba Kazuyuki） | 0.16 起为 MIT，更早版本是 LGPL |
| `voicevox_onnxruntime` | VOICEVOX ONNX Runtime 利用規約 | 非 MIT，基于 MIT 的 ONNX Runtime 另附条款 |
| Open JTalk 词典 | 修改 BSD（© 2009 奈良先端大） | 保留 `assets/dict/COPYING` |
| 音源 `.vvm` | VOICEVOX 音声モデル利用規約 | 允许随应用再分发，公开合成音频须署名 |

公开合成音频时必须写明 `VOICEVOX:角色名`，例如 `VOICEVOX:四国めたん`、`VOICEVOX:ずんだもん`、`VOICEVOX:波音リツ`；禁止反编译并公开其方法、禁止损害作者或第三方、禁止违反公序良俗，部分角色另有限制。

应用内「设置 → 许可与署名」按原文渲染 MIT、许可范围说明、第三方清单、两份 VOICEVOX 規約与词典 `COPYING`，并提供「复制署名」按钮。这些文本由构建脚本从仓库根目录复制进 `assets/legal/`，与仓库文件为同一份。

## 参与

欢迎提交 issue 与 PR。开始前请阅读 [CONTRIBUTING.md](CONTRIBUTING.md)：其中包含构建环境、代码风格、五语文案与五语文档的同步要求，以及 AI 辅助参与的披露规则（见 [AI_DISCLOSURE.md](AI_DISCLOSURE.md)）。回归样本位于 `samples/ustx/`，由 `tools/make-test-fixtures.py` 程序生成，不含他人作品。

## 版本

当前 0.47.12（`versionCode 78`）。逐版变更、修复与验证数据见 [CHANGELOG.md](CHANGELOG.md)。
