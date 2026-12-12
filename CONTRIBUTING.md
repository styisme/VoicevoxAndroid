# Contributing

**简体中文** · [繁體中文](CONTRIBUTING.zh-TW.md) · [English](CONTRIBUTING.en.md) · [日本語](CONTRIBUTING.ja.md) · [한국어](CONTRIBUTING.ko.md)

提交前请先读完本约定。本项目的难点集中在 JNI 边界、模型生命周期与音频时间轴，不在界面层；
先对齐这些约束，可以避免多数返工。

## 开发环境

| 组件 | 版本 |
| --- | --- |
| JDK | 17（`jvmTarget = 17`，AGP 8.5.2 要求） |
| Gradle | 8.7+（仓库自带 wrapper，直接 `./gradlew`） |
| Android SDK | 34（Build-Tools 34.0.0，**没有** android-35 也能编） |
| Kotlin | 1.9.24 |
| NDK | 不需要——native 部分全在官方 AAR / 预编译 `.so` 里 |

`local.properties` 写 `sdk.dir`，已被 gitignore；CI 里用 `ANDROID_HOME`。

## 构建

最短路径（详见 [README「构建」一节](README.md#构建)）：

```bash
tools/fetch-assets.sh                       # 拉词典 + 音源 + onnxruntime（约 440 MB）
./gradlew --no-daemon :app:assembleDebug    # 产物 app/build/outputs/apk/debug/app-<abi>-debug.apk
./gradlew --no-daemon :app:testDebugUnitTest
```

仓库**不包含** `app/src/main/assets/models/`、`app/src/main/assets/dict/`、`dist/` 与任何 APK，
请不要在 PR 里提交它们（`.gitignore` 已挡）。

## 法务文本只有一份

`LICENSE`、`LICENSE-SCOPE.md`、`THIRD-PARTY-NOTICES.md` 只维护根目录那一份，
构建时由 `copyLegalDocs` 复制进 `assets/legal/` 供 App 内「许可与署名」页显示。
**不要**在 `app/src/main/assets/` 下另建一份副本；改条款只改根目录，然后跑
`tools/check-legal.sh <apk>` 确认它确实进了包。

## 文档五语约定

对外文档一律五份，中文为默认文件名：

| 文档 | 简体中文 | 繁體中文 | English | 日本語 | 한국어 |
| --- | --- | --- | --- | --- | --- |
| README | `README.md` | `README.zh-TW.md` | `README.en.md` | `README.ja.md` | `README.ko.md` |
| CHANGELOG | `CHANGELOG.md` | `CHANGELOG.zh-TW.md` | `CHANGELOG.en.md` | `CHANGELOG.ja.md` | `CHANGELOG.ko.md` |
| CONTRIBUTING | `CONTRIBUTING.md` | `CONTRIBUTING.zh-TW.md` | `CONTRIBUTING.en.md` | `CONTRIBUTING.ja.md` | `CONTRIBUTING.ko.md` |
| 许可范围 | `LICENSE-SCOPE.md` | `LICENSE-SCOPE.zh-TW.md` | `LICENSE-SCOPE.en.md` | `LICENSE-SCOPE.ja.md` | `LICENSE-SCOPE.ko.md` |
| 第三方组件 | `THIRD-PARTY-NOTICES.md` | `.zh-TW.md` | `.en.md` | `.ja.md` | `.ko.md` |
| 本地 API | `docs/API.md` | `docs/API.zh-TW.md` | `docs/API.en.md` | `docs/API.ja.md` | `docs/API.ko.md` |
| AI 参与声明 | `AI_DISCLOSURE.md` | `AI_DISCLOSURE.zh-TW.md` | `.en.md` | `.ja.md` | `.ko.md` |
| AI 开发规范（采纳副本） | `docs/AI-DEVELOPMENT-GUIDELINES.md` | `.zh-TW.md` | `.en.md` | `.ja.md` | `.ko.md` |
| 开发环境约束 | `docs/DEVELOPMENT-CONSTRAINTS.md` | `.zh-TW.md` | `.en.md` | `.ja.md` | `.ko.md` |

三条硬规则：

1. **改一处改五处**：只改一个语言版本视为半成品 PR，CI 的 `Check docs in five languages` 会对结构问题直接失败；
2. **顶部切换行**：紧跟一级标题，形如 `**简体中文** · [繁體中文](README.zh-TW.md) · [English](README.en.md) · [日本語](README.ja.md) · [한국어](README.ko.md)`，五份互链且用相对路径；
3. **`LICENSE` 例外**：MIT 原文只有英文版有效，另附 `LICENSE.zh-CN.md` / `LICENSE.ja.md` 作为参考译本，开头必须写明「非正式译本，
   以英文原文为准」。

提交前本地跑一遍 `bash tools/check-docs.sh`（检查五份是否齐全、切换行是否互链、日文版是否残留简体中文用词，
并把五语的版本徽章、`versionCode` 与用例数对齐 `app/build.gradle.kts` 与实测单测条数）。
新增文档时把文件名加进 `tools/check-docs.sh` 的 `DOC_BASES` 数组，否则校验不会覆盖到它。

## 代码约定

- 单 Activity 一件事：对话、设置、声库、唱歌各自独立，共享逻辑放 `VoicevoxEngine` / `SongRenderer`；
- **所有引擎调用必须串行**：`VoicevoxEngine` 的方法都标了 `@Synchronized`，新方法请照做，
  底层 `Synthesizer` 不是线程安全的；
- 长任务只在 `worker`（单线程 Executor）上跑，UI 用 `ui.post`；`renderToken` 自增用来取消；
- 所有用户可见文字进 `strings.xml`，**五语同步**（`values/` 英文、`values-zh-rCN/` 简体、`values-zh-rTW/` 繁体、`values-ja/` 日文、`values-ko/` 韩语），禁止硬编码；缺条目会静默回落英文；
- 颜色/间距走主题属性（`?attr/colorSurface`、`?attr/colorPrimary`），不要写死色值；
- 注释用中文，写「为什么」而不是复述「做了什么」；涉及音频时间轴的地方请标清单位（tick / 帧 / 采样）；
- 纯逻辑（切段、导入导出、缓存键）尽量放进可单测的类，配套在 `app/src/test` 加用例。

## 音频时间轴的三条铁律

以下三条约束来自已发生过的缺陷，新增代码必须遵守：

1. **tick 是唯一时间基准**（1 拍 = `tpq` tick），不要用秒做中间量；
2. `SongScore.chunks()` 的第 0 段从 tick 0 起、之后每段从上一段终点起——否则前奏与段间空拍会被吃掉（0.18.1 修过）；
3. 引擎要求谱面首尾都是休止，`toEngineScore()` 负责补齐；不要绕过它直接手搓 `Score`。

## 提交信息

Conventional Commits，正文写清动机与验证方式：

```
feat(api): 补 /sing_frame_f0 与 /sing_frame_volume
fix(export): 导出保留前奏空白
docs: 补 LICENSE-SCOPE 与 licenses/
```

一个提交只做一件事；格式化/重排不要混在功能提交里。

## Pull Request

请附：

1. **动机**：解决什么问题，为什么是这个方案；
2. **影响面**：是否改动缓存键、谱面结构、API 协议（会影响到已装用户）；
3. **验证**：跑了哪些命令、跑过哪些单测；没有真机验证请明确写「未验证」；
4. **五语检查**：新增文案是否 en / zh-rCN / zh-rTW / ja / ko 齐全；
5. **许可**：新增第三方代码/模型/字体时，请同时在 `THIRD-PARTY-NOTICES.md` 与 `licenses/` 补条款。

## 关于 AI 生成代码

本项目大量使用 AI 辅助，这不禁止，但要求**披露与负责**：

- 在 PR 描述里说明哪些部分由 AI 生成、你是否逐行审阅；
- AI 生成的代码必须能通过 `:app:testDebugUnitTest` 与 `:app:assembleDebug`；
- 不要提交「看起来能跑」但没验证过的 JNI/并发/音频时间轴代码；
- 遵循 [AI 开发规范](https://github.com/styisme/ai-development-guidelines)。

## 报告问题

Issue 里请带上：设备型号 / Android 版本 / ABI、APK 版本（「关于」页可见）、复现步骤、
以及 `adb logcat` 中 `voicevox`、`SongRenderer`、`AndroidRuntime` 相关片段（如有）。
涉及合成的问题请注明：用的是哪个 `.vvm`、哪个 styleId、是否多轨、是否导出 WAV。
