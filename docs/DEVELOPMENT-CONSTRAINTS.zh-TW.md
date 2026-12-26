
[简体中文](DEVELOPMENT-CONSTRAINTS.md) · **繁體中文** · [English](DEVELOPMENT-CONSTRAINTS.en.md) · [日本語](DEVELOPMENT-CONSTRAINTS.ja.md) · [한국어](DEVELOPMENT-CONSTRAINTS.ko.md)

> 採納自 [styisme/ai-development-guidelines](https://github.com/styisme/ai-development-guidelines) **v1.0.0**（CC BY 4.0）的
> 約束模板，結構未改，勾選項與清單按本倉庫實際情況填寫。

---

# 開發環境約束與驗證邊界

本文說明 VoicevoxAndroid 的實際開發條件、驗證手段與責任邊界，目的是讓接手的人一眼看出：哪些結論有實測支撐，哪些只是編譯與單測透過。

## 一、開發環境

- [x] 本地 JDK 17 與 Android SDK 34，可離線編譯（`./gradlew --offline`）
- [x] 本地 diff 工具，可逐行審閱改動
- [x] 可跑單元測試（0.47.12 共 217 例 0 失敗）
- [ ] Android Lint 未接入，CI 裡也沒有這一步
- [ ] 無 PR 流程：單人倉庫，直接推 `main`
- [ ] 不依賴雲端 CI 編譯（本地能編，CI 是第二道門禁）
- [ ] 不只在移動端開發（有桌面 JVM 可做離線驗證）

## 二、實際執行的機制

### 披露

- [x] [`AI_DISCLOSURE.md`](../AI_DISCLOSURE.md) 說明 AI 參與範圍與大致比例
- [x] `README.md`、`CONTRIBUTING.md` 連結本檔案與規範
- [x] commit message 標註 `[ai-assisted]`（0.19.1 起）

### 高危功能

- [x] 本地 HTTP API 預設關閉，需在設定頁手動開啟並可設 token
- [x] 只繫結迴環地址（程式碼寫死 `127.0.0.1`），不對區域網開放
- [ ] 沒有獨立的 `SECURITY.md`，安全相關內容分散在 README 與 `docs/API.md`
- [x] 高危功能需要顯式操作（開關 + 埠 / token 輸入）

### 門禁

- [x] CI 透過才發版：`.github/workflows/android.yml` 依次跑單測 → 文件五語自檢 → 許可自檢 → 兩個 ABI 打包 → `zipalign -c`
- [x] 產物帶版本號與 tag（`versionCode` / `versionName` + `v*` tag → Release）
- [x] `CHANGELOG.md` 記錄每次變更，中 / 英 / 日三版同步

### 驗證手段

- [x] 真機驗證：維護者在 MIUI / HyperOS 的 Android 手機上安裝每一版，覆蓋主介面、對話朗讀、設定頁、系統朗讀握手
- [x] 桌面 JVM 驗證：合成引數、分段拼接、調音與中文語調的數值結果在 JVM 上用同一套邏輯跑過
- [x] 單元測試覆蓋解析、切段、快取、握手與格式往返
- [ ] 沒有系統的聽感對比與多裝置矩陣，也沒有自動化 UI 測試

## 三、驗證邊界

> CI 透過只代表語法、依賴、打包與許可自檢正確；真機透過代表該版本在維護者手上可用。兩者都不能覆蓋所有 ROM、所有裝置與所有使用路徑。

具體到仍缺少物理裝置驗證的部分：

- `MediaCodec` 解碼匯入的音訊：依賴裝置解碼器，只在個別機型抽測；
- SAF 匯出在大檔案、第三方檔案提供方（網盤、檔案管理器）上的行為：抽測，不保證全部實現；
- 多軌混音與 MP3 編碼的聽感：以引數正確性為準，未做盲聽對比；
- 手勢邊界（極限縮放、長按拖拽、跨軌框選）：抽測，長尾問題仍可能出現；
- 系統 TTS 被各類第三方應用呼叫：只在少數閱讀類應用上驗證過；
- 韻律編輯（句界切分 / 合併、聲調核、逐音節長度）：模型與 JSON 往返有單測，但切分後重建的 AudioQuery 是否被 core 接受，只由 `runCatching` 中的 `validate()` 兜住，真機聽感尚未驗收；
- 歌唱逐音素長度：重取樣數學有單測，但 core 是否真把 `Score` 的音符 id 回填到 `FramePhoneme.noteId` 未在真機確認；id 缺失時倍率靜默不生效。

## 四、敏感模組清單

| 模組 | 驗證狀態 |
| --- | --- |
| `VoicevoxEngine`（JNI 邊界、序列化） | ✅ 真機朗讀與合成透過；native 層本身來自官方 AAR |
| `LocalApiServer`（本地 HTTP 協議解析） | ✅ 自檢端點與真實 UtauTTS 聯調過；對端明文策略仍需自行放行 |
| `SongRenderer` / `SongExporter`（分段、WAV 頭、拼接、MP3） | ✅ 單測 + 真機匯出；0.27.0 重寫後無已知閃退 |
| `TtsService` / `TtsCompat`（系統朗讀入口與握手） | ✅ 真機驗證：首選引擎可儲存、預設語言狀態正確、聆聽示例可用（0.42.1 起） |
| `ProjectBinder` / `UstxFile` / `UstFile` / `VvProj`（格式往返） | ✅ 單測覆蓋，樣本為程式生成 |
| `Prosody.kt`（句界切分 / 合併、聲調核、JSON 往返、`.vvproj` query 解析） | ⚠️ 僅單測（13 例）；重建 AudioQuery 的真機聽感未驗收 |
| `SongPhonemes.kt`（逐音素長度、幀重取樣） | ⚠️ 僅單測（8 例）；依賴 core 回填 `FramePhoneme.noteId` |
| `.github/workflows/android.yml`（釋出指令碼、簽名注入） | ✅ CI 實際執行；`apksigner verify` 已核對正式憑證 |
| `copyLegalDocs` / `LicenseActivity`（條款隨包） | ✅ 自檢指令碼逐項校驗 |

> 標註 ✅ 只代表上述範圍內的驗證透過，不代表在所有裝置上等價；⚠️ 表示只有 JVM 單測，真機驗收未完成。

## 五、約束下的取捨

單人維護、無程式碼評審、無靜態分析的倉庫，形式化的質量流程可能缺位。本專案的做法是用「披露 + 門禁（能做的部分）+ 預設關閉高危功能 + 明確標註未驗證項」承擔實質責任，而不是宣稱已經做到了全部形式責任。

這是約束下的選擇，不是對標準的否定。
