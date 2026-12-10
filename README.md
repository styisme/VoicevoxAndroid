# VOICEVOX Mobile（Android 移植版 / 0.37.0）

**简体中文** · [English](README.en.md) · [日本語](README.ja.md)

[![android](https://github.com/styisme/VoicevoxAndroid/actions/workflows/android.yml/badge.svg)](https://github.com/styisme/VoicevoxAndroid/actions/workflows/android.yml)
[![license: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![version](https://img.shields.io/badge/version-0.37.0-green.svg)](CHANGELOG.md)

把 VOICEVOX CORE 0.17.1 做成一个**全离线、纯本地推理**的安卓朗读 App。不需要 Python、不需要 VOICEVOX ENGINE、不需要联网。

**文档索引**：[**使用手册（中文 / English / 日本語 Wiki）**](https://github.com/styisme/VoicevoxAndroid/wiki) · [构建与云编译](#零仓库里有什么怎么跑起来) · [本地 API](docs/API.md) · [更新记录](CHANGELOG.md) · [参与开发](CONTRIBUTING.md) ·
[许可范围](LICENSE-SCOPE.md) · [第三方组件](THIRD-PARTY-NOTICES.md) · [条款译本](licenses/README.md) ·
[AI 参与声明](AI_DISCLOSURE.md) · [AI 开发规范](docs/AI-DEVELOPMENT-GUIDELINES.md)

> 代码是 **MIT**，但包里还塞了 VOICEVOX 的音源、VOICEVOX 自建 onnxruntime 与 Open JTalk 词典，
> 这三样**不是** MIT。哪种用途可以、怎么署名，只看 [LICENSE-SCOPE.md](LICENSE-SCOPE.md)。

- 产物：`dist/VoicevoxAndroid-0.19.0-arm64-v8a-debug.apk`（232 MB，含歌唱模型）、`dist/VoicevoxAndroid-0.19.0-x86_64-debug.apk`（模拟器用）
- 0.2.0 新增：**系统级 TTS 引擎**（在「文字转语音」里选中 VOICEVOX 后，任意应用 `speak()` 都会用本地 VOICEVOX 朗读）
- 内置音源：`0.vvm`（朗读，4 个角色共 10 个 style：四国めたん / ずんだもん / 春日部つむぎ / 雨晴はう）+ `s0.vvm`（**唱歌**，约 30 个角色，0.14.0 起内置）
- 最低系统：Android 8.0（API 26）
- 依赖：`jp.hiroshiba.voicevoxcore:voicevoxcore-android:0.17.1`（官方 AAR，JNI 已内置 core）+ `voicevox_onnxruntime 1.17.3`

## 零、仓库里有什么 / 怎么跑起来

```bash
git clone <this repo> && cd VoicevoxAndroid
tools/fetch-assets.sh      # 拉 Open JTalk 词典、0.vvm（朗读）+ s0.vvm（唱歌）、onnxruntime
./gradlew :app:assembleDebug
```

不在仓库里的东西（都被 `.gitignore` 挡了，因为单个文件超过 GitHub 100MB 上限）：

| 路径 | 体积 | 怎么来 |
| --- | --- | --- |
| `app/src/main/assets/models/*.vvm` | 181 MB | `tools/fetch-assets.sh`，或 `VVM_FILES="0.vvm s0.vvm"` |
| `app/src/main/assets/dict/` | 103 MB | 同上（open_jtalk 词典 v1.11.1） |
| `dist/*.apk` | 每份 231 MB | 自行构建，或从 Release / 网盘取 |
| `local.properties` | — | 写本机 `sdk.dir` |

第三方组件与许可见 `THIRD-PARTY-NOTICES.md`，许可边界见 `LICENSE-SCOPE.md`。

### 云编译（GitHub Actions）

推 `main` 或提 PR 会自动跑 `.github/workflows/android.yml`：装 JDK 17 + SDK 34 → 跑单元测试 →
拉音源与词典（带缓存）→ 打包 arm64-v8a 与 x86_64 → `zipalign`/`aapt2` 校验 →
`tools/check-legal.sh` 检查包内条款原文是否齐全 → 上传 artifact。

签名走 secret 注入，仓库里**不放** keystore（也从不打印口令）：

| Secret | 用途 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | release.jks 的 base64，缺失时自动退回 debug 包 |
| `VOICEVOX_STORE_PASSWORD` | keystore 口令 |
| `VOICEVOX_KEY_ALIAS` | 密钥别名（默认 `voicevox`） |
| `VOICEVOX_KEY_PASSWORD` | 密钥口令 |

打了 `v*` tag 会自动建 Release 并附 APK + `SHA256SUMS.txt`。**四个 secret 都已配置**，
所以 tag 出来的是**签名正式版**（非 prerelease）：`apksigner verify` 会打印证书，证书 SHA-256 应为
`44:56:4a:…:d6:c9`（完整值见 Release 页的 `SHA256SUMS.txt` 旁的构建日志）。

secret 缺失（例如 fork 仓库）时自动退回 **prerelease 的 debug 包**，不会混进正式版。
**签名与 debug 包不同**，从测试版换正式版必须先卸载（同包名不同签名会被系统拒绝覆盖）。

本地复现同一套校验：

```bash
bash tools/check-legal.sh dist/VoicevoxAndroid-0.19.0-arm64-v8a-debug.apk
```

`samples/ustx/` 是导入功能的回归样本（4 个，见 `UstxParseTest`），由 `tools/make-test-fixtures.py` **程序生成**——
只是音阶与和弦，不含任何他人作品的旋律或歌词，随 MIT 一起发布；`tools/ust2ustx.py` 是 UST → USTX 转换脚本（仅供自己用，
转换出来的工程不要提交）。

## 一、移植路线：为什么不用 Python，也不自己写 JNI

官方从 0.16 起就把 Java/Kotlin 绑定和 Android 版 AAR 一起发了，`Dll.loadLibrary()` 里明确判了 `java.runtime.name == "Android Runtime"`，说明这条路是官方支持的：

| 层 | 组件 | 说明 |
| --- | --- | --- |
| Java API | `jp.hiroshiba.voicevoxcore.blocking.*` | `Onnxruntime` / `OpenJtalk` / `Synthesizer` / `VoiceModelFile` |
| JNI + core | `libvoicevox_core_java_api.so` | 随 AAR 打包，arm64-v8a / x86_64 |
| 推理后端 | `libvoicevox_onnxruntime.so` | **必须用 VOICEVOX 自建版**，见下节 |
| 数据 | `open_jtalk_dic_utf_8-1.11` + `*.vvm` | 放 assets，首启解压到私有目录 |

所以本项目的工程量集中在「数据落盘 + 生命周期 + UI」，而不是重写 native 层。

## 二、三个必须踩过去的坑

**1）0.17 的 .vvm 是 vv-bin 量化格式，微软版 onnxruntime 不认**

第一次跑通时用 `com.microsoft.onnxruntime:onnxruntime-android:1.23.2`，报：

```
This ONNX Runtime does not support "vv-bin" format
(note: load/link `voicevox_onnxruntime` instead of `onnxruntime`)
```

换成 `VOICEVOX/onnxruntime-builder` 的 `voicevox_onnxruntime-android-arm64-1.17.3` 后一次通过。这条**没有官方 Android 文档明说**，最容易卡住。

**2）ORT 版本窗口是硬的**

`Onnxruntime.LIB_MIN_REQUIRED_MINOR_VERSION = 17`、`MAX_SUPPORTED_MINOR_VERSION = 29`。voicevox_onnxruntime 只构建到 1.17.3，所以落在窗口下沿但可用；再往上的官方自建版本需要自己编译。

**3）Android 上两个路径约束**

- `OpenJtalk.useUserDict()` 要求先 `Os.setenv("TMPDIR", cacheDir, true)`，否则用户词典直接炸。已在 `VoicevoxEngine.create()` 里设好。
- `OpenJtalk(字典目录)` 与 `VoiceModelFile(path)` 只吃**真实文件路径**，assets 里的条目没有路径，必须先解压到 `filesDir`。100 MB 的 `sys.dic` 用 1 MB 缓冲拷贝，否则首启会拖到十几秒。

## 三、工程结构

```
VoicevoxAndroid/
├─ app/src/main/
│  ├─ java/com/styisme/voicevoxport/
│  │  ├─ MainActivity.kt       # Toolbar + 卡片式主界面：声音参数 / 文本与断句 / 本地 API / 日志
│  │  ├─ TtsService.kt         # 系统 TTS 引擎（TextToSpeechService），任意应用可调
│  │  ├─ VoicevoxRuntime.kt    # 进程级引擎单例：界面与 TTS 服务共用，避免双份模型 OOM
│  │  ├─ VoicevoxEngine.kt     # ORT→OpenJtalk→Synthesizer→.vvm 的初始化与合成封装（合成串行）
│  │  ├─ AssetInstaller.kt     # assets 解压到 filesDir，带版本标记避免重复拷贝
│  │  ├─ WavPlayer.kt          # RIFF 解析 + AudioTrack(MODE_STATIC) 播放
│  │  ├─ LogStore.kt           # 环形日志，TTS 静默失败的排查依据
│  │  ├─ LocaleUtil.kt         # 应用内语言切换（per-app locale）
│  │  ├─ LocalApiServer.kt     # 回环 HTTP 服务：把声库以 UtauTTS 外部声库引擎协议暴露出去
│  │  ├─ EngineApiService.kt   # 该服务的前台服务（常驻通知 + 引擎预热）
│  │  ├─ SentenceSplitter.kt   # 自动断句 / 自动分行（照搬 UtauTTS 的规则）
│  │  └─ WavMux.kt             # 多段 WAV 拼接（逐句合成后合成一段）
│  ├─ jniLibs/{arm64-v8a,x86_64}/libvoicevox_onnxruntime.so
│  ├─ assets/dict/             # open_jtalk 词典
│  ├─ assets/models/0.vvm      # 音源（可自行增删）
│  ├─ assets/licenses/         # 音源与 ORT 的利用条款原文
│  ├─ res/values/               # 默认语言 = 英文
│  ├─ res/values-ja/ values-zh-rCN/   # 日文 / 简体中文
│  ├─ res/xml/locales_config.xml      # 系统「应用语言」列表
│  ├─ res/mipmap-anydpi-v26/ic_launcher.xml  # 自适应图标（底板+话筒声波+单色层）
│  ├─ res/drawable/ic_launcher_foreground.xml / _monochrome.xml
│  ├─ res/menu/main_menu.xml          # Toolbar 右侧的语言入口
│  ├─ res/colors.xml                  # 与 UtauTTS 同一套 MD3 紫
│  └─ res/xml/tts_engine.xml          # 系统 TTS 设置页的入口指向
├─ app/libs/voicevoxcore-android-0.17.1.aar   # 官方没发 Maven Central，用 flatDir 引
└─ tools/                     # SmokeTest.java（同一调用链冒烟）+ PitchProbe.java（量语速/音高映射）
```

## 四、构建

```bash
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk     # 需 platforms;android-34 + build-tools;34.0.0

./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
```

安装（真机）：

```bash
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
adb logcat -s VoicevoxEngine VoicevoxCore     # 首次解压会打日志
```

模拟器用 `app-x86_64-release.apk`（或 debug）。本地出正式包需要仓库根目录的 `keystore.properties`（已 gitignore，
格式见 `app/build.gradle.kts` 顶部注释）；拿不到 keystore 就用 debug 包，功能一样，只是签名不同、不能互相覆盖。

资产（词典 / `.vvm` / `voicevox_onnxruntime`）可用 `tools/fetch-assets.sh` 一键重拉，换版本改 `VVM_VERSION`、`ORT_VERSION` 环境变量即可。

## 五、系统级 TTS 引擎（0.2.0）

骨架照搬 UtauTTS 安卓移植版那套（`TtsService` 641 行的实现被证明能跑通），只把合成层换成 VOICEVOX。

**注册**：`AndroidManifest.xml` 里的服务必须三件套齐全，少一个就会「装上了但列表里没有」：

```xml
<service android:name=".TtsService" android:exported="true"
         android:label="@string/tts_engine_label"
         android:permission="android.permission.BIND_TTS_SERVICE">
  <intent-filter>
    <action android:name="android.intent.action.TTS_SERVICE" />
    <category android:name="android.intent.category.DEFAULT" />  <!-- 缺它不会出现在「首选引擎」 -->
  </intent-filter>
  <meta-data android:name="android.speech.tts" android:resource="@xml/tts_engine" />
</service>
```

**参数真正生效**（这是 UtauTTS 版踩过的坑：不处理会「有显示、没声音、语速无效」）：

| 系统参数 | VOICEVOX 字段 | 换算 | 实测 |
| --- | --- | --- | --- |
| `speechRate` 100/150/60 | `speedScale` | `rate / 100`（限 0.3–2.0） | 1.81s / 1.21s / 3.02s，比率正好 1.5× 与 0.6× |
| `pitch` 100/150/50 | `pitchScale` | `log2(pitch/100)`（限 ±1.0） | ±0.5 → 约 1.37× / 0.71× 基频 |

`pitchScale` 的语义不是文档写明的，是我在这里用桌面 JVM 实跑测出来的：取 ±0.5 合成纯元音、逐帧测基频，比值落在 2^±0.5 附近，所以按 `log2` 映射。负值往低调、正值往高调。

**其它几个处理**：

- 合成在独立 worker 线程，`onSynthesizeText` 立刻返回，不占 Binder 线程；
- `onCreate` 就预热引擎（解压 160 MB 资产 + 载词典/模型），否则首次 `speak` 调用方多半等不到音频就放弃；
- 长文本按句末标点切块（60 字/块，最多 64 块），边合成边 `audioAvailable` 送 PCM，首字出声不用等整段；
- 每次请求带 generation 计数，`onStop` 后旧请求在块边界直接退出，不会把过期音频灌给新请求；
- `voiceStyles` 里每个「角色/スタイル」都注册成一个系统 `Voice`（`voicevox-<styleId>`），系统设置里能直接挑音色；
- 失败一律写 `LogStore`（环形缓冲 400 行）并同步打 logcat，不再静默。

**一句实话**：VOICEVOX 的文本解析是 Open JTalk（日语规则）。`ja` 完整支持；`zh`/`en` 我也返回「可用」，否则大批只认 zh 的国产朗读应用会判定引擎不可用而直接跳过。代价是中文按日语音韵读，发音不地道——要真正读中文得接中文声库/前端，那是另一件事。

**用法**：装好后进「设置 → 系统 → 文字转语音 → 首选引擎」，选 `VOICEVOX（オフライン）`，点「聆听示例」验证；之后任意应用（阅读器、浏览器、微信读书等）的朗读按钮都会走本地推理。

## 六、多语言界面（0.3.0）

照 UtauTTS 安卓移植版那套做的，用的是同样的机制，不自己造轮子：

| 层次 | UtauTTS | 本工程 |
|---|---|---|
| 切换 API | `AppCompatDelegate.setApplicationLocales()` | 同（`LocaleUtil.kt`） |
| 资源布局 | 默认英 / `values-ja` / `values-zh-rCN` | 同 |
| 系统「应用语言」 | `res/xml/locales_config.xml` | 同，列 `en` / `zh-CN` / `ja` |
| API<33 持久化 | `AppLocalesMetadataHolderService` + `autoStoreLocales=true` | 同 |
| 入口 | 设置页的语言项 | 主界面右上「语言」按钮 → PopupMenu |

要点：

- 默认资源是**英文**，不是日文。理由和 UtauTTS 一样：系统语言不在三语之内时回退到英文，读得懂的人最多。
- `LocaleUtil.apply("")` 表示跟随系统；`current()` 把 `toLanguageTags()` 的前缀归一到 `zh-CN` / `ja` / `en`，`zh-Hans-CN`、`zh-TW` 这类都会被收敛到 `zh-CN`。
- 切换后 AppCompat 会重建 Activity。引擎是 `VoicevoxRuntime` 的进程级单例，**不会**因此重读 160MB 资产，只是换一套文案。
- 技术日志（`LogStore` 里的 `asset` / `tts` / `ui` 行）统一改成英文，不跟着界面语言走。日志是给排查用的，混着三种语言反而难读；界面文案则全部进了 `strings.xml`，Kotlin 里不再有硬编码的用户可见字符串。
- 系统 TTS 引擎名也做了本地化（`tts_engine_label`：`VOICEVOX (Offline)` / `VOICEVOX（オフライン）` / `VOICEVOX（离线引擎）`），因为这个名字是系统设置界面直接读资源取的。

## 七、外部声库引擎：把声库提供给 UtauTTS（0.5.0）

**方向纠正**：0.4.0 做的是「本 App 去调 UtauTTS 的本地 API」，方向反了。
UtauTTS 的设计是——第三方软件在**本机端口上提供自己的声库**，UtauTTS 把它登记进「外部声库引擎」，
之后在 UtauTTS 里选声库、编辑、断句，合成交给第三方。所以这里要做的，是**本 App 当服务端**。

0.4.0 的客户端代码（`ExternalEngine.kt`）与其界面卡片已整体删除，不留两套相反方向互相打架。

### 对端要求的最小接口（读 UtauTTS 的 `ExternalEngineClient` / `ExternalEngines.toLocalBank` 得出）

| 端点 | 用途 |
|---|---|
| `GET /v1/health` | 「添加引擎」时探测；返回 200 且 `ok` 不为 false 即通过 |
| `GET /v1/voicebanks` | 声库清单，每项 `id` / `name` / `language` / `phonemizers[]` / `sample_rate` / `description`（`icon_url`、`portrait_url` 可选） |
| `POST /v1/synthesize` | 返回 WAV 字节（`Content-Type: audio/wav`），长度必须 > 44 |

UtauTTS 发来的合成请求字段：`text` / `reading` / `voicebank_id` / `language` / `phonemizer` / `settings` /
`mora_durations_ms` / `pitch_offset_cent` / `api_version` / `client`。

### 本 App 的实现

| 文件 | 作用 |
|---|---|
| `LocalApiServer.kt` | 回环 HTTP 服务（`ServerSocket` + 手写 HTTP/1.1，`Connection: close`），四个端点 + `GET /` 说明页 |
| `EngineApiService.kt` | 前台服务，常驻通知；启动时顺带预热引擎，避免第一个请求等 160MB 资产 |
| `ApiPrefs` | 端口（默认 8765）/ 令牌 / 开关 |
| 主界面「本地 API」卡片 | 开关、端口、令牌、复制地址、打开 UtauTTS、实时状态（端口 · 声库数 · 请求数） |

- 声库粒度 = VOICEVOX 的 style（`id` 就是 styleId 的十进制串），名字直接用 `角色 / 风格` 标签。
- `settings.mora_duration_ms` → `speedScale = 150 / mora_duration_ms`（限 0.3–2.0）；
  `settings.intonation_strength` → `intonationScale`，直传。
- `mora_durations_ms` / `manual_pitch` **如实忽略**并在日志记一笔：Open JTalk 前端不接受外部音节时序。
- `pitch_offset_cent` 目前不参与（UtauTTS 的 settings 里也不带音高），保持 1.0。

### ⚠️ 装上去连不上的原因（不在本 App，在 UtauTTS）

截图里的 `Cleartext HTTP traffic to 127.0.0.1 not permitted` 是 **UtauTTS 自己**抛的：
它 `targetSdk = 35`，manifest 里既没有 `usesCleartextTraffic` 也没有 `networkSecurityConfig`，
从 Android 9 起系统默认禁止明文 HTTP——**连 127.0.0.1 也禁**。它的 `ExternalEngineClient` 走的正是 `http://`，
所以「外部声库引擎」这个功能在它当前发布版上必然失败（与提供方是谁无关）。

对 UtauTTS 侧的修法（两处，加完即可，不改任何业务逻辑）：

1. 新建 `android/app/src/main/res/xml/network_security_config.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<network-security-config>
    <!-- 只给回环放行明文；其余域名保持默认禁止 -->
    <domain-config cleartextTrafficPermitted="true">
        <domain includeSubdomains="false">127.0.0.1</domain>
        <domain includeSubdomains="false">localhost</domain>
    </domain-config>
</network-security-config>
```

2. `android/app/src/main/AndroidManifest.xml` 的 `<application>` 上加
   `android:networkSecurityConfig="@xml/network_security_config"`。

## 七之二、界面重做、图标、自动断句与自动分行（0.5.0）

### 图标

`res/mipmap-anydpi-v26/ic_launcher.xml`（自适应图标：底板 `#101A24` + 话筒与声波前景 + Android 13 单色层）。
纯 vector，无位图，所以任何 dpi 都清晰，也不用为各密度准备多套 PNG。`roundIcon` 同款。

### 界面

按 UtauTTS 安卓移植版的骨架重排，不再是一个竖着堆控件的长页面：

- `CoordinatorLayout` + `AppBarLayout` + `MaterialToolbar`（右侧放语言切换，对应它的 `main_menu`）
- `NestedScrollView` + `Widget.Material3.CardView.Filled` 卡片
- 输入控件统一 `Widget.Material3.TextInputLayout.OutlinedBox(.ExposedDropdownMenu)`，
  角色选择从 `Spinner` 换成 `MaterialAutoCompleteTextView` 下拉
- 按钮分三档：主操作 `Button`、次操作 `TonalButton`、弱操作 `TextButton`
- 配色换成 UtauTTS 那套 MD3 紫（`#6750A4`），两个 App 摆一起是同一个观感

### 自动断句

`SentenceSplitter.kt` 从 UtauTTS 的 `SentenceSplitter.java` 原样移植（规则一字未改）：

1. 换行一律断开；
2. 句末标点 `。！？；…!?;` 后断开，英文句点只在「后面是空白/结尾」时算句末（`3.5`、`example.com` 不会被切开）；
3. 单句超过 48 字，在最近的顿号/逗号/空格/冒号处再切一刀。

打开「自动断句」后，合成变成**逐句合成 + 拼接**：每句单独送进引擎（Open JTalk 对超长句的语调判断本来就不稳），
`WavMux.concat()` 把多段 WAV 的 `data` 块拼成一段（`fmt` 不一致直接报错而不是产出噪声），
进度栏会显示「合成中 3 / 7：……」这类状态。

### 自动分行

`wrapAtSentenceEnds()`：只在每个句末标点后补 `\n`，不动任何原有字符。
连续标点（「！？」「……」）只在末尾补一次，已经有换行的位置不重复补。
这个按钮改的是输入框内容本身，方便你手工再调腔调。

## 七之三、对话页面（0.6.0 起，0.7.0 按 UtauTTS 原版重做）

启动页从「合成设置」换成对话页，设置页降为二级页面（右上角齿轮进入，带返回箭头）。

**0.6.0 第一版做成了聊天气泡流，跟 UtauTTS 的观感差得远**：原版其实是「一条消息一张卡片」，卡片里自带本条声库下拉、可编辑正文、状态行、朗读按钮和 ⋮ 菜单。0.7.0 按原版 `res/layout/item_chat_card.xml` 重新贴了一遍：

| 区域 | 实现 |
| --- | --- |
| 顶部 | 声库下拉，hint「本条消息使用的声库」；下面一行状态（「已恢复 N 条。」「已导入 N 句」这类） |
| 卡片头 | 44dp 圆形头像 + `Dense.ExposedDropdownMenu` 声库下拉 + ⋮ 菜单 |
| 卡片正文 | `TextInputEditText` 无边框、`BodyLarge`、最多 8 行、可选中；改字立刻标「已修改，点朗读生效」 |
| 卡片脚 | 状态行（待朗读 / 1/3 合成中… / 1/3 朗读中… / 朗读）+「朗读」文字按钮 |
| 卡片菜单 | 朗读、从这句开始播放、上移、下移、删除 |
| 底部 | 多行输入框（最多 4 行）+「停止」+「发送」 |

**唯一的替代**：UtauTTS 卡片左侧和背景是声库立绘，本工程没有随包的立绘资源，改成「角色首字 + 每个角色固定一种浅色圆片」，背景用一层极淡的纵向渐变（`bg_chat_gradient.xml`）。要真立绘就得另找画师或按各角色利用规约取图，那是资源问题不是代码问题。

播放规则仍是原版那套：`Synthesis → MediaPlayer.onCompletion → 下一句`，一条卡片内部若还有多句就继续按句推进；`generation` 计数负责作废被打断的在途结果。

**草稿持久化**：每次增删改都把 `{text, style}` 列表写进 `filesDir/chat_draft.json`（worker 线程写），下次进来自动恢复并在状态行显示「已恢复 N 条。」。清空对话会同时清草稿。

## 七之四、`.vvproj` 导入 / 导出（0.7.0）

`.vvproj` 是 VOICEVOX 编辑器的工程文件，UTF-8 JSON：`{appVersion, talk:{audioKeys,audioItems}, song:{...}}`，每条 `audioItem` 是 `{text, voice:{engineId,speakerId,styleId}, query:{accentPhrases,...}}`。本工程只处理 talk 轨道，不碰 song。

- **导出**（⋮ → 导出 .vvproj，走 SAF `CreateDocument`，不申请存储权限）：每张卡片用 `VoicevoxEngine.createQuery()` 让引擎现解析一次，把真实 AudioQuery 序列化进 `query`——所以编辑器打开后 mora 时长、音高曲线都是引擎算出来的原始结果，不是我们这边瞎写。单句解析失败只跳过该句并记日志，其余照常导出。文件名 `voicevox-chat-<时间戳>.vvproj`。
- **导入**（⋮ → 导入 .vvproj，`OpenDocument`，`*/*`）：兼容 `talk.*` 与老版本顶层 `audioKeys/audioItems` 两种结构；按 `voice.styleId` 尽量还原成同名风格（找不到就落到当前选中风格），逐条建卡片并写草稿。打不开的空句计为 skipped，状态行给「已导入 N 句（跳过 M 条空句）」。
- 说明白的一点：导入时**只用文本 + styleId + 语速/音高/抑扬/音量四个系数**，逐 mora 时长与音高点位不复原——VOICEVOX CORE 的 Java 绑定没有「按给定 query 合成」以外的手动 mora 编辑接口，强行还原也没有意义。导出侧是完整的，因为 query 由引擎自己生成。

## 七之五、全声库按需下载 + 名字本地化（0.8.0）

### 为什么不是「全部打包」

官方 `voicevox_vvm` 0.17.1 的 talk 包共 **27 个 `.vvm`、53 个角色、138 个 style、约 1.65 GB**
（歌唱用的 `s0.vvm` 不含在内，本移植只做 talk）。1.65GB 打进 APK 既不现实，也没人愿意从 CDN 拖。

所以：**目录内置 + 按包按需下载**。

- `VoiceCatalog.kt` 是完整目录，**不是手抄的**：从每个 `.vvm` 的 zip 头里用 HTTP Range 只取前 128KB，
  读出 `metas.json`（zip 内为 STORED 存储，明文可读）后生成的。换版本重新生成即可。
- 随包只带 `0.vvm`（59MB，含 四国めたん / ずんだもん / 春日部紬 / 雨晴はう 共 10 style），
  作为兜底：没有它首次启动引擎起不来，所以声库页里它标「内置」且不可删。
- 其余 26 个包在「声库」页（`VoicebankActivity`）逐个下载到
  `filesDir/voicevox/models/`，地址是
  `https://github.com/VOICEVOX/voicevox_vvm/releases/download/0.17.1/<key>.vvm`。
- 下载先写 `.part`，长度校验通过才改名；下完 **立刻热加载** 进正在跑的引擎（`VoicevoxEngine.loadModel`），
  回对话页 `onResume` 自动刷新下拉框，不用重启。

### 名字本地化

VOICEVOX 没有官方中/英文名字（`VoiceCatalog` 里的四张表：角色 × 中/英、风格 × 中/英）：

- 界面语言 **日语** → 显示原文（`ずんだもん / ノーマル`）
- **中文** → 采用**萌娘百科**的译名：`俊达萌 / 普通`、`春日部䌷 / 傲娇`、`四国玫碳`、`九州宇宙`、
  `模型娘饼子`、`猫使R`、`栗田栗子`、`IL碳`；萌娘自己也没给中文名的（`中部つるぎ`、`ぞん子`、
  `暁記ミタマ`、`ユーレイちゃん`、`ちび式じい`）保持日文原名，不做自创音译
- **英文** → 罗马字/意译：`Zundamon / Normal`、`Kasukabe Tsumugi / Tsundere`
- 表里没有的名字**回落到引擎返回的原文**，不会出现空串。

语言来源是 `LocaleUtil.displayLanguage()`：手动选的语言优先，`AUTO` 时跟系统语言（中文→zh、日语→ja、其余→en）。

### 卡片绑定方式改了

以前卡片记的是「声库在列表里的下标」，一旦下载了新包、列表变长，下标就会指到别人。
0.8.0 改成每个卡片、以及 `UiPrefs` 都存 **styleId**（如 `3` = ずんだもん/ノーマル），styleId 全目录唯一且固定，
旧草稿里存的 `style` 字段本来也是 styleId，所以向后兼容。

## 七之六、连续播放 / 导出全部音频（0.8.0）

- **连续播放**（菜单「连续播放」）：把所有非空卡片压进 `queue` 后逐张朗读，跳过空卡片；
  朗读中再点会从第一张重来（`generation` 递增作废在途结果）。
- **导出全部音频**（菜单「导出全部音频」）：走 SAF `CreateDocument("application/zip")`，
  每张卡片内部仍按 `SentenceSplitter` 逐句合成、`WavMux` 拼成一个 WAV，
  用 `ZipOutputStream` 打成 `01_<前16字>.wav` 这样的 zip，一次交付整段对话的音频。
  条目名会把 `\ / : * ? " < > |` 与空白替换成 `_`，避免解压时跨平台炸掉。

## 七之七、朗读时自动追踪（0.9.0，移植自 UtauTTS 的 auto_follow）

原版 UtauTTS 里这项叫「朗读时自动追踪」，行为就是「自动翻页」：读到哪张卡片，就把那张卡滚到眼前，
并把正在读的那一句加一层淡黄底色；用户自己往上翻回看时，2.5 秒内不抢滚动，只在后台换高亮。

移植点（对应 `ChatActivity.java` 的 `followCard` / `setActiveCard` / `highlightSentence` / `scrollCardIntoView`）：

- **开关**：⋮ 菜单「朗读时自动追踪」（checkable），持久化在 `ui_prefs` 的 `auto_follow`，默认开。
- **描边**：正在朗读的 `MaterialCardView` 设 `strokeWidth=2dp`、`strokeColor=#6750A4`，其余恢复 0；
  只有描边，不动背景色，所以卡片看起来仍是 Filled 样式。
- **句高亮**：`SentenceSplitter` 会 trim，所以不能按长度累加定位，改为按顺序 `indexOf` 往后续推
  （`sentenceRange`）；找不到就放弃高亮，宁可不画。
- **避让**：`chatScroll.setOnTouchListener` 只记 `ACTION_DOWN/MOVE` 的时间戳、返回 `false` 不消费事件，
  2.5 秒内的滚动请求直接丢弃。
- **滚动**：卡片已完整可见就什么都不做，否则 `smoothScrollTo(top - 12dp)`，不会把卡片顶到屏幕最上沿。
- **时机**：`beginCard` 先滚一次（避免长对话里「滚到底」把正在读的卡顶出去）、`playFile` 每播一句追一次、
  `finishCard`/`finishConversation`/`stopAll` 收掉描边与底色。

## 七之八、单句合成与设置分离（0.10.0）

原来一页 `MainActivity`（标题「合成设置」）同时装了「一句话 → WAV」和「本地 API / 端口 / 令牌 / 语言 / 日志」，
两类东西的刷新时机完全不同：合成只关心引擎是否就绪，设置关心端口、连接数、语言。0.10.0 拆成两页：

| 页面 | 类 | 内容 | 进入方式 |
| --- | --- | --- | --- |
| 单句合成 | `MainActivity` | 声库下拉 + 速度/音高/语调 + 文本框 + 断句开关/自动分行 + 合成并播放 / 导出 WAV + 进度/状态 | 对话页 ⋮ →「单句合成」 |
| 设置 | `SettingsActivity`（新） | 本地 API（开关、端口、令牌、复制地址、打开 UtauTTS、自检、状态行） + 声库 / 界面语言 / 单句合成三个入口 + 日志 | 对话页齿轮、设置页里互相跳 |

- 布局拆成 `activity_main.xml`（只剩合成相关）和新的 `activity_settings.xml`；`main_menu.xml` 删除
  （合成页不再需要菜单，配置项都在设置页）。
- 语言切换从合成页菜单搬到设置页（`btnLanguage`，显示「界面语言：中文」并弹 `PopupMenu`），
  对话页菜单里的那一项保留，两处都改 `LocaleUtil`，效果一致。
- API 的自检、连接数、每秒状态刷新原样搬到设置页，逻辑未改（`api_status_on` 仍是 4 个参数）。

## 七之九、绿色主题 + 整套系统朗读（0.11.0）

### 主题色

MD3 调色板从紫换成绿，色相跟官方图标底色 `#A5D4AD` 同一族：主色 `#2E6B45`、
容器 `#B0F1C6`、`onPrimaryContainer #06210F`、surface `#F7FBF4`。
对话页里原本硬编码的两处紫色（朗读卡片描边、头像文字）改成读 `R.color.md_primary` /
`md_on_primary_container`，之后换主题只改 `colors.xml`。

### 系统朗读：把 UtauTTS 那套 TTS 设置整套搬过来

原版 UtauTTS 的 TTS 能力分两块：`TtsService`（TextToSpeechService 实现）与
`SynthSettings` + 设置页里的四张卡片。0.11.0 两块都补齐：

- `TtsPrefs`：字段、默认值（mora 120 / pause 180 / lead 0 / intonation 4.0）、范围、
  SharedPreferences 键名全部照 `SynthSettings`，两边默认听感一致。
- `VoicevoxEngine.synthesizeForTts()`：把每一项真的落到 `AudioQuery`（不是摆设）：

| 设置 | VOICEVOX 落点 |
| --- | --- |
| mora 音节长度 | 等比缩放每个 `mora.vowelLength`（`consonantLength` 同比） |
| pause 句间停顿 | 每个 `accentPhrase.pauseMora.vowelLength`，末句写 `postPhonemeLength` |
| lead 前置静音 | `prePhonemeLength` |
| intonation 语调 | `intonationScale = intonation / 4`（4.00 = 中性） |
| boundary 边界声调 | 关闭时清 `isInterrogative`，句尾不上扬 |
| stretch 拉伸适配 | 开：本层改 mora 时长 + `speedScale=1`；关：交给 `speedScale` |
| pauseContext 停顿上下文 | 开：疑问句 1.3×、首句 0.9×；关：统一基准 |
| timingWarp 时域弯曲 | 开：按原节奏等比缩放；关：所有 mora 等长（机械但可控） |
| microProsody 微观韵律 | 按序号哈希给每个 mora 加 ±3% 音高抖动，同句结果稳定 |

`TtsService` 也改成走这条路径：音色优先级「系统 Voice > 设置页选的声库 > 引擎第一个 style」，
语速乘到 mora 与停顿上（对应 UtauTTS 的 `scaledSettings`），音高仍走 `pitchScale`。

### 界面

新增 `TtsSettingsActivity`（设置页 →「系统朗读」），卡片顺序与原版一致：
系统朗读（声库下拉 + 打开系统 TTS 设置 + **试听**）→ 时长（三个滑块）→ 语调（滑块 + 两个开关）
→ 波形（三个开关）→ 恢复默认。试听会按当前参数现合成一句并直接播放，改完立刻能听差别。

### 桌面验证（真跑过，不是推测）

`.work/dl/ttsmap/TtsMapTest.java` 在 JVM 上用同一套改写逻辑跑 0.vvm：

```
[base]   bytes=241196 phrases=7
[mapped] bytes=276524 mora120=5.76s base=5.024s
[slow]   23.381s        # mora 600ms
[flat]   6.571s         # timingWarp 关闭、等长
```

结论：这些字段确实可写、改写后 synthesis 不报校验错误、时长真的跟着变（同一句话 5.0s → 23.4s）。

## 七之十、逐音节编辑 + 批量编辑（0.12.0，移植 UtauTTS 的编辑器）

### 入口

对话卡片上**长按声库头像**即进编辑器（对应 UtauTTS `ChatActivity` 的 `avatar.setOnLongClickListener → openEditor`）；⋮ 菜单里另有「逐音节编辑…」「批量编辑…」两项，长按与菜单走同一个页面。

### 为什么不搬钢琴卷帘

UtauTTS 的编辑器是自绘钢琴卷帘，改的是它 Go 引擎里逐音节的 cents 数组与毫秒时长。VOICEVOX 的编辑单元同样是 mora，但数据源是 `AudioQuery`，能直接写的字段是：

| 字段 | 含义 | 本工程的改法 |
| --- | --- | --- |
| `Mora.pitch` | **对数音高**（ln Hz；实测 300 Hz ≈ 5.70，0 = 无声化） | 升 n 个半音 = `pitch + n·ln2/12` |
| `Mora.vowelLength` | 元音段长度（秒） | 乘时长倍率 |
| `Mora.consonantLength` | 辅音段长度（秒，可为 null） | 同比乘 |

所以界面做成「音节条 + 选中音节两个滑块（音高音分 / 时长倍率）+ 整句两个滑块（移调半音 / 时间轴）」，语义与钢琴卷帘一一对应，但不引入自绘曲线那一套。

### 一个必须记住的坑：对数域要加法，不是乘法

第一版把「升 n 个半音」写成 `pitch * 2^(n/12)`（想着「乘比例就是升音」），桌面一跑就露馅：354 Hz 的音节抬 6 个半音算出 **4039 Hz**。因为 `pitch` 存的不是 Hz 而是 ln(Hz)，乘比例等于把对数也乘一遍，跑成指数级。正确写法是加 `n·ln2/12`，同一音节改成加法后是 501.9 Hz（= 354 × 1.414），符合预期。

同时：`pitch == 0.0` 的音节是**无声化**音节，一律跳过，不能被抬成浊音。改完 clamp 到 `[2.0, 9.0]`（约 7 Hz ~ 8 kHz），防止连推两次滑块把值堆到非法区间。

### 编辑过的卡片必须整句合成

逐音节下标是按**整句**的 `AudioQuery` 编的，若这条卡片仍走自动断句，下标会与分句后的 query 错位。因此 `VoiceEdit.isEdited` 为真时，`beginCard` 的 `sentences` 直接退化成 `[card.text]`（UtauTTS 那边也是同一条规矩）。导出音频、导出 `.vvproj` 同样按整句、按编辑后的曲线走。

### 批量编辑（UtauTTS 没有的功能）

勾选若干卡片后：短按「应用」= 在各自现有值上**叠加**（0 半音 / ×1.00 即无变化），长按「应用」= **覆盖**成滑块值；可选统一替换声库；另有「清空编辑」把选中卡片恢复成引擎自动韵律。逐音节偏移只跟着原卡片走，「应用到全部卡片」也只广播整句级的两个值。

### 草稿与兼容

`chat_draft.json` 每条多存 `pitch` / `scale` / `mora_pitch` / `mora_length`，老草稿缺这些键时按 `0 / 1.0 / 空表` 回落，不会因为字段缺失读不出来。

### 桌面验证

`.work/dl/ttsmap/EditTest.java`（与 `applyEdit` 同构）在 JVM 上跑 0.vvm：

```
[base]   5.024s
[edited] 5.067s      # 第 2 音节 +6 半音、×1.6 时长；该音节 354 → 501.9 Hz、0.100 → 0.114s
[whole]  7.115s      # 整句 +5 半音、×1.5
```

## 七之十一、从 GitHub 官方仓库装声库（0.13.0）

### 为什么还要一层「仓库」

`VoiceCatalog` 是**编译期**写死的 0.17.1 目录（27 个包），好处是离线能列全、体积/角色名都对；坏处是官方一发改版、或表里没有的包（未来新角色）就装不上。所以新增 `VoicebankSource` 在运行时读 `github.com/VOICEVOX/voicevox_vvm`。

### 三条取数路径，按顺序降级

| 路径 | 地址 | 给什么 | 限制 |
| --- | --- | --- | --- |
| GitHub REST API | `api.github.com/repos/VOICEVOX/voicevox_vvm/releases`、`/releases/tags/<tag>` | tag、`size`（精确字节）、`digest`（`sha256:`） | 未登录同一出口 IP 60 次/小时，实测会被限流 |
| releases.atom | `github.com/.../releases.atom` | 只给 tag 与时间 | 无鉴权、不限流 |
| expanded_assets 页面 | `github.com/.../releases/expanded_assets/<tag>` | 该 tag 的资源行：文件名、`sha256:`、展示用大小（**按 1024 进制**） | 要按 HTML 解析，结构变则退缓存 |

三者都失败时用 `filesDir/github/` 下的缓存（`releases.json`、`assets-<tag>.json`），离线也能看到上次的清单。

### 下载：续传 + sha256 + 热加载

- `.part` 文件存在就从它的长度发 `Range:`；服务器返回 206 就接着写，返回 200 就清空重下（`VoicebankStore.downloadAsset`）。
- 官方资产带 `sha256:` 时，下载完先算摘要比对，不一致直接删文件并报错。
- 大小兜底：不足声明长度 1KB 以上算失败；进度百分比优先用服务器 `Content-Length`，因为页面上的「56.6 MB」是四舍五入的展示值。
- 校验通过才 `.part → 正式名`，然后 `load()` 热加载进当前引擎，不用重启。

实测（本机 curl）：`Range: 0-1048575` 返回 `206 / bytes 0-1048575/59308488`；整包下载后 `sha256` 与页面上的 `sha256:ecd35374…` 完全一致，说明官方清单里的摘要可用。

### 界面

声库页右上角新增「从 GitHub 安装…」，进 `GithubVoicebankActivity`：顶部下拉选版本（默认最新，可点「刷新」强制联网），下面一行一个 `.vvm`（已知包显示角色名，未知包显示文件名；歌唱用的 `s*.vvm` 标注「唱歌用」（0.14.0 起 `s0.vvm` 已内置）），按钮是「下载 / 重新安装」。装完回到声库页，不在目录表里的包会出现在「其他已安装」一段里，可删。

## 七之十二、唱歌（0.14.0，参照 OpenUtau 的钢琴卷帘）

说在前面：**官方开源的 VOICEVOX 本来没有唱歌**。VOICEVOX 编辑器只有朗读（`createAudioQuery` / `synthesis`），VOCALOID 式的歌唱是 `voicevox_core` 在 0.16 之后才补的接口，UI 一直没跟上；真正的钢琴卷帘是 OpenUtau（同样基于 voicevox_core）和 VOICEVOX 自家的 `voicevox_song`（未开源）。所以这一版的 UI 学 OpenUtau 手机端，引擎走 voicevox_core 的 singing 接口。

### 引擎侧的两个关键词：教师与歌手

歌唱链路是两步，两步用的 style **不是同一个**：

```
Score（音符 + 假名歌词） --createSingFrameAudioQuery(teacherStyle)--> FrameAudioQuery
FrameAudioQuery          --frameSynthesis(singerStyle)-------------> WAV
```

- 「教师」负责把乐谱写出来（`sing` 或 `singing_teacher` 类型）。官方 `s0.vvm` 里只有**波音リツ ノーマル（6000）**是 `sing`。
- 「歌手」负责出声（`frame_decode` 类型）。`s0.vvm` 里 3002 四国めたん〜3074 琴詠ニア 等几十个都能唱。
- 试过拿 `3002` 当教师：`StyleNotFoundException`，报错文案里明确写着只接受 `[singing_teacher, sing]`。
- `0.vvm` 的 style 全是 `streaming_talk`，一个都唱不了——所以唱歌必须装 `s0.vvm`，这就是它内置进 APK、APK 从 97 MB 涨到 231 MB 的原因。

### 帧率（实测，不是查文档）

`4200` 帧的输出是 `44.800` 秒，`f0` 数组长度也正好等于帧数：

```
1 帧 = 256 采样 @24kHz = 10.6667 ms，93.75 帧/秒
```

换算出 `SECONDS_PER_FRAME = 256.0 / 24000.0`，`SongScore.framesOf(tick)` 就按它取整。

### 一个必须守住的约束：首尾必须是休止

`Score.validate()` 会拒绝三种乐谱：不以休止开头、不以休止结尾、音符之间有缝。所以 `SongScore.toEngineScore()` 要做三件事：

1. 第一个音之前至少补 `max(间隙, 0.05s)` 的静默；
2. 相邻音符的空隙一律补成休止（不足一帧按一帧算，否则引擎认为不连续）；
3. 末尾再补 `0.05s` 休止；
4. 顺手把 USTX 的 `+`（延长记号）并进前一个同音高音符。

桌面复刻同一套算法验证（`.work/dl/ttsmap/SongDemo.java`）：6 个音 `ドレミファソら`、120 BPM、4/4，生成 8 个引擎音符（休止 5 帧 + 6×47 帧 + 尾休止 5 帧 = 292 帧），`createSingFrameAudioQuery(6000)` 通过、`frameSynthesis(3002)` 输出 149548 B / 24 kHz / 单声道 / **3.115 秒**，与 292 帧 × 10.667 ms 完全吻合。

### 界面（学 OpenUtau 手机端）

`SongActivity`：顶部工具栏 + 歌手下拉 + BPM 输入 + 一行操作提示，中间是 `PianoRollView` 钢琴卷帘，底部走带条（演唱 / 停止 / 状态 / 缩放）。

卷帘的几个数字：键盘宽 46 dp、音域 MIDI 24–108、键高 34 dp、一拍默认 96 px（可缩放 0.25×–4×）。

手势照 OpenUtau 的习惯：

| 操作 | 结果 |
| --- | --- |
| 点空白 | 在最近的 1/16 拍位置加一个音符，歌词沿用上一个音符（默认「ら」） |
| 拖音符主体 | 移动位置（横向吸附 1/16 拍，纵向吸附半音） |
| 拖音符右边缘 | 改时长（最短 1/16 拍） |
| 长按音符 | 弹窗改歌词 / 音高 / 删除 |

拖动用的是「按下时记住原值 + 总位移」，不是每帧累加，避免手指抖动把音符甩出去。

歌词只接受**假名**（`Kana.isSingable`）：`SongNote.lyric` 存平假名，送给引擎前 `Kana.toKana()` 转片假名——`voicevox_core` 的歌唱模型要的是片假名，写汉字或英文都会报解析失败。

### 导入导出（`.ustx` / `.ust` / `.vvproj`）

三个格式都按官方 schema 手写读写，没引 YAML 库（USTX 只用得到很窄的一段 YAML）。

`.ustx`（OpenUtau）：

```
ustx_version / resolution: 480
tempos[{position,bpm}] / time_signatures[{bar_position,beat_per_bar,beat_unit}]
tracks[]{singer, phonemizer, track_name, mute, solo, volume, pan}
voice_parts[]{position, duration, track_no, notes[]{position, duration, tone, lyric, pitch}}
```

键名有**两套**：OpenUtau 自己写盘用 snake_case（`voice_parts` / `track_name`），C# 属性名是 camelCase（`voiceParts` / `TrackName`）。0.22.1 起 `UstxFile.parse` 先去 `_`/空格再比小写，两套都认（0.22.0 只认后者，导入真工程必抛 `no note found in .ustx`）。列表项按缩进判：OpenUtau 的 part 顶格（0 格）、音符 2 格，早期本工程导出的 part 2 格、音符 6 格，两者都要吃得下。歌词里 `+` 保留给 `toEngineScore()` 合并；解析不了的行计入 `skipped` 并提示。`UstxFile.build` 输出的是 **OpenUtau 原版键名**，电脑上能直接打开（singer 留空，OpenUtau 会走 `USinger.CreateMissing()` 自己找音源）。

`.ust`（UTAU 老工程，0.23.0）：

```
[#SETTING] Tempo=164.00 ...
[#0001] Length=240 / Lyric=た / NoteNum=70
```

UST 里**没有 position 字段**：第 n 个音的位置 = 前面所有 `Length` 之和，所以 `UstFile.parse` 按块顺序累加。`Lyric=R`（有的工具写 `-`）是休止——位置照旧推进、不产音符，导入后自动是静音；`を → お / ゐ → い / ゑ → え` 归一（VOICEVOX 的乐谱不收「ヲ」）；`PBS/PBW/PBY` 弯音不转，各家工具的纵轴量纲（半音 / 音分）并不统一。编码按 BOM → 严格 UTF-8 → Shift-JIS 降级，日文老工程不必先转码。**一个 `.ust` 只有一条轨**，想多声部就多选几个文件，按文件名合成多轨。

`.vvproj`（VOICEVOX 编辑器）：

```
appVersion / talk{audioKeys,audioItems} / song{tpqn, tempos, timeSignatures, tracks{id:track}, trackOrder}
track = name, singer{engineId,styleId}, singingTeacher{styleId}, notes[]{id,position,duration,noteNumber,lyric},
        pitchEditData[], volumeEditData[], phonemeTimingEditData{}, solo, mute, gain, pan
```

注意音符字段是 **`noteNumber`**（不是 `tone`），`lyric` 可空。`pitchEditData` / `volumeEditData` 写空数组，编辑器会补默认曲线；导入时读 `singer.styleId`，如果本机有这个 style 就自动切换歌手。

导出 WAV 单独一个入口（同一套 `frameSynthesis`，直接写 SAF 输出流）。

### 入口

- 设置页「唱歌…」
- 对话页溢出菜单「唱歌…」

### 内置模型怎么进包

`s0.vvm`（124 MB）放进 `assets/models/`，`AssetInstaller` 的 `BUNDLE_VERSION` 从 `0.17.1-1` 升到 `0.17.1-2`——老用户升级后才会重新解包拿到歌唱模型。因为 `.vvm` 在 `build.gradle.kts` 里做了 `noCompress += "vvm"`，可以用 `assets.openFd().length` 比对大小，长度一致就跳过，避免每次启动都重复拷 124 MB。

### 已知限制

- 注意力是 O(n²)：36000 帧时 ORT 要一次性分配约 11 GB 直接失败。约 1 分钟以内的歌没问题，再长要分段（现在没有自动分段）。
- 没有做 `pitchEditData` 曲线编辑（OpenUtau 的调音铅笔），只能改音符的音高与时长。
- 播放是「整首合成完再播」，长歌首字延迟明显。

## 七之十三、长歌自动分段 + 调音铅笔（0.15.0）

### 为什么要分段：O(n²) 的注意力

`frameSynthesis` 的注意力随帧数平方增长。0.14.0 记过的坑：36000 帧时 ORT 直接要求分配约 11 GB。按这个数反推，每帧的平方系数约 8.5 字节：

| 每段帧数 | 时长（≈） | 注意力缓冲 |
| --- | --- | --- |
| 2048 | 21.8 s | ≈ 35 MB |
| 4096 | 43.7 s | ≈ 142 MB |
| 8192 | 87.5 s | ≈ 570 MB |
| 12000 | 128 s | ≈ 1.2 GB |

所以 `SongRenderer.DEFAULT_MAX_FRAMES = 4096`：43.7 秒一段，缓冲约 142 MB，手机放得下；切段次数也不至于多到接缝明显。

### 切在哪：只切音符边界

`SongScore.chunks(maxFrames)` 按累计帧数分组，**切点只落在音符起点**，不会把一个音节劈两半。每段：

1. 音符位置平移到 0；
2. 调音曲线按段平移，并在段首、段尾各补一个「切点处的插值点」，跨段曲线才连得上；
3. 首尾静默从整首的 0.05 s 缩到 **0.011 s（约一帧）**——引擎硬性要求首尾是休止，但段间只要一帧就够，听感像换气而不是断句。

### 拼接：自己写 44 字节 WAV 头

`frameSynthesis` 每段返回一个完整 WAV。拼接时按 chunk 找 `data` 段（不是假设头就是 44 字节），把 PCM 依次写进同一个文件；因为总长度要等所有段写完才知道，所以先写头、结束时用 `RandomAccessFile.seek` 回填 `RIFF` 与 `data` 两处小端长度。

### 调音铅笔

0.14.0 的 `synthesizeSong` 把查询和合成一次做完，中间结果拿不到，所以那时改不了音高。0.15.0 把引擎接口拆成两半：

```
createSingFrameQuery(score, teacher) -> FrameAudioQuery（f0 是可写 float[]，单位 Hz）
frameSynthesize(query, singer)       -> WAV
```

- 界面：走带条上的「调音」开关，开启后手指变铅笔；在音符上横向拖动，纵向决定「相对这个音符的音高升降多少半音」，范围 ±12，按 1/16 拍 + 0.1 半音取整。
- 应用：`f0[i] *= 2^(semitone/12)`（对数域要**乘**比例，跟 0.12.0 音节编辑的坑同源）；`f0[i] <= 0`（休止 / 无声化）直接跳过。
- 帧与 tick 的对应：第 i 帧 = `(i - 首部休止帧数) * 256/24000` 秒，而引擎帧数就是音符帧数之和（实测 292 帧 = 292×256 采样），所以这个映射是准的。
- 清除：菜单「清除调音」。

### 导出兼容

- `.vvproj` 的 `pitchEditData` 官方是 `z.array(z.number())`，**逐帧绝对 Hz**，无数据填哨兵（这里用 `-1`）。导出时把「相对半音」换算成 `440 * 2^((n-69)/12) * 2^(off/12)`；导入时反算成半音并按 1/16 拍合并（否则一首 5 分钟的歌会生成十几万个点）。
- `.ustx` 的调音点是 `pitch.data: [{x: 毫秒(相对音符起点), y: 0.1 半音}]` + `snapFirst`，导出时每个音符首尾各补一个插值点。导入侧暂不读 USTX 的 pitch 段（写出去 OpenUtau 能认，读进来会忽略调音）。

### 桌面验证（这次真跑了 50 秒的曲子）

`.work/dl/ttsmap/SongLong.java`，100 个音 × 0.5 s = 50 s，按 4096 帧切段：

```
chunks=2  frames=4091/613
chunk 0 f0=4091  pcm=2094592
chunk 1 f0=613   pcm=313856  tunedFrames=613   （整段升 3 半音）
totalFrames=4704  pcmBytes=2408448  seconds=50.176  renderMs=16761
```

- 总帧数与「段帧数之和」一致（4091+613=4704），说明分段没有丢音也没有多帧；
- 50.176 s ≈ 50 s + 两段首尾静默（4×约 11ms + 音符间补缝），对得上；
- 渲染 16.8 s / 50 s ≈ **3 倍实时**，5 分钟的歌约 100 秒出结果；
- 调音的 613 帧全部按 `2^(3/12)` 改了 f0，没有触碰休止帧。

## 七之十四、多轨工程 + 音频轨（0.16.0，对标 OpenUtau）

### 数据结构

```
SongProject(title, tempo, tpq, tracks[], activeIndex)
  └ SongTrack(name, score{SongScore}, singerStyleId,
              mute, solo, gainDb, pan,
              audioPath?, audioSeconds, peaks)
```

- 歌唱轨：`audioPath == null`，内容是 `SongScore`（音符 + 调音曲线），由引擎出声；
- 音频轨：`audioPath` 指向导入时解码好的「24 kHz 单声道 WAV」缓存，`peaks` 是 512 点波形，
  渲染时只是一路混音源，不再过引擎。

`SongProject.syncTempo()` 把速度/分辨率同步进每条轨的 `SongScore`（引擎查询要用），
否则改一次 BPM 之后没被激活过的轨还在用旧速度。

### 音频轨怎么进来

`AudioImporter`：`MediaExtractor` 找第一条 audio 轨 → `MediaCodec` 解码 → 逐帧把多声道平均成单声道
→ **流式线性插值**重采样到 24 kHz → 写 WAV（先占 44 字节头，结束回填长度）。
流式而不是「先全部读进 FloatArray」：10 分钟的立体声 48 kHz 是 1.15 亿个采样，float 数组要 460 MB。

导入完顺手算 512 桶峰值（每桶取绝对值最大），卷帘上用「音频块 + 波形」画出来。

### 混音（对标 OpenUtau 的每轨音量/声道）

`SongRenderer.renderProject()`：

1. 先按 `audibleTracks()` 筛：静音去掉；只要有一条 solo，就只剩 solo 轨；
2. 每条歌唱轨照旧按 4096 帧分段渲染成 24k 单声道临时文件，音频轨直接用缓存；
3. 逐块（4096 采样）读每条轨，`v = s * 10^(gainDb/20)`，再按 `pan ∈ [-100,100]` 算左右增益：
   左增益 = `pan<=0 ? 1 : 1-pan`，右增益 = `pan>=0 ? 1 : 1+pan`（中心两侧都 1.0，往一边拉另一边才衰减）；
4. 叠加、裁剪、写**立体声** WAV（24 kHz / 16bit / 2 声道）。

时间轴长度取所有轨的最大长度，短的轨自然留白。

### 界面

- 顶部多出一条轨道条：`1 Track1 M S` 这样的按钮，点=切轨，长按=该轨设置；
- 轨道设置：名字、音量 dB（-60..12）、声道 -100..100、静音、独奏、歌手（歌唱轨）、删除；
- 「＋轨」新增歌唱轨，「＋音频」走 SAF 导入音频；
- 切到音频轨时卷帘改成音频块（波形 + 文件名），调音铅笔自动禁用。

### 格式对应

| 格式 | 多轨 | 音频轨 | 混音参数 |
| --- | --- | --- | --- |
| `.vvproj` | `song.tracks{}` + `trackOrder[]`，每轨一套 notes/pitchEditData | 不写（VOICEVOX 编辑器没有音频轨） | `gain` / `pan` / `mute` / `solo` |
| `.ustx` | `tracks[]` + 每个歌唱轨一个 `voiceParts[]`（`trackNo` 对应） | 不写（`waveParts` 要求音频文件在工程旁边，SAF 给不了） | `Volume` / `Pan` / `Mute` / `Solo` |

### 验证情况（如实说明）

- 编译通过，`versionCode 16 / 0.16.0`，`SongActivity` 与新控件都在包内；
- 混音公式与 0.15.0 的分段渲染都只做了静态推导 + 之前的桌面引擎测试；
- **音频解码（MediaCodec）与整条混音链路没有真机实测**——本环境没有 Android 设备，
  MediaCodec 在 JVM 上跑不了。首次导入音频若失败，`LogStore` 里会有 `song` 标签的异常。

## 七之十五、边渲染边播（0.17.0）

之前点「播放」是整首 `renderProject()` 渲染完才开声：50 秒的歌要等 16 秒，5 分钟的歌要等一分半。0.17.0 改成按**时间窗**边渲染边播。

**切窗规则**：只用「全轨静默点」当窗口边界——把所有歌唱轨的音符区间取并集，空隙的两端就是安全点。这样永远不会把某个音节劈成两半（否则同一个音节会被唱两遍）。每窗按帧预算 `4096` 尽量装长，`SongProject.windows(maxFrames)` 负责这件事。

**一窗的渲染**：对每条歌唱轨 `Score.windowSlice(start, end)` 取落在窗内的音符（平移到 0、调音曲线随窗切片），逐轨渲染成 24k 单声道临时文件；音频轨直接按时间换算成采样偏移读原文件的一段；然后按 `gain/pan` 混成 24k 立体声的 `seg-N.wav`。每写完一窗就回调 `SongRenderer.Segment(index, total, startTick, endTick, file, samples)`。

**播放队列**：Activity 收到第 0 窗就起 `MediaPlayer` 播，后面的窗陆续入队；当前窗播完时下一窗已就绪就无缝接上，没就绪就显示「正在合成下一段…」等它。播放头按 `startTick + 已播毫秒/每 tick 毫秒` 推。点「停止」会自增 `renderToken`，渲染线程在下一窗开始时看到 token 变了就收工，同时释放播放器。

**代价**：整首仍然是「一窗一窗顺序合成」，总耗时不变（还是约 3 倍实时），但首声从「等全曲」降到「等一窗」（≤43.7 秒的歌只有一窗，短歌基本瞬间开声）。段与段之间有一次文件切换，实测前无法确认是否有几毫秒空隙；如果听出来有缝，后续可以改成 `setNextMediaPlayer` 预挂下一段。

## 七之十六、`.ustx` 导入修好（0.17.1）

0.14.0 写好的 `.ustx` 解析一直是坏的，只是没被真正用过：`when (key) { "notes:" -> inNotes = true }` 里 `key` 已经按第一个冒号切过，永远等于 `notes`，`inNotes` 从来不会变真；而 `voiceParts` 下任何 `-` 开头（包括每条音符）都被当成「新 part」。结果读到的是「一堆空 part」→ 抛 `no note found in .ustx`。0.17.1 重写了这一段：

- `notes:` 单独判断；
- part 行（缩进 2）与音符行（缩进 6 起）用缩进区分，`noteIndent` 记住第一条音符的缩进；
- 顺带把音符里的 `pitch.data` 读进来（`{x: 毫秒, y: 0.1 半音}` → `PitchPoint(绝对 tick, 半音)`），以前只写不读；
- 导入 `.ustx` 后补一次 `fillSingers()`：`.ustx` 不含歌手，不补的话所有轨 `singerStyleId = 0`，渲染找不到歌手、整首静音；`playSong()` 里也加了同样的兜底。

回归测试 `app/src/test/java/.../UstxParseTest.kt`：4 个真实样本（`ミク` 472 音 / `雨衣` 359 音 / `AI` 50 音 / 三轨合并 881 音）+ 一次 `build → parse` 往返，全部通过（`./gradlew :app:testDebugUnitTest`）。


## 七之十七、0.18.0：合成缓存 / 卷帘纵向缩放 / 官方 ENGINE API

### 1. 分段合成缓存（`RenderCache.kt`）

唱歌每段约 40 秒、2 MB，以前每次播放都从零跑模型：改一个音符要重算整首，重复播放也是。0.18.0 加了一层磁盘缓存，粒度就是 `SongRenderer` 的 chunk：

- 键 = SHA-256(版本 + 速度 + tpq + 歌手 styleId + 教师 styleId + 该段所有音符（位置/时长/音高/歌词）+ 该段调音曲线)，取前 128 bit 当文件名；
- 值 = 完整 WAV（44 字节头 + PCM），取出来既能直接拼进导出，也能直接喂 `MediaPlayer`；
- 目录 `filesDir/rendercache/`（不是 `cacheDir`，系统清缓存不会把刚合成的歌删掉），上限 512 MB，超了按「最久未访问」删到 80%；
- `SongActivity` 在每次 `playSong()` 前 `resetStats()`，渲染完如果命中过就在状态栏提示「其中 N 段来自合成缓存」；菜单「清除合成缓存」一键清空。

任何输入变了键就变，所以不会出现「改了音符还播旧音频」。导出 WAV 走同一条 `renderProject(..., cache = renderCache)`，刚才试听过的段落导出时不再重算。

### 2. 钢琴卷纵向幅度

以前 `keyHeight` 写死 34dp、音域锁死 24..108，一屏只能看 16 个半音。现在：

- 默认行高 22dp（同屏约 25 个半音），音域放开到 MIDI 0..127；
- `offsetTone` 从 `Int` 改成 `Float`，拖动是连续滚动，不再一格一格跳；
- `zoomVertical(factor)`：以视口中心音为锚点缩放行高，范围 9dp（看全音域）~ 64dp（精修弯音）；
- `fitNotesVertically()`：按当前乐谱音域自动选行高并居中；
- 双指捏合：横向改拍宽、纵向改行高，两轴独立判断（3% 阈值防抖）；
- 菜单新增「行高放大 / 显示更多音 / 一屏装下全部音符」。

### 3. 官方 VOICEVOX ENGINE API（`EngineApi.kt`）

同一端口（默认 8765）除了 `/v1/*`（UtauTTS 外部声库协议）之外，根路径现在按官方 ENGINE 协议对外：

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/version` | `"0.17.1"`（core 版本） |
| GET | `/speakers` | 角色 + 风格（`type` 为 talk / sing / singing_teacher / frame_decode） |
| GET | `/speaker_info?speaker_uuid=` | 结构对，图标/立绘/试听留空（不打包官网素材） |
| GET | `/engine_manifest` `/supported_devices` `/models` `/setting` | 供客户端做兼容性判断 |
| POST | `/audio_query?text=&speaker=&is_kana=` | 文本 → AudioQuery |
| POST | `/accent_phrases?text=&speaker=&is_kana=` | 只解析韵律 |
| POST | `/validate_kana?text=&speaker=` | 合法回 `true`，不合法 422 |
| POST | `/synthesis?speaker=` | AudioQuery(JSON) → WAV |
| POST | `/multi_synthesis?speaker=` | AudioQuery 数组 → zip(000.wav…) |
| POST | `/cancellable_synthesis` `/connect_waves` | 同官方语义 |
| POST | `/sing_frame_audio_query?speaker=` | 乐谱 → FrameAudioQuery |
| POST | `/frame_synthesis?speaker=` | FrameAudioQuery → WAV |
| POST | `/sing_frame_f0` `/sing_frame_volume` | 音高 / 响度曲线 |

两个实现细节：

- `serve()` 以前把 query string 丢掉了，现在解析成 map 一并传进 `dispatch`，官方端点全靠它拿 `text` / `speaker`；
- 官方端点**不走 token 鉴权**：按官方协议写的客户端不知道 `X-UtauTTS-Token`，服务只绑 `127.0.0.1`，本地信任是合理的；`/v1/*` 仍然照旧校验。

`MAX_BODY` 从 1 MB 提到 8 MB（`sing_frame_*` 的 f0 数组会很长）。

桌面验证（真 core + 真模型，`ApiTest.java`）：`createAudioQuery` 拿到 2 句 5 mora、`fromAccentPhrases` 重建后 `validate()` 通过并合成出 87 KB WAV；`createAudioQueryFromKana("コン'ニチワ")` 正常；`createSingFrameF0/Volume` 141 帧、`frameSynthesis` 出 72 KB WAV。


### 4. 0.18.1：导出时前奏空白被吃掉

症状：多轨工程导出 WAV，所有轨道开头那段空白都没了，一上来就是人声。

原因在 `SongScore.chunks()`：它把每段起点取成「这一段的第一个音」(`start = group.first().position`)，音符再减掉 `start` 平移到 0，`render()` 又把各段按顺序首尾相接写进文件——于是段首空白在数据层面根本不存在。不只开头：段与段之间的长空拍同样被压掉，所以长歌后面会越听越赶。

改法是不动音频字节，只改切段约定：

- 第 0 段从 tick 0 起，之后每段从**上一段的终点**起（`previousEnd`）；
- 音符局部坐标 = 原位置 − 段起点，段首的空拍因此变成谱面里第一个音的 `position`；
- `toEngineScore()` 本来就会把首音前的 `gap` 补成休止（首音前取 `max(gap, leadRest)`），空白于是原样进了引擎谱面。

顺手修了边渲染边播的同类问题：`renderSegments` 每段长度以前是「所有源里最长的那个」，歌唱轨短了整段就短，后面的段会整体提前；现在固定为 `project.framesBetween(start, end) * 256`，多轨按窗口严格对齐。

验证：

- 新增单元测试 `ChunkTimelineTest`（4 例）：首段 `startTick=0` 且首音位置保留、后续段起点 = 上段终点、相邻段首尾相接且末段终点 = 全曲终点、`windowSlice` 保留窗内空白；`framesOf` 断言 1920 tick = 188 帧、7200 tick = 703 帧。
- 桌面用真引擎跑 `LeadingRestTest`：谱面 = 188 帧休止 + 47 帧「ラ」+ 1 帧休止，合成结果 60416 采样（= 236 帧 × 256，误差 0），第一个音符在 1.997 秒处起声（期望 2.005 秒），说明休止真的变成了等长空白。

## 七之十八、0.22.0：GPU / CPU 双后端 + 句子合成缓存

**加速后端可切换**。`Synthesizer.Builder.accelerationMode` 只有 CPU / GPU 两档，具体落到哪个执行后端由 native 的
ONNX Runtime 决定（CUDA / DirectML 等）。Android 上绝大多数机型的 ONNX Runtime 不带这些 EP，构建 GPU 会话会抛
`GpuSupportException`，所以这里是**尽力而为**：

- 设置页新增「合成加速」卡片：CPU / GPU 单选 + 当前后端状态；偏好存 `engine_prefs`（字符串 `cpu` / `gpu`，默认 CPU）；
- `VoicevoxEngine.switchAcceleration()` 原地重建 `Synthesizer`：先放掉旧句柄（`System.gc()` 让 native 内存尽早回收），
  按目标模式重建，再把已加载的 `.vvm` 逐个装回、重取 metas。引擎对象身份不变，`ChatActivity` / `MainActivity` /
  `TtsService` 持有的引用无需刷新，切完立刻生效；
- GPU 构建失败时 `catch (Throwable)` 回落 CPU，异常信息记进 `gpuFallbackReason`，设置页如实显示
  「当前后端：CPU（GPU 不可用：…）」，并把偏好与勾选一起退回 CPU —— 否则每次启动都会再白等一次必然失败的会话；
- 已确认不支持时 `switchAcceleration()` 直接返回，不重复构建。

**句子级合成缓存**。复用唱歌分段用的 `RenderCache`（LRU，超限删到 80%），另开目录 `filesDir/sentencecache`、上限 256 MB：

- `synthesizeWav` / `synthesizeEdited` / `synthesizeForTts` 三个「文本 → WAV」入口先查缓存，命中直接返回字节，不再进 native；
  `synthesizeQuery`（入参是 AudioQuery）不缓存 —— 同一个文本在 query 层可以有无数种形态，序列化成稳定键不划算；
- 键 = 入口类型 + **实际后端** + style + 全部参数 + 文本；编辑额外带整份 `VoiceEdit`（map 按 key 排序后序列化），
  TTS 额外带 `TtsPrefs.Conf` 全部字段与语速/音高倍数，任何一项改动都会换键；
- 后端也进键：GPU 与 CPU 的浮点结果可能有微小差异，换后端不该命中旧文件；
- 设置页新增「合成缓存」行：显示占用体积 + 清理按钮，清理后 toast 报释放量。

验证与限制：

- `./gradlew assembleRelease` 通过；本机无 Android 设备，**GPU 会话能否真正建立未做真机验证**，「失败 → 回退」链路在代码上闭环；
- 缓存的收益取决于文本重复度：连续播放、导出全部音频、系统朗读重复同一句时最明显。

## 八、验证情况（如实说明）

已做：

1. **调用链在 JVM 上真跑通**——`tools/SmokeTest.java` 用与 App 完全相同的顺序（ORT→OpenJtalk→Synthesizer→loadVoiceModel→createAudioQuery→改 speed/pitch/intonation→synthesis）在 x86_64 Linux 上合成出 3.68 s / 24 kHz 单声道 WAV，RMS 1930、峰值 14071，不是静音；耗时 2.7 s（含模型加载）。
2. **语速/音高映射实测**：`speedScale` 1.0/1.5/0.6 → 1.81s/1.21s/3.02s；`pitchScale` ±0.5 → 约 1.37×/0.71× 基频。
3. **APK 构建通过**，`aapt2 badging` 校验 minSdk 26 / targetSdk 34 / 包名 `com.styisme.voicevoxport`，四个 `.so` 分 ABI 各就各位。
4. **多语言配置真进了包**：`aapt2 dump xmltree --file res/xml/locales_config.xml` 列出 `en`/`zh-CN`/`ja`；`<application>` 上有 `android:localeConfig`；`AppLocalesMetadataHolderService` 在 manifest 里且 `enabled=false`、`autoStoreLocales` meta-data 就位；`badging` 能读到 `application-label-ja` / `-zh-CN` 分支。
5. **（0.4.0 历史）外部 API 协议按 UtauTTS 的真实服务端跑通了**：把它的 `LocalApiServer.java` 原样搬到桌面 JVM（只替换 `AppLog` 桩）+ 一个回显 Backend，起在 8765：
   - 带 `X-UtauTTS-Token` 的 `GET /v1/health` → `{"ok":true,...}`；不带令牌 → 401
   - `GET /v1/info` 解析出 `plans` / `voicebanks` / `defaults.mora_duration_ms`
   - `POST /v1/synthesize` 用本客户端实际构造的 JSON（`text`/`language`/`phonemizer`/`voicebank_id`/`mora_duration_ms`/`pitch_offset_cent`/`intonation_strength`）→ 200 `audio/wav`，并带回 `X-UtauTTS-Duration-Ms`、`-Units`、`-Reading`、`-Elapsed-Ms` 四个统计头。服务端回显的请求体与客户端发出的一字不差。
6. **0.5.0 的图标与前台服务进了包**：`badging` 的 `application-icon-*` 全部指向 `mipmap-anydpi-v26/ic_launcher.xml`；`dump xmltree` 确认 `EngineApiService` 在 manifest 里且 `foregroundServiceType=dataSync`；`INTERNET` / `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_DATA_SYNC` / `POST_NOTIFICATIONS` 四项权限都在；`dexdump` 里能看到 `LocalApiServer` / `EngineApiService` / `SentenceSplitter` / `WavMux` / `ApiPrefs`。
7. **TTS 服务真进了包**：`aapt2 dump xmltree` 确认 `.TtsService` 带 `BIND_TTS_SERVICE` + `TTS_SERVICE` action + `DEFAULT` category + `tts_engine` meta-data；`dexdump` 确认 `TtsService` / `VoicevoxRuntime` / `LogStore` 类都在 dex 里。


### 0.6.0 修掉的一个真问题：「已登记 1 个引擎，共 0 个声库」

截图里 UtauTTS 的「外部声库引擎」显示 `Voicevox · 127.0.0.1:8765 · 0 个声库`，不是连不上（连不上会直接显示 `连不上引擎：...`），而是**连上了、拿到了一个空列表**。

原因：`/v1/voicebanks` 原来只用 `VoicevoxRuntime.peek()` 取引擎。`peek()` 只是读单例，不触发加载；而 `EngineApiService` 的预热是在独立线程里做的（要落盘 160MB 模型 + 建 ONNX 会话，十几秒起步）。这段时间里 `peek()` 一定是 `null`，代码就老老实实返回 `{"voicebanks":[],"count":0}`——对端看到的就是 0 个声库。

修法（`LocalApiServer.kt`）：

- 新增 `readyEngine(app)`：`peek()` 为空时**当场** `VoicevoxRuntime.get(app)`。`get()` 自带锁，若预热线程正在加载会等它加载完拿同一个实例，不会重复加载模型；加载失败则记日志并返回空，让对端至少拿到 503 而不是假成功。
- `/v1/voicebanks`、`/v1/info`、`/v1/synthesize` 三处全部改走 `readyEngine`。
- 每个请求在日志里落一行 `GET /v1/voicebanks -> 200 1234B`，App 内的日志区就能直接看出「对端到底请求了没、拿到了什么状态码」。

装 0.6.0 后到 UtauTTS 里点一次「刷新声库」即可（旧版本登记的那条记录会重新拉列表）。

8. **0.7.0 的卡片对话页与 vvproj 进了包**：`aapt2 dump badging` 的 `launchable-activity` 仍是 `ChatActivity`，versionName 0.7.0；`dexdump` 能看到 `ChatActivity` / `VvProj` / `UiPrefs` 三个新类；三语 `strings.xml` 里 `card_*` / `vvproj_*` 全部有对应条目（缺一条编译期就会报 `MissingTranslation` 之外的资源错误，实际构建已过）。
9. **`.vvproj` 结构按官方文档核对**：`appVersion` / `talk.audioKeys` / `talk.audioItems` / `voice.styleId` / `query.accentPhrases[].moras[].{text,consonant,consonantLength,vowel,vowelLength,pitch}` / `pauseMora` / `isInterrogative` 均与 VOICEVOX 编辑器落盘格式一致（参考 kawax.biz 的 .vvproj 格式整理与 VOICEVOX 源码里的 AudioQuery 定义）。**没有拿真实 VOICEVOX 桌面版打开过导出文件**——这一步只能你那边验。

未做：**没有真机/模拟器实跑**（当前环境无 Android 设备、无 KVM）。所以「JNI 在 ART 上 dlopen 到 nativeLibraryDir 里的 so」这一步是推理得出而非实测。0.5.0 的回环 HTTP 服务**只在代码层面按对端解析规则核对过字段，没有起进程实测**（Kotlin 服务依赖 Android Context，桌面 JVM 里跑不起来），App 与真机 UtauTTS 的联调也没做过。真要联调，先解决 UtauTTS 侧的明文 HTTP 限制（见第七章），否则它连不上任何 `http://127.0.0.1` 引擎。多语言的**语言切换本身也没在设备上点过**——per-app locale 是纯 AppCompat 行为，风险低，但 `PopupMenu` 重建 Activity 后下拉框状态会重置这一点只能在真机上看。如果启动卡在「加载引擎…」，先看日志里 `dlopen by path:` 那行路径是否正确——App 里已经写了绝对路径优先、soname 兜底的两级策略。

### 0.8.0 的判定手段（「0 个声库」这一轮）

服务端已经不会返回空列表（三个端点全走 `readyEngine()`），所以剩余可能都在对端。为此加了两样东西：

- **连接计数**：`LocalApiServer.connectionCount`，每 `accept` 一个 socket +1，日志 `conn #n from <ip>`；
  设置页状态行第 4 个参数显示累计连接数。
- **自检按钮**：「跑一次自检」直接拿 HTTP 客户端打自己的 `/v1/health` 与 `/v1/voicebanks`，
  显示 HTTP 码 / 声库数 / 耗时，把「服务端坏了」和「对端没连」彻底分开。
  （因此重新挂上了 `network_security_config`：只放行 `127.0.0.1` / `localhost` 明文，别处仍禁。）

判定表：在对端点一次「刷新声库」

| 连接数 | 含义 | 下一步 |
| --- | --- | --- |
| +1，列表仍空 | 对端来问了，但没解析出来 | 查字段（`id` 是否为纯数字串）、查两边日志 |
| 不变 | 对端没发请求（多为缓存了早先的空结果） | 按对端文档修：不要缓存空列表 |

对端问题已单写成 `../UtauTTS-外部声库引擎-0声库问题.md`。

## 九、想加别的音源

`.vvm` 是自包含的（一个文件可能含多个角色），从 [voicevox_vvm releases](https://github.com/VOICEVOX/voicevox_vvm/releases) 下 `N.vvm`：

- 塞进 `app/src/main/assets/models/` 重新打包；或
- 直接 `adb push 3.vvm /sdcard/Android/data/com.styisme.voicevoxport/files/voicevox/models/` 后重启 App。

代码里会把 `models/` 下所有 `.vvm` 全量加载并在下拉框里展开所有 style，不用改一行逻辑。

0.8.0 起更省事：直接进 App 的「声库」页（侧边 ⋮ 菜单 → 管理声库）点下载，
全 27 个包（53 角色 / 138 style）列在那里，下完即用。

## 十、许可与署名（务必保留）

本项目**代码**是 MIT（见 [LICENSE](LICENSE)）。但一个 APK 里不止有代码，逐项边界见
[LICENSE-SCOPE.md](LICENSE-SCOPE.md)，条款原文在 [`licenses/`](licenses/)：

| 组件 | 条款 | 要点 |
| --- | --- | --- |
| 本项目源码 | MIT | 随便用，保留版权与许可声明 |
| `voicevox_core`（AAR） | MIT（© 2021 Hiroshiba Kazuyuki） | 0.16 起是 MIT，0.15 及以前是 LGPL，别混用 |
| `voicevox_onnxruntime` | VOICEVOX ONNX Runtime 利用規約 | **不是 MIT**；基于 MIT 的 ONNX Runtime，但自建版另附条款 |
| Open JTalk 词典 | 修改 BSD（© 2009 奈良先端大） | 保留 `assets/dict/COPYING` |
| 音源 `.vvm` | VOICEVOX 音声モデル利用規約 | 允许「組み込んで再配布」，但音频要署名 |

音源的硬性要求：公开合成音频时必须写 `VOICEVOX:角色名`（如 `VOICEVOX:四国めたん`、
`VOICEVOX:ずんだもん`、`VOICEVOX:波音リツ`）；禁止反编译并公开其方法、禁止损害作者或第三方、
禁止违反公序良俗；部分角色还禁止政治/宗教用途，具体见条款原文
（`assets/licenses/voicevox_vvm_TERMS.txt` 与 [`licenses/VOICEVOX-VOICE-MODEL-TERMS.txt`](licenses/VOICEVOX-VOICE-MODEL-TERMS.txt)）。

0.19.0 起 App 内自带「设置 → 许可与署名」页：把 MIT、许可范围说明、第三方清单、两份 VOICEVOX
規約原文、词典 `COPYING` 全部按原文渲染，并给一个「复制署名」按钮（默认 `VOICEVOX:ずんだもん`，
改成你实际用的角色）。这些文本由 `app/build.gradle.kts` 的 `copyLegalDocs` 在构建时从仓库根目录复制进
`assets/legal/`，仓库与 APK 里看到的是同一份，不会各写各的。

CI 里 `tools/check-legal.sh` 会在打包后检查这三份条款、`assets/legal/` 三份文档、词典 `COPYING`、
音源与 native 库是否都在包里，缺一个就拒绝上传——合法性靠脚本兜底，不靠记性。

## 七之十九、0.24.0：从钢琴帘左侧起播

之前点「播放」永远从 tick 0 开始。改完最后一个音想听一遍，得等前半首重新合成或干脆等整首；而长歌按 3 倍实时合成，前半首就是白等。

0.24.0 把起点改成**画布当前左侧**：`PianoRollView.tickAtLeftEdge()` 取 `xToTick(keyboardWidth)`，也就是 `offsetX / pxPerTick`。滚到副歌按播放，就只有副歌进渲染队列。

两个必须处理的坑：

- **起点落在音符中间**：`Score.windowSlice(start, end)` 只保留完整落在窗内的音符，从音符中间切会把那个音整段丢掉（听起来像第一个字没唱）。所以 `SongProject.playbackStartAt(tick)` 先判断起点是否被某个音符覆盖，是就退回它的音头。
- **起点滚过了整首**：`from >= endTick()` 时窗口循环一次都不进，`renderSegments` 的 `require(windows.isNotEmpty())` 会抛 `empty song`。这里直接回落到 0，等于从头播。

`SongProject.windows(maxFrames, from)` 的安全点集合只取 `>= from` 的那些，窗口依旧首尾相接、边界仍只落在全轨静默点；`SongRenderer.renderSegments(startTick = ...)` 只是把 `from` 透传下去，其余逻辑（每窗缓存、按窗回调、`Segment(index, total, startTick, endTick, ...)`）一行没改。因此 `RenderCache` 的命中不受影响：同一个窗之前算过，中途起播直接拿缓存播。

菜单另加「从头播放」，走同一函数（`playSong(fromStart = true)`），要整曲时不必先滚回最左。

## 七之二十、0.25.0：一个音符写多个音节（自动拆音）

日文歌词一个音一个假名，手打一首 472 音的歌得点 472 次音符。0.25.0 允许在**一个音符里写多个音节**，
保存时自动摊开：`か え る` 写进一个音符，就变成三个音、均分原时长。

两种写法都认：

- **空格分隔**（半角/全角、连续空格都行）—— 最稳，永远按空格切；
- **没空格的连串假名** —— 按**拍**（mora）切。切法不是「一个字符一个音」：`ゃゅょぁぃぅぇぉゎ` 这些小假名
  和 `っ`、`ー` 必须粘在前一个音上，`きょう` 是 `きょ` + `う`、`がっこう` 是 `がっ` + `こ` + `う`、
  `ラーメン` 是 `ラー` + `メ` + `ン`。按字符切会把拗音拆散，唱出来就是两个怪音。

**时长分配**：`duration / n` 取整，余数全给最后一个音。1000 tick 分三个音节 = 333 + 333 + 334，
拆前拆后总长不变——这点很重要，否则每次拆音后面的音符都会整体右移，调音曲线也跟着错位。

**边界**：音符短到「每个音不足 1 tick」（比如 2 tick 想拆 3 个）时不动，编辑框保存会提示先拉长音符。
0 长度音符引擎直接拒唱，宁可不动也不能造出来。

菜单「自动拆音」是批量版：选了音符只拆它，没选就把整轨扫一遍。实现倒序遍历替换，索引不会错位。

## 七之四四、0.42.0：把普通话的四声写进音高

ZH→JA 一直只做「字→假名」，声调在转换时就丢了，日语音库于是按自己的习惯把整句抬成一条上扬线。
实测「妈麻马骂」的自动韵律是 0 / +4.1 / +5.5 / +5.3 半音——四个音节几乎一样。

### 为什么必须切短语

同一个 accent phrase 内的音高会被引擎插值抹平。把四声目标写进 mora 后：
整句一个短语是 0 / −5.3 / −8.1 / −2.4（抹平），每个音节单独成短语是 0 / −3.5 / −5.9 / +4.3（保住了）。
所以朗读计划在音节之间插入 `、`，再把自插停顿压到 60 ms，听起来不像电报。

### 单位

`mora.pitch` 是 ln(Hz)（`analyzeMoras` 就是按 `exp(pitch)` 报 Hz 的），所以半音要除以 `ln2/12 ≈ 0.0578`。
桌面实测同一串元音、整段恒定偏移：pitch 差 0.48 时 f0 约为 0.68 倍，折算约 5.6 半音，量级对得上。

### 四声模板

T1 高平 +2.5、T2 低起 −1.6、T3 更低 −2.6、T4 高起 +2.6（半音）；单 mora 音节取**起点**，
取中点会把 T2/T4 压成同一个值。另有语流降阶（每音节 −0.35，封顶 −3）、句末降调与疑问句升调。

### 边界

只作用于朗读（对话、单句、系统 TTS）；唱歌仍走纯假名转换，歌词不会被切开。
受日语假名音系限制，这是提升四声区分度，不是标准普通话。开关默认关，强度 0–2。

## 七之四三、0.41.1：把系统朗读的握手补上

用户在系统设置里把引擎设为首选，退出去又变回讯飞；选中之后底部还写「默认语言状态：不支持中文（中国）」。
两个问题都不在引擎本身，在**系统与引擎的握手协议**上。

### 老式检测：`CHECK_TTS_DATA`

华为 EMUI / HarmonyOS 的「文字转语音」页沿用了 Android 1.x 时代的做法：保存首选引擎之前，先发一个
`android.speech.tts.engine.CHECK_TTS_DATA` 问「你的语音数据装好了没」。没人应答就判「数据不完整」，
不写 `tts_default_synth`，界面回到上一次的选择。

本应用的模型、词典全在 APK 里，根本不需要下载，但协议上必须明确回一句。
新增 `TtsCheckDataActivity`：`Theme.NoDisplay`、`exported=true`，回 `CHECK_VOICE_DATA_PASS`，
带上 `EXTRA_AVAILABLE_VOICES`（`jpn-JPN` / `zho-CHN` / `eng-USA`）。其它 ROM 收到也不会有副作用。

### 默认语言：为什么显示「不支持中文」

AOSP 的 `TextToSpeechService.getDefaultVoiceNameFor()` 长这样：

```java
int retVal = onIsLanguageAvailable(lang, country, variant);
if (retVal == LANG_AVAILABLE || retVal == LANG_COUNTRY_VAR_AVAILABLE) {
    return onGetDefaultVoiceNameFor(lang, country, variant);
}
return null;
```

它只认 `1` 和 `3`，**唯独漏掉中间的 `LANG_COUNTRY_AVAILABLE(2)`**。本应用原来对日语返回 2，
拿到 2 就 `return null` → `getDefaultVoice()` 为 null → 设置页判「不支持」、聆听示例置灰。

现在：语言 + 国家完全匹配返回 3，只给语言或国家不匹配返回 1，未知语种返回 0。
顺带把 `onGetVoices()` 改成每个音色按 ja / zh / en 各报一条（`-zh` / `-en` 后缀区分语种，
旧版存下的 `voicevox-<id>` 仍有效），并按「系统语言优先 → 日语 → 其它」排序——
有些 ROM 不解析默认 voice，直接拿第一条当默认，这样中文系统上第一条一定是 zh。

### 唱歌页的人名

`s0.vvm` 的歌唱风格 id 不在 `VoiceCatalog.packs` 里，`labelOfStyleId()` 对它们一律返回 null，
界面于是退回引擎给的日文「角色 / 风格」——说话页已经中文了，唱歌页还是日文。
`localizedSingingStyles()` 改成直接用 `character()` / `style()` 两张表拼标签，两条链路终于共用一套译名。

### 使用条款

初次设置第 2 页的正文重写：九页流程、设置导入导出（不含 API 令牌）、系统朗读与中文读音、
三种联网场景（下载声库 / 检查更新 / 本地回环接口），并写明「界面上的中文角色名是社区译名，
只用于显示，不改变任何角色的条款与署名要求」。

## 七之四二、0.41.0：名字归位，颜色归一条路

这一版没有新功能，做的是「把界面收拾干净」：**每个角色都叫得出中文名**、**所有颜色都只从主题属性来**、
**被实屏导览取代的旧文字指南整个删掉**。

### 名字：以萌娘百科条目名为准

说话与唱歌两套声库共用 `VoiceCatalog.charZh` 一张表，所以译名改一次，两条链路同时生效。
照 `Template:VOICEVOX` 的角色表逐条对照：ずんだもん = 俊达萌、四国めたん = 四国玫碳、
春日部つむぎ = 春日部䌷、東北ずん子 / イタコ / きりたん = 东北俊子 / 东北伊达子 / 东北切蒲英、
九州そら = 九州宇宙、中国うさぎ = 中国兔、もち子さん = 模型娘饼子、中部つるぎ = 中部剑、
ぞん子 = Zone子、ユーレイちゃん = 幽灵酱、冥鳴ひまり = 冥鸣阳葵、波音リツ = 波音Ritsu、
櫻歌ミコ = 櫻歌Miko、麒ヶ島宗麟 = 麒ヶ岛宗麟。萌娘百科没有独立条目的两个自己译：
ちび式じい = 迷你式爷爷、ナースロボ＿タイプＴ = 护士机器人T型。

上一版遗留的五个「还留着日文」的（ぞん子、ちび式じい、ユーレイちゃん、中部つるぎ、暁記ミタマ）
全部补上；顺手校正了三个与社区口径不一致的（玄野武宏曾被写成「玄武」、波音リツ曾写成「波音律」、
冥鳴ひまり曾写成「冥鸣Himari」）。

`VoiceCatalogNamesTest` 把这件事钉死：遍历 `packs` 里 53 个角色与全部风格名，要求中文、英文都真的换过名字
（只有拉丁名、已写成汉字的日文名、以及本来就叫「女声1」这种才允许与原名相同），并把上表逐条固定。

### 颜色：动态取色与绿色基线走同一条路

Material3 的动态取色是在 Activity 创建时把系统配色**写进主题属性**的，不会改 `@color/md_*` 资源本身。
所以任何直读资源的地方，在动态取色下都会停在绿色。这一版把剩下的三处收掉：

- `bg_oobe_terms` → `?attr/colorSurfaceVariant` + `?attr/colorOutline`；
- `bg_chat_gradient` → `?attr/colorPrimaryContainer` → `?attr/colorSurface`；
- `bg_avatar_circle` → `?attr/colorSecondaryContainer`。

代码里写死颜色的地方同样处理：对话页头像原来是六个固定的浅色（`0xFFCDEBCF` 一族），
现在从 `colorPrimaryContainer` / `colorSecondaryContainer` / `colorTertiaryContainer` 三组里轮换，
文字用对应的 `on*Container`；卡片描边走主题 `colorPrimary`；钢琴帘选中音符的白字换成 `colorOnPrimary`，
琴键的纯黑/纯白换成 `colorOutline` / `colorSurfaceVariant`（黑白只表示音级，不再表示颜色）；
导览遮罩的兜底色也从 MD3 默认紫换成本应用的绿色主色。

为了让头像有第三种容器色可用，`colors.xml` 补了 `md_tertiary_container` / `md_on_tertiary_container`，
夜间版各一套，主题里也照实声明。

### 删掉被取代的旧界面

- **文字版操作指南**：`GuideActivity` / `GuideCatalog` / `GuideSteps` 与四个布局、`bg_guide_hint`、
  三语 62 条 `guide_*` 文案、9 组章节数组全删。实屏导览（`GuideTour` / `TourOverlayView` / `TourGeometry`）保留。
- **首次启动的「要不要看指南」弹窗**：连同 `UiPrefs.guideAsked` 与 `resetOobe` 里的清理一起删。
  同一个功能原来有四个入口，跳过之后就再也找不到；现在常驻入口只剩设置页那张卡。
- **对话页右上角的指南图标**：菜单项一起删，菜单回到「齿轮常驻」。

### 文案

欢迎页「八步」改九步；第 3 页标题改成「从旧手机搬设置」；完成页两条指向「右上角图标 / 文字版目录」的
说明重写为设置页那张卡；「安卓朗读」统一成「系统朗读」；对话页两处「想让她念的话」改成中性说法。

## 七之四一、0.40.1：初次设置里只导入，不导出

第 3 页去掉「导出到文件」「复制到剪贴板」——这一步的场景是「在新机上恢复」，还没做任何选择就让人导出
本机设置，只会多一个走不通的岔路。导出仍然完整保留在设置页的「导入 / 导出设置」卡里（四个按钮都在）。
同时删掉第 3 页只为导出服务的文件保存启动器与写文件路径，不留死代码。

## 七之四十、0.40.0：设置能搬走，初次设置能少走几步

这一版两件事：**把设置变成可以搬来搬去的东西**，以及**把原来藏在设置页里的三项挪进初次设置**。

- **导入 / 导出**：导出一份 `voicevox-settings.json`（也可以直接复制成一段文本），里面有外观（深浅色、动态取色）、
  三个默认声库（说话 / 唱歌 / 朗读）、朗读参数（音节时长、句间停顿、前置静音、语调与五个波形开关）、
  加速方式、中文读音、自动更新、本地 API 的开关与端口。**本地 API 的令牌不导出**——那是每台机器各自一份的密钥，
  抄给别人等于把自己家的门钥匙递出去。
- **两种介质、两个方向**：文件走系统文件选择器（选文件 / 另存），剪贴板复制一段、粘一段。
  初次设置与设置页都能用，两边共用同一套编解码。
- **导入排在第 3 页**：条款之后、所有选项之前。导入成功就直接跳到第 9 页（完成），
  外观、声库、朗读、加速全部跳过——已经配好的人不该再被问一遍。不导入就按「下一步」照常走。
- **第 7 页「加速与更新」**：合成加速（CPU / GPU）、中文读音（ZH→JA）、自动检查更新。
  切加速会当场重建引擎，状态行写实际后端；请求 GPU 但设备不支持时如实写回退原因，并把偏好落回 CPU。
- **认文件、认版本、逐项校验**：文件里带 `app` 与 `schema`，别人的 JSON、比本机新的 schema 一律拒绝；
  数值越界按区间钳制，语言只认白名单，`NaN` 语调在解码阶段就挡掉（它会让引擎吐空音频）。

验证：单测 150 例 0 失败（新增 `SettingsTransferTest` 9 例、`OobeTest` 补 2 例覆盖第 3 页位置与导入直达末页）。

## 七之三九、0.39.1：引导走到设置页第二步不再卡死

反馈很具体：「引导进行到设置，第 2 步的时候会卡死」。查下去发现不是 ANR，是**看不见也点不到**：
遮罩压暗了整页并吞掉所有手势，而这一步的目标「本地 API 服务」开关在长页面里离视口很远。

- **旧算法只往洞的上下放气泡**：目标在视口外时，`below` / `above` 都算成一个屏幕外的坐标，
  气泡连同上面的「下一步」一起被排到看不见的地方。此时既滑不动（遮罩吃手势），又点不到（按钮在屏外），
  于是就「卡死」了。
- **现在目标自己滚进视口**：每一步先把目标交给 `requestRectangleOnScreen`，由最近的滚动容器滚到位，
  上下各留 96 dp 给气泡。已经看得见的步骤不滚，避免页面莫名其妙跳一下。
- **气泡一律夹回容器内**：先按「下方 → 上方 → 贴底」挑位置，最后强制夹进 `0..容器高 - 气泡高`，
  无论洞在屏外还是被标题栏压住，按钮总在屏幕上。
- **抽成纯函数好测**：落点与「要不要滚」都放到 `TourGeometry`，8 条单测覆盖了这次的现场
  （目标在 3200dp、屏幕 2000dp）以及首帧高度为 0 的边界。

验证：单测 139 例 0 失败；双 ABI release 包构建通过。真机上这次请按这条路复核：
初次设置 → 选「现在带我看」 → 一路按「下一步」到设置页，看第 2 步是否自动滚到「本地 API 服务」并亮出气泡按钮。

## 七之三八、0.39.0：初次设置里先把「朗读的声音」调顺

以前初次设置只问「朗读用谁的声」，真正决定听感的三样东西藏在设置页第二层。这一版把它拆成独立一页：
第 5 页「安卓朗读」，选声、调速度与停顿、调起伏，然后当场听一句。

- **一页只有一件事**：声库下拉、音节时长（管快慢）、句间停顿（管换气）、语调强度（管起伏），
  再加一个「试听一句」。拖一下滑块再按，前后差别立刻能听出来，不用切到别的应用去试。
- **默认值原样**：音节时长 120 ms、停顿 180 ms、语调 4.00（中性），与朗读设置页同一份 `synth_settings`。
  这里改过的值别处朗读立刻生效，反过来也一样。
- **不确定就先听**：没选声库时点试听只会提示先选一个；合成失败会把原因写在这一页的状态行上。
- **系统朗读引擎不丢**：原来在声库页的那块状态与入口一并搬过来，
  仍然告诉你现在系统引擎是谁、并能直接跳到系统设置去换。
- **细节留在设置页**：前置静音和五个波形开关属于调参级的东西，初次设置里不摊开，
  底部一行「更多语音参数」一步进到完整页。
- **页数变了**：六页变七页，顶栏显示「1 / 7」。主按钮的推进改成跟着页表走，不再写死序号。

验证：单测 131 例 0 失败（新增「朗读页紧跟声库页」「共七页」两条断言）；双 ABI release 包构建通过，
签名与前几版一致。真机上手动点过这几步还需要你自己确认一遍——这里没有 Android 设备。

## 七之三七、0.38.2：语言挂到顶栏

0.38.1 把语言下拉塞进欢迎页正文最后，结果是个「看不见的功能」：这一页内容本来就超过一屏，不往下滑什么都没有。
这一版把它搬到初次设置的顶栏右上角，与「第 1 页 / 共 6 页」同一行。

- **每页都在**：语言决定每一页的文案，放在顶栏之后不用翻回第一页也能改，改完立刻整页换过来。
- **四选一菜单**：跟随系统 / 简体中文 / 日本語 / English，文案与设置页完全一致；当前语言打勾并显示在按钮上。
- **重建不丢位置**：切语言会重建 Activity，页码靠 `oobeStep` 与 Intent extra 记住，重建后仍停在当前页。

## 七之三六、0.38.1：语言挪到第一页

0.38.0 把语言放在第 3 页，理由是不想让人刚看到欢迎词就被重建。但那样等于「先用不懂的语言读三页，才轮到选语言」。
这一版把它提到欢迎页最下方：欢迎词是第一页唯一的文案，选完立刻换过来正好。

- **只挪位置，没改默认值**：深浅色仍然是「跟随系统」（`AppearancePrefs.MODE_AUTO`），存储键也没动，
  已经选过深色的人升级后不会被重置回自动。
- **重建不会被打回欢迎页**：切语言由 AppCompat 重建整个 Activity，重建后靠 `oobeStep` 与 Intent extra 停在第一页；
  这行 extra 写回是 0.38.0 就补上的，少了它从设置页「重新运行」进来的人会每次切语言都被弹回第 1 页。
- **第 3 页改名「外观」**：只剩深浅色三选与动态取色开关。

## 七之三五、0.38.0：第一次打开就能定语言、深浅色与取色

初次设置原来五页，这一版加了第 3 页「语言与外观」：界面语言、深浅色、动态取色，三个都选了立刻生效。
设置页也补了同一组开关（语言入口从「声库与界面」卡搬到了新的「外观与语言」卡）。

- **语言页为什么排在第 3 位**：切语言会让整个界面重建（AppCompat 的 per-app language），
  放在条款之后、声库之前，这时还没有任何输入要保住，重建不丢东西。
  初次设置靠 `oobeStep` 加 Intent extra 记住停在第几页——少了那个 extra，
  从设置页「重新运行」进来（extra=0）的人每次重建都会被打回欢迎页。
- **深色模式默认跟随系统**：`values-night/colors.xml` 另给一套 `md_` 深色值。
  主题、卡片、drawable 全都引用这组名字，所以「夜间变深」不用改任何布局。
  状态栏与导航栏的颜色改成 `?attr/colorSurface`，图标明暗交给 `@bool/light_system_bars`，
  深色下自动翻转，不再有「深色页面配浅色状态栏」的接缝。
- **动态取色默认关**：Material You 会按壁纸取出一整套配色，和随包绿色基线差别不小，
  想用的人自己开。实现是 `DynamicColors.applyToActivitiesIfAvailable` + 前置条件实时读偏好，
  所以切换后 `recreate()` 一次就生效，不必重启进程；Android 12 以下开关置灰并写明原因。
- **钢琴帘跟着取色**：以前直接读 `@color/md_*`，只能拿到绿色基线——动态取色是运行时套主题覆盖、
  不改资源本身，那样琴键和音符会留在绿色，和周围卡片不是一个色系。改成从主题属性取值后两条路径都对。

## 七之三四、0.37.0：更新在应用里查，下载源自己选

以前发新版只能靠人盯着 GitHub 和 HiWear。这一版把这件事搬进应用：设置页有「应用更新」卡，
启动时每天静默查一次（可关）。查到新版本后**不让应用替用户决定从哪下**——弹窗给两个按钮，
GitHub 主按钮标「推荐」，HiWear 作次按钮。

- **为什么 GitHub 优先**：GitHub Release 是发布源，说明完整、两个 ABI 的包名固定
  （`VoicevoxAndroid-<版本>-<abi>-release.apk`），直连资产地址就行；HiWear 在国内更快，
  但服务器资源有限，能分流就分流。
- **GitHub 走 atom 而不是 REST**：REST 对未授权请求按 IP 限流（每小时 60 次），
  家庭宽带或共享出口很容易被用光；`releases.atom` 没有这个限制，正文里也有更新说明。
  HiWear 那边用公开的 `getResourceDetail`，游客即可读。
- **两边取更高版本**：两个来源的版本号可能不同步（比如 GitHub 刚发、HiWear 还在审），
  合并时按版本号取更高的一个，并且只挂同版本的下载地址；另一个来源没有同版本就只显示一个按钮。
- **下载与安装**：应用内下载到 `Android/data/<包名>/files/updates`，弹窗里有百分比和「稍后」（等于取消）；
  下完用 `FileProvider` 交给系统安装器。没授权「安装未知应用」时先跳系统设置，授权后重试即可。
- **自动检查只查一次/天**：`UiPrefs.lastUpdateCheck` 记录上次检查时刻，成败都写——
  失败立刻重试只会让被墙或限流的接口更糟。

## 七之三三、0.36.0：让日语音库读中文

中文一直是这个应用里最别扭的一段：文本交给 Open JTalk（日语规则），汉字按日语汉字音读，
「中国」读成「ちゅうごく」，普通话根本听不出来。这一版把中文先转成片假名再送进引擎——
日语音库照样发音，读出来的是普通话的音段。

```
今天天气不错，我们去公园散步吧 → ヂンティェンティェンチブツォ、ウォメンチュゴンユエンサンブバ
月亮代表我的心 → ユエリャンダイビャオウォドシン
银行行长很重要 → インハンハンヂャンヘンヂョンヤオ
```

- **音节表不是逐字母拼音**。普通话的音节是有限集合（400 多个），每个音节整段对应一串片假名：
  `zhong` → `ヂョン`、`xue` → `シュエ`、`ci` → `ツィ`。表移植自 cn2kana 0.1.1，
  它的取舍是一律短元音、`-n/-ng` 都收 `ン`、`e` 归 `オ` 列——不追求像日语借音，只追求能听懂。
- **汉字读音靠内置词表**：随包带 pypinyin 0.55.0 的单字表（2.6 万字）与精简词组表（3300 条含多音字的词），
  按「最长四字词组 → 单字」匹配，所以「银行」读 `インハン` 而不是 `インシン`。
  词表放 `assets/zh/*.tsv`，首句合成时在后台线程解析一次，之后常驻内存。
- **三条链路同一个入口**：聊天卡片逐句合成、单句合成页、安卓朗读都在送进引擎前调用 `ZhJa.engine()`；
  唱歌的歌词在 `SongScore.toEngineScore()` 里转换，歌词编辑框也不再拒绝纯汉字。
- **有假名就不转**：文本里出现任何假名就按日语处理，日语歌、日文句子完全不受影响。字母、数字原样透传，
  中文标点换成日文标点。
- **开关在设置页**：新卡「中文读音（ZH→JA）」一个开关，默认开，切了立刻生效；正在播的那段不受影响。

## 七之三二、0.35.0：第一次打开的那五页

之前新装的人一落地就是对话页：一个空输入框、一个声库下拉，没有任何铺垫。这一版补上**初次设置**，
而且只在第一次打开时出现一次。

```
欢迎 → 条款（滑到底才可同意）→ 默认声库 → 指南询问 → 完成 → 主页
```

- **条款页的门禁是「到底」，不是「滑了多少」**。`canScrollVertically(1)` 由控件自己算，
  正好是「往下还能不能滚」；按百分比判断会在小屏或大字号下提前放行。不同意只能退出应用。
- **三个默认声库互不影响**：说话 `UiPrefs.styleId`、唱歌新增的 `UiPrefs.singStyleId`、安卓朗读
  `TtsPrefs.styleId`。唱歌这一项以前是「列表里第一个不是教师的角色」，装了几个声库就等于随机。
  系统朗读引擎的当前值也在这一页显示，并提供跳系统设置的入口——把它设成首选引擎只能由用户在那里点。
- **指南询问页是那唯一一条路线的入口之一**：选「现在带我看」就进对话页跑完 18 步，走完回第 5 页；
  中途跳过也回第 5 页，不把人丢在设置页里。不选就记 `guide_asked`，之后从主页那个按钮再开。
- **不打扰老用户**：`oobe_done` 没写过时看有没有 `style_id`——升级上来的机器早就用过，直接放过；
  全新安装两项都没有，才走这五页。
- **设置页最下面可以重跑**：只回退「初次设置做完了」这条标记，语言、加速、API 端口、声库、工程都不动。

## ## 七之三一、0.34.0：一条路线走完六块功能，入口留在主页

0.33.x 只有对话页和唱歌页能被带着走。页面一多，逐页挂按钮就变回「到处是入口」。这一版改成一条固定路线：

```
对话页 → 声库 → 唱歌 → 单句合成 → 系统朗读 → 设置与 API
```

- **每段自己收尾**：最后一步的按钮写「下一站：xx」，点了把用户带过去，下一页在 `onCreate` 末尾重新盖上遮罩；
  六段走完回对话页，并把导览用的 Activity 从栈上清掉（`CLEAR_TOP | SINGLE_TOP`），不会留下一串空页面。
- **入口收敛，但该留的留**：主页工具栏常驻一个引导图标（不是溢出菜单里的一项）；首次启动的询问还在，
  选跟随即开始整条路线；设置页那张卡也还在，进的是文字版目录。三个入口都通向同一套内容，只是深浅不同。
- **气泡改 Material 3**：`MaterialCardView`（Elevated）+ `TextButton` + filled 按钮，文字走
  `colorOnSurface` / `colorOnSurfaceVariant`，高亮圈取主题 `colorPrimary`，遮罩 70% 黑。原来那套写死的
  深色卡片在浅色主题下像另一套 UI，现在跟着主题走。首次询问也换成 `MaterialAlertDialogBuilder`。
- **跳过只停这一条**：气泡右上「跳过引导」不再把用户送去下一页，直接收掉遮罩留在当前页。

## 七之三十、0.33.0：遮罩盖住界面，在真页面上手把手点

上一版把指南拆成步骤，位置还是「指南页里读卡片」——读完切回去自己找按钮。这次不再另开一页：
**引导层直接盖在真实界面上**，整屏压暗，只留一个洞给该点的地方。

- **洞与控件同一套坐标**。都在 `android.R.id.content` 里算，`offsetDescendantRectToMyCoords` 量位置，
  不拼屏幕坐标；状态栏、刘海、软键盘怎么变都对得上。洞每 400 ms 重量一次，键盘弹起把布局顶上去时跟着走。
- **那一下转发给真控件**，不是 `performClick()`。发 DOWN/UP 两条事件进去：下拉框真的会展开、按钮真的会播
  它自己的动画。这是「试用」和「演示」的区别——后者永远演得比真的顺。
- **点别处不算**。遮罩吞掉高亮区之外的触摸，免得用户点到一半顺手点到别的地方，把页面状态弄乱。
  没点对就一直停在同一个洞上，不催也不跳。
- **最后一步允许只讲解**。右上角菜单那一下会打开 PopupMenu，把遮罩顶掉，所以它是 `SHOW` 步骤：
  高亮区只是提示「东西在这里」，气泡上的按钮才推进。
- 对话页四步、唱歌页四步，够走完一次最小闭环。其余页面仍可进文字版速查，每节底部的按钮现在会
  「进那一页并直接开始对照点」。

## 七之二九、0.32.1：从「读一遍」改成「带着做」

0.32.0 的指南是九篇短文：讲清了每个功能是什么，但读完还得自己找按钮。这一版把它改成一串动作——
每章拆成步骤，屏幕上永远只有当前这一步，一条指令 + 一条「做完会看到什么」。

- **一步一张卡**：卡上先写「现在按哪里」（第二人称祈使句），再写「做完会看到什么」。后半句是可验证的判据：
  看到下拉框弹开、看到进度条走完、听到第一声——用户不用猜自己有没有做对。
- **已完成步骤折成对勾行**：留在当前卡的上方，往下滚也不会忘记做到第几步。点过「下一步」就是对勾，
  不需要另外记状态；旋转屏幕时 step 会随 `onSaveInstanceState` 回来，不会退回第 1 步。
- **最后一步换成收尾**：按钮文字变成「这一节学完了」，给出「干得好」+ 一个直达真实页面的按钮 +
  「重看这一节」。学完不需要退出重进。
- **一条 item 分两半**：三语文案写在 `string-array` 里，每条用 `§` 隔开「动作 / 提示」。为什么不用两个数组：
  两个数组长度一旦不一致就会串行——第 2 步的提示会配到第 3 步的动作上，而且翻译时看不出来。
  放在一条 item 里，缺哪一半都只影响那一步。解析在 `GuideSteps`，纯 JVM，9 条单测。
- **空章节不崩**：`clamp(step, total)` 在 `total = 0` 时返回 0，`percent` 返回 0，Activity 走「还没有步骤」的兜底分支。
  以后加章节忘了填数组，是缺内容而不是闪退。

## 七之二八、0.32.0：一打开就知道该按哪

0.31.0 之后，这个应用已经有九块功能：对话、单句合成、唱歌、声库、系统朗读、本地 API、三种工程文件、
语言、日志。对每天用的人来说菜单是肌肉记忆；对第一次装上的人来说，八个溢出菜单项就是一道墙——
「我该先点哪个」比「怎么点」难得多。这一版补一份应用内指南。

- **目录与正文同一页**：指南是边看边试的东西。如果正文是第二个 Activity，从第 5 节按返回会回到桌面，
  而不是回目录——用户期待的是后者。所以 `GuideActivity` 用一个 `ScrollView` 装两种模式，返回键直接退出整份指南。
- **允许从任意一节开始**：目录里九行都能点，点哪节进哪节；同页还留着「上一节/下一节」，但它只负责在这一节序列里挪动，
  到最后一节变成「完成」。不想听完全程的人，看完第 3 节就能直接去下载声库，不必被「下一步」逼着走完第 9 节。
- **每节末尾给一个直达按钮**：讲完声库就给「打开声库管理」，讲完系统朗读就给「打开系统朗读设置」。
  指南最常见的失败不是看不懂，而是看懂了却找不到那个页面。
- **首次启动只问一次**：`ChatActivity` 在引擎热启动之后弹「要看操作指南吗？」。`post` 排队而不是立刻弹，
  是因为首帧还在装引擎，这时候盖一个半屏对话框，用户只会觉得卡。选「跳过」也写标记——
  问过一次就不该再问，跳过的人只是不需要教学，不是不需要这份文档。
- **「问过」与「看完」分开记**：`UiPrefs.guideAsked` 只记录弹窗是否出现过。指南页本身没有「已读」状态，
  它永远能从对话页菜单和设置页的卡片重新打开——所以跳过之后不会出现「再也找不到指南」这种事。
- **文案写在 `string-array` 里**：每章一个数组，`# ` 开头的项渲染成小标题，其余是正文段落。
  这样加一节只改资源和 `GuideCatalog.chapters` 两处，不用碰排版代码；三语也天然对齐（缺一条会被构建拦住）。
- **下标一律过钳制**：`GuideCatalog.clamp` 把任何外部下标夹进 `0..8`。旋转屏幕时 `onSaveInstanceState` 带回的旧下标、
  以后从通知或快捷方式传进来的参数，都不会把页面顶到越界。目录用 `-1` 单独表示，不混进章节序列。

## 七之二七、0.31.0：导入自己的声库

到 0.30.x 为止，声库只有两条进来的路：随包内置的 `0.vvm`，和从 GitHub 官方仓库下载。
自己训出来的 `.vvm` 反而进不来——`filesDir/voicevox/models/` 是应用私有目录，手机上没 root 谁也塞不进去。
这一版补上「选文件 → 拷进来 → 立刻能用」。

- **一个菜单项**：声库页右上角「导入声库…」调系统文件选择器。`.vvm` 没有公认 MIME，只能放开 `*/*`
  让用户自己挑，选错了由落盘校验挡回去——校验比按 MIME 过滤可靠，也不会出现「文件灰着选不了」。
- **同一套安全边界**：先写 `.part` 再改名（拷到一半被系统杀掉不会留下半个文件被当成声库）；
  落盘前用 CORE 的 `VoiceModelFile` 真解析一次（随手选的 zip / 图片在这里就失败，不会等到下次启动把角色表带崩）；
  按 model id 去重（`loadedModels` 只按文件名去重，挡不住「同一个声库换个名字再导一次」）。
- **名字先规范化**：provider 给的 `DISPLAY_NAME` 什么都可能有——带整条路径（`primary:Download/x.vvm`）、
  没有后缀（`document`）、带非法字符。统一取末段、清洗字符、补 `.vvm`，主体限 64 字符、后缀一定留着。
- **与内置包同名的直接拒绝**：覆盖 `0.vvm` 会让引擎里已加载的 model id 和内置 `s0.vvm` 撞车，
  目录表也会把你的文件当成「官方包已安装」。
- **文件管理器里也能开**：清单里给 `.vvm` 另加一组 VIEW 过滤器（带/不带 MIME 各一条），
  点文件 → 用本 App 打开 → 直接落到声库页并开始导入。路由只认扩展名 + zip 魔数（`PK\x03\x04`），
  不掺进工程那套文本判定。
- **「我的声库」分组**：不在官方目录里的 `.vvm`（这里导入的、GitHub 页装的）单独成组，带数量标题、
  可单独删除，容量也计入统计。
- **不支持热替换**：声库只有 `loadVoiceModel`，没有卸载单个模型的接口。想换同一个角色的新版本，
  先删旧的再重启——这条限制在失败提示里写清楚了，不让用户反复试同一个文件。

## 七之二六、0.30.0：把文件关联交给安卓（在文件管理器里双击就能开）

0.29.0 把「认哪种格式」解决了，但入口还是 App 自己的选择器：文件管理器里点一个 `.vvproj`，
系统压根不知道这个 App 能开它——「用其他应用打开」里没有它。这一版把能力登记给系统。

- **一个透明路由页**：`OpenWithActivity`（`Theme.VoicevoxPort.OpenWith`，无布局、`noHistory`、
  `excludeFromRecents`），清单里注册 `.vvproj` / `.vvmproj` / `.ustx` / `.ust` 四种后缀。界面上仍然只有一个图标，
  分享面板也不会多出一堆入口。
- **为什么是两条过滤器**：`content://` 与 `file://` 各一条 scheme，另外**有 mimeType 和没有 mimeType 各一份**。
  部分 provider 不报类型，Intent 的 `type` 为 null 时只有「不声明 mimeType」的过滤器才命中；
  而声明了 `*/*` 的那条负责接住「按扩展名给了 `application/octet-stream`」的文件管理器。
- **`<data android:host="*"/>` 不是装饰**：`pathPattern` 要和 authority 一起才参与匹配，缺了 host
  就只剩 scheme 生效、路径规则等于白写。`host="*"` 会被解析成「任意主机」，`file://`（host 为空）
  与 `content://media/...` 都能命中。
- **判内容，不判扩展名**：`.vvproj` 一个扩展名装说话和唱歌两种工程，照扩展名只能猜「唱歌」，
  于是打开说话工程的人会看到一个空钢琴帘。路由页读文件头（上限 16 MB）交给 `ProjectBinder.detect`：
  说话进说话页，唱歌（含 `.ustx` / `.ust` / `.vvmproj`）进唱歌页；内容读不出来才退回扩展名。
- **不抢跑**：路由页只判类型，不解析。解析仍由目标页在引擎/歌手就绪后做（0.29.0 的 `EXTRA_IMPORT_URI`）——
  早一步解析，styleId 会落回默认声、歌唱轨会没歌手，导出就是静音。
- **不注册 `ACTION_SEND`**：SEND 的 data 是空的（URI 在 `EXTRA_STREAM`），`pathPattern` 没有 scheme 可用、
  等于失效，写上只会让这个 App 出现在每一个分享面板里。路由页仍然能处理 SEND，只是不从分享面板入口。
- **顺带**：后缀表公开成 `ProjectBinder.EXTENSIONS` / `isSupportedName()` / `guessByName()`，
  清单里的 `pathPattern` 与代码共用同一份，日后改一处不会走散。

## 七之二五、0.29.0：三种格式绑在一起（一个入口 + `.vvproj` 自判说话/唱歌）

0.28.0 之后手里有三种工程格式，但入口是三个菜单、各有各的导入函数，用户得先知道自己拿的是哪一种；
`.vvproj` 更麻烦——VOICEVOX 编辑器**同一个扩展名装两种工程**，说话和唱歌只差顶层是 `talk` 还是 `song`，
点错页面必然失败。这一版把判断从人脑搬到代码里。

- **判定只看内容**：`ProjectBinder.detect` 先 trim BOM/空白，再看是不是 JSON；`format == voicevox-mobile-project`
  是自家格式，`ustxVersion:` 开头是 USTX（**YAML，不是 JSON**），带 `[#VERSION]` 的是 UST，剩下按
  `talk` / `song` 数内容量。扩展名只在内容判不出来时兜底——因为扩展名可以随手改。
- **说话还是唱歌按内容量**：数 `talk.audioItems` 里能念的文本（空白不算，和 `VvProj.parse` 的跳过规则一致）、
  数 `song.tracks` 里的音符。哪边有内容算哪边；两边都有就取多的一边，并在判定结果里写明
  「两种都有（talk N 条 / song M 音）」，界面上照实说，不装作没这回事。
- **判错也不出错**：唱歌页收到说话工程就把 URI 交给 `ChatActivity`，说话页收到唱歌工程就交回 `SongActivity`，
  两边都用 `EXTRA_IMPORT_URI` 传参，落地后**等歌手/声库列表就绪再导**——早一秒导入，整轨就没有歌手，
  导出来是静音。
- **`.vvmproj` 绑定外壳**：`links` 段记下 `.ustx` / `.vvproj` 写到哪（名字 + URI），导出成功时
  `takePersistableUriPermission` 拿长期写权限，菜单随即多出「同步到 xxx.ustx」，点一下直接写回。
  写不进去（文件被删、权限被收）就清掉绑定并提示重选路径，不假装成功。
- **老格式一字节没变**：绑定只活在 `.vvmproj` 里，`.ustx` / `.vvproj` 的写出内容与 0.28.0 完全一致，
  别人的编辑器看不到也不受影响。

## 七之二四、0.28.0：自创第三种格式 `.vvmproj`（颤音与力度有地方存了）

`.ustx` 和 `.vvproj` 都是别人家的格式，装不下这个 App 能编的表情：USTX 的 vibrato 是 OpenUtau 的语义，
VVPROJ 连力度曲线都没有，两者都没有「逐点的音量倍率」。所以调完颤音和强弱一导出，就只剩下直音，
唯一的副本是那份自动保存的草稿——换台机器就没了。这一版补上第三种格式，**两种老格式照旧能读能写**。

- **它是什么**：一份 JSON 文本（`format: "voicevox-mobile-project"`、`version: 1`），能进 git、能手改。
  音符写成对象，颤音只在真的颤的时候才写 `vibrato` 块；曲线点写成
  `{"position":0,"semitone":-0.5}` / `{"position":0,"gain":1.35}`；音频轨只存文件名、时长、峰值、路径，
  **不内嵌音频本体**——否则几百 KB 会变成几十 MB，还不能 diff。
- **哪里用**：唱歌页菜单「导入工程 / 导出工程」。导入后状态栏报「几轨、几个音、几个颤音、几个力度点」，
  一眼能看出表情有没有跟上来。延音 `+` 原样存在文件里，不在写入时预先合并（合并是渲染时的事）。
- **兼容**：读文件一律「未知字段忽略、缺失字段给默认值」。音频缓存被系统清掉、或工程来自另一台机器时，
  只跳过那条音频轨并计数，歌唱轨照常打开；0 长度的音符读入即丢（引擎拒唱，留着只会让渲染崩）。
- **导出提醒**：存 `.ustx` / `.vvproj` 时若有颤音或力度，先弹一句「这两种格式存不下，想要完整保存请另存
  `.vvmproj`」，不再让人默默丢成果。
- **草稿同源**：草稿和工程文件现在共用 `ProjectFile` 一套序列化。0.26 就吃过亏——草稿存了颤音、导出没存，
  两边字段慢慢对不上；现在改一处两边同时生效。

## 七之二三、0.27.0：「＋」延音（OpenUtau 同款）

一首歌里同一个字要拖两拍半，UST/USTX 的老办法是再画一个音符、歌词写 `+`——它**不重新发音**，只把前一个音拉长。
OpenUtau 的钢琴帘就把它画成浅色块加一个 `+`。这一版把它做成了从数据到渲染的一条链：

- **合并视图**：`SongScore.effectiveNotes()` 把 `+` 并进前音（`+` 自己不发音），切段、切窗口、导出、
  送引擎全都读这份。关键点是「合并必须在切窗口之前」：`+` 和前音其实是同一个音，窗口边界若落在两者之间，
  后一窗会重新起音，听起来就是「同一个字唱了两遍」。
- **规则按 OpenUtau 来**：忽略 `+` 自己的音高（延音不参与合成，按它自己的音高只会让屏幕和声音对不上）、
  连续几个 `+` 依次接到同一个音上、用**终点差**而不是时长相加（`+` 被拖开一点不会把前音撑过头）。
- **兜底**：第一个音就是 `+`（没有前音）时退化成可唱的「ー」；单个音合并后夹在 30 秒——`frameSynthesis`
  的注意力是 O(n²)，误操作把音拉到几分钟，原生层直接 abort（就是 0.27.0 修的那种闪退）。
- **编辑**：菜单「延音（＋）」把选中音符变成延音，自动贴到前音末尾、音高跟随前音、清掉它自己的颤音
  （颤音按音符起点算，套在延音上会从接缝处重新起颤）；选中的已经是延音时，同一个菜单项变成「取消延音」，
  改写回能唱的「ー」。手打 `+` 也行，导入 UST/USTX 会保留原来的 `+` 并自动贴合。
- **画法**：延音音符一律画在**它延续的那个音**的行上、灰底 + 虚线边框 + `＋`：挪到别的音高时视觉上会立刻
  跳回去，不会被误解成「延音也能变调」。

## 七之二二、0.27.0：导出重写（修掉中途闪退、加 MP3）

上一版还在报「导出到一半就闪退」，这一版把整条导出链路拆了重建，先说根因。

- **真凶在切段，不在混音。** `SongScore.chunks()` 算「这一段能装多少帧」时**只把音符时长相加**，
  音符之间的休止完全不计数。真实歌曲有前奏、间奏、句间空拍，于是总有个位置被切出「音符没几个、
  谱面却长达几分钟」的段；`toEngineScore()` 把空拍补成休止后这个段要合成上万帧，`frameSynthesis` 的
  注意力是 O(n²)，原生层申请不到内存直接 `abort`。进程当场没了，Java 收不到异常，崩溃日志也写不出来，
  所以以前只能看到「导出一半就没了」。播放从不闪退，因为播放走 `SongProject.windows()`——按**真实时间**
  切窗，2048 帧封顶。
- **改法**：预算按段的**真实跨度**算（`framesOf(end - start)`），长休止被切成若干**纯静音段**；
  `render()` 遇到没有音符的段直接写 16bit 静音，根本不用调引擎。静音段长度按**绝对 tick** 对齐
  （`round(chunk.endTick * secondsOf(1) / SECONDS_PER_FRAME)`），避免逐段四舍五入累积丢帧——
  实测 11 个段会丢 13 帧，差不多 0.14 秒。
- **新增 `SongExporter`**：512 帧（≈5.5 秒）一个窗口，每窗「渲染可听轨 → `mixTo` → 交给 sink」。
  WAV 的 sink 先写占位头、`close()` 回填 RIFF/data 长度；MP3 的 sink 直接喂 `Mp3Writer`。
  中间文件每窗就删，峰值内存是一块 4096 采样，以前「整轨写临时 WAV 再读回来混」的做法彻底没了。
- **MP3 用 jump3r**：Android 只有 MP3 解码（MediaCodec 不给编码器），所以内置 LAME 3.98.4 的纯 Java
  移植。注意 jump3r 自带的 `lowlevel.LameEncoder` 依赖 `javax.sound.sampled`，Android 上没有，
  必须直接走底层 `mp3.Lame`，并把 `lame/bs/id3/p/qu/qupvt/rv/tak/vbr/mpg/intf` 全部 `setModules`
  接上——少接一个，`lame_init_params` 就是空指针。产物是 24 kHz / 立体声 / 128 kbps CBR，不写 Xing 头。
- **失败隔离**：单轨单窗合成失败只记一次失败并用静音顶上，导出结束提示「有 N 段没合成成功」；
  以前一处失败就整次白做。菜单里还有「取消导出」，取消会删掉半成品。
- **`diag/export.log`**：每窗一行（tick 区间 / 帧数 / 音符数 / 源数 / 耗时 / 堆占用），
  `CrashLog.report()` 会把这最后 80 行一起带进「分享诊断日志」。原生 abort 时进程内日志陪葬，
  只剩这个文件能说明死在第几窗。
- **两处安全夹取**：调音曲线的 f0 必须落在 40–2000 Hz、力度 `gain` 夹在 0–4 倍，非有限值直接当清音/跳过，
  避免把 NaN 交给原生合成器——那同样是一条 abort 路径。

## 七之二一、0.26.0：把「编辑手感」补齐（撤销 / 多选 / 吸附 / 力度 / 颤音 / 循环）

这一版不是新引擎能力，而是把手机上调一首歌真正卡手的地方补上，对照 OpenUtau 手机端的工具条：

- **撤销 / 重做**：`SongActivity` 里两张快照栈（`TrackSnapshot` = 音符 + 调音曲线 + 力度曲线），
  上限 60 步。关键在「一步 = 一整个手势」：`PianoRollView` 在按下音符/开始画曲线时回调
  `onEditBegin()` 拍快照，抬手（`onScoreChanged`）才真正入栈；拖动和画曲线都只算一步，
  不会出现「撤销一次退一个像素」。对话框类改动（改歌词、拆音、移调、颤音）直接 `pushUndo()`。
- **多选**：`PianoRollView.selected` 从单个 `Int` 换成 `LinkedHashSet`；`selectedIndex` 保留成
  「最后一个选中」的兼容属性。选择工具里点已选中的音符保留整组、点别的改成单选；框选工具拉矩形，
  按「tick 区间相交 + 音高行落在矩形内」判定。拖动时整组共用一个增量，并用整组的 min/max 一起限位，
  这样贴到音域边界时相对节奏不会散。
- **吸附**：`snapDiv`（8/16/4/0）存进 `UiPrefs`。新建音符对齐网格、拖动按「主音符起点」对齐、
  改时长对齐到格；关掉吸附就是逐 tick 自由拖。
- **力度曲线**：`SongScore.volumeEdit`（`VolumePoint(position, gain)`，1.0 = 原样）。
  引擎的 `FrameAudioQuery.volume` 本来就是逐帧数组，`SongRenderer.applyVolume()` 直接乘上去，
  不需要改引擎。和调音曲线一样按 1/16 拍取桶、线性插值。
- **颤音**：`SongNote` 加 `vibratoDepth/Rate/Delay` 三个字段，渲染时 `vibratoOf()` 生成
  「正弦 × 头段淡入 × 尾部 12% 收回」，加到 f0 的半音偏移上——不需要引擎参数，也不用污染用户画的曲线。
- **按帧一次采样**：原来的 `applyPitch` 每帧调一次 `score.semitoneAt()`，而那个实现每次都
  `sortedBy` 整个曲线；两万个点 × 五十万帧会直接把播放拖死。现在曲线先排序一次，
  用指针顺着帧号推进（`sampleCurve()`），复杂度 O(帧数 + 点数)。颤音也改成「每个音符只扫自己的帧区间」。
- **循环播放**：`SongProject.windows(maxFrames, from, until)` 多一个终点，`renderSegments(endTick=...)`
  透传；一段播完、后面没有了就把 `readySegments[0]` 重新丢给 `MediaPlayer` ——段文件都还在，
  循环不重新合成，改完一个尾音循环试听几乎是瞬时。
- **渲染波形**：`SongRenderer.peaks(file)` 解 16bit PCM 取每桶峰值，`onSegment` 回调里在渲染线程算好，
  UI 只负责把 `WaveChunk` 加进 `roll.renderWaves`；卷帘底部那条半透明波形就是「已经合成到哪儿」。

已知取舍：颤音与力度暂不写进 `.ustx` / `.vvproj`（这两种格式里各自的表达方式不同，先保证 App 内和
WAV 导出正确）；草稿 `SongDraft` 会存，老草稿缺字段按「不颤、1.0 倍」读。

## 十一、下一步可做

- 唱歌分段之间用 `setNextMediaPlayer` 预挂，消掉切文件的那几毫秒（现在段间仍有一次 `prepare()`）。
- 用户词典（`UserDict`）导入，`TMPDIR` 已就绪；官方 API 的 `/user_dict*` 目前返回 501。
- 官方 API 的 `/speaker_info` 目前图标/立绘/试听留空（不打包官网素材），要显示就得自带素材并确认授权。
- `.vvproj` / `.ustx` 导出时音频轨被丢弃且界面无提示，需要补一个「音频轨不随工程导出」的提醒。
- 真机验证缺口：`MediaPlayer` 段间播放、双指缩放手势、`MediaCodec` 解码音频轨都只在桌面验证过逻辑，
  还没在真机上跑过完整流程。
