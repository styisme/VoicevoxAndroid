# Contributing

[简体中文](CONTRIBUTING.md) · **繁體中文** · [English](CONTRIBUTING.en.md) · [日本語](CONTRIBUTING.ja.md) · [한국어](CONTRIBUTING.ko.md)

提交前請先讀完本約定。本專案的難點集中在 JNI 邊界、模型生命週期與音訊時間軸，不在介面層；
先對齊這些約束，可以避免多數返工。

## 開發環境

| 元件 | 版本 |
| --- | --- |
| JDK | 17（`jvmTarget = 17`，AGP 8.5.2 要求） |
| Gradle | 8.7+（倉庫自帶 wrapper，直接 `./gradlew`） |
| Android SDK | 34（Build-Tools 34.0.0，**沒有** android-35 也能編） |
| Kotlin | 1.9.24 |
| NDK | 不需要——native 部分全在官方 AAR / 預編譯 `.so` 裡 |

`local.properties` 寫 `sdk.dir`，已被 gitignore；CI 裡用 `ANDROID_HOME`。

## 建置

最短路徑（詳見 [README「建置」一節](README.md#建置)）：

```bash
tools/fetch-assets.sh                       # 拉詞典 + 音源 + onnxruntime（約 440 MB）
./gradlew --no-daemon :app:assembleDebug    # 產物 app/build/outputs/apk/debug/app-<abi>-debug.apk
./gradlew --no-daemon :app:testDebugUnitTest
```

倉庫**不包含** `app/src/main/assets/models/`、`app/src/main/assets/dict/`、`dist/` 與任何 APK，
請不要在 PR 裡提交它們（`.gitignore` 已擋）。

## 法務文字只有一份

`LICENSE`、`LICENSE-SCOPE.md`、`THIRD-PARTY-NOTICES.md` 只維護根目錄那一份，
建置時由 `copyLegalDocs` 複製進 `assets/legal/` 供 App 內「許可與署名」頁顯示。
**不要**在 `app/src/main/assets/` 下另建一份副本；改條款只改根目錄，然後跑
`tools/check-legal.sh <apk>` 確認它確實進了包。

## 文件五語約定

對外文件一律五份，中文為預設檔名：

| 文件 | 简体中文 | 繁體中文 | English | 日本語 | 한국어 |
| --- | --- | --- | --- | --- | --- |
| README | `README.md` | `README.zh-TW.md` | `README.en.md` | `README.ja.md` | `README.ko.md` |
| CHANGELOG | `CHANGELOG.md` | `CHANGELOG.zh-TW.md` | `CHANGELOG.en.md` | `CHANGELOG.ja.md` | `CHANGELOG.ko.md` |
| CONTRIBUTING | `CONTRIBUTING.md` | `CONTRIBUTING.zh-TW.md` | `CONTRIBUTING.en.md` | `CONTRIBUTING.ja.md` | `CONTRIBUTING.ko.md` |
| 許可範圍 | `LICENSE-SCOPE.md` | `.zh-TW.md` | `.en.md` | `.ja.md` | `.ko.md` |
| 第三方元件 | `THIRD-PARTY-NOTICES.md` | `.zh-TW.md` | `.en.md` | `.ja.md` | `.ko.md` |
| 本地 API | `docs/API.md` | `docs/API.zh-TW.md` | `docs/API.en.md` | `docs/API.ja.md` | `docs/API.ko.md` |
| AI 參與聲明 | `AI_DISCLOSURE.md` | `.zh-TW.md` | `.en.md` | `.ja.md` | `.ko.md` |
| AI 開發規範（採納副本） | `docs/AI-DEVELOPMENT-GUIDELINES.md` | `.zh-TW.md` | `.en.md` | `.ja.md` | `.ko.md` |
| 開發環境約束 | `docs/DEVELOPMENT-CONSTRAINTS.md` | `.zh-TW.md` | `.en.md` | `.ja.md` | `.ko.md` |

三條硬規則：

1. **改一處改五處**：只改一個語言版本視為半成品 PR，CI 的 `Check docs in five languages` 會對結構問題直接失敗；
2. **頂部切換行**：緊跟一級標題，形如 `**繁體中文** · [简体中文](README.md) · [English](README.en.md) · [日本語](README.ja.md) · [한국어](README.ko.md)`，五份互鏈且用相對路徑；
3. **`LICENSE` 例外**：MIT 原文只有英文版有效，另附 `LICENSE.zh-CN.md` / `LICENSE.ja.md` 作為參考譯本，開頭必須寫明「非正式譯本，
   以英文原文為準」。

提交前本地跑一遍 `bash tools/check-docs.sh`（檢查五份是否齊全、切換行是否互鏈、日文版是否殘留簡體中文用詞，
並把五語的版本徽章、`versionCode` 與用例數對齊 `app/build.gradle.kts` 與實測單元測試條數）。
新增文件時把檔名加進 `tools/check-docs.sh` 的 `DOC_BASES` 陣列，否則校驗不會覆蓋到它。

## 程式碼約定

- 單 Activity 一件事：對話、設定、聲庫、唱歌各自獨立，共享邏輯放 `VoicevoxEngine` / `SongRenderer`；
- **所有引擎呼叫必須序列**：`VoicevoxEngine` 的方法都標了 `@Synchronized`，新方法請照做，
  底層 `Synthesizer` 不是執行緒安全的；
- 長任務只在 `worker`（單執行緒 Executor）上跑，UI 用 `ui.post`；`renderToken` 自增用來取消；
- 所有使用者可見文字進 `strings.xml`，**五語同步**（`values/` 英文、`values-zh-rCN/` 簡體、`values-zh-rTW/` 繁體、`values-ja/` 日文、`values-ko/` 韓語），禁止硬編碼；缺條目會靜默回落英文；
- 顏色/間距走主題屬性（`?attr/colorSurface`、`?attr/colorPrimary`），不要寫死色值；
- 註釋用中文，寫「為什麼」而不是複述「做了什麼」；涉及音訊時間軸的地方請標清單位（tick / 幀 / 取樣）；
- 純邏輯（切段、匯入匯出、快取鍵）儘量放進可單測的類，配套在 `app/src/test` 加用例。

## 音訊時間軸的三條鐵律

以下三條約束來自已發生過的缺陷，新增程式碼必須遵守：

1. **tick 是唯一時間基準**（1 拍 = `tpq` tick），不要用秒做中間量；
2. `SongScore.chunks()` 的第 0 段從 tick 0 起、之後每段從上一段終點起——否則前奏與段間空拍會被吃掉（0.18.1 修過）；
3. 引擎要求譜面首尾都是休止，`toEngineScore()` 負責補齊；不要繞過它直接手搓 `Score`。

## 提交資訊

Conventional Commits，正文寫清動機與驗證方式：

```
feat(api): 補 /sing_frame_f0 與 /sing_frame_volume
fix(export): 匯出保留前奏空白
docs: 補 LICENSE-SCOPE 與 licenses/
```

一個提交只做一件事；格式化/重排不要混在功能提交裡。

## Pull Request

請附：

1. **動機**：解決什麼問題，為什麼是這個方案；
2. **影響面**：是否改動快取鍵、譜面結構、API 協議（會影響到已裝使用者）；
3. **驗證**：跑了哪些命令、跑過哪些單測；沒有真機驗證請明確寫「未驗證」；
4. **五語檢查**：新增文案是否 en / zh-rCN / zh-rTW / ja / ko 齊全；
5. **許可**：新增第三方程式碼/模型/字型時，請同時在 `THIRD-PARTY-NOTICES.md` 與 `licenses/` 補條款。

## 關於 AI 生成程式碼

本專案大量使用 AI 輔助，這不禁止，但要求**披露與負責**：

- 在 PR 描述裡說明哪些部分由 AI 生成、你是否逐行審閱；
- AI 生成的程式碼必須能透過 `:app:testDebugUnitTest` 與 `:app:assembleDebug`；
- 不要提交「看起來能跑」但沒驗證過的 JNI/併發/音訊時間軸程式碼；
- 遵循 [AI 開發規範](https://github.com/styisme/ai-development-guidelines)。

## 報告問題

Issue 裡請帶上：裝置型號 / Android 版本 / ABI、APK 版本（「關於」頁可見）、復現步驟、
以及 `adb logcat` 中 `voicevox`、`SongRenderer`、`AndroidRuntime` 相關片段（如有）。
涉及合成的問題請註明：用的是哪個 `.vvm`、哪個 styleId、是否多軌、是否匯出 WAV。
