# VOICEVOX Mobile

[简体中文](README.md) · **繁體中文** · [English](README.en.md) · [日本語](README.ja.md) · [한국어](README.ko.md)

[![android](https://github.com/styisme/VoicevoxAndroid/actions/workflows/android.yml/badge.svg)](https://github.com/styisme/VoicevoxAndroid/actions/workflows/android.yml)
[![license: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![version](https://img.shields.io/badge/version-0.47.10-green.svg)](CHANGELOG.zh-TW.md)

把 [VOICEVOX CORE](https://github.com/VOICEVOX/voicevox_core) 的 JNI 層直接載入進 Android 應用程式，在手機上完成日語語音合成與歌唱合成：文字朗讀、逐句對話、鋼琴捲簾編曲、系統級 TTS 引擎、本機迴環 API，全部離線推理，不依賴 Python、VOICEVOX ENGINE 或任何線上服務。

**文件**：[使用手冊（Wiki，中 / 英 / 日）](https://github.com/styisme/VoicevoxAndroid/wiki) · [更新記錄](CHANGELOG.zh-TW.md) · [本地 API](docs/API.md) · [參與開發](CONTRIBUTING.zh-TW.md) · [許可範圍](LICENSE-SCOPE.zh-TW.md) · [第三方元件](THIRD-PARTY-NOTICES.zh-TW.md) · [條款譯本](licenses/README.md) · [AI 參與宣告](AI_DISCLOSURE.zh-TW.md)

> 原始碼是 MIT；隨包的音源模型、VOICEVOX 自建 onnxruntime 與 Open JTalk 詞典**不是** MIT。哪種用途可以、如何署名，以 [LICENSE-SCOPE.md](LICENSE-SCOPE.zh-TW.md) 為準。

## 概要

VOICEVOX 官方發行版面向桌面端（Windows / macOS / Linux），由 Electron 外殼調起本機執行的 ENGINE HTTP 服務。本專案採用另一條路徑：把 CORE 的 Java API 透過 JNI 載入進應用程式，合成完全發生在手機本地，沒有獨立的後台服務和埠依賴。

由此，一個 APK 同時承擔三種角色：

| 角色 | 內容 |
| --- | --- |
| 朗讀應用 | 輸入文字，選擇角色與風格，調整語速 / 音高 / 語調，邊合成邊播放，匯出 WAV |
| 歌唱應用 | 鋼琴捲簾錄入音符與假名歌詞，繪製音高與力度曲線，多軌合成，讀寫 OpenUtau / UTAU / VOICEVOX 工程 |
| 系統元件 | 註冊為 Android TTS 引擎供任意應用呼叫，並在本機迴環埠上提供外部聲庫介面（UtauTTS）與 MCP 端點 |

適用場景：手機上離線朗讀日語、用日語聲庫演唱、給其他應用提供離線日語朗讀引擎、在沒有 GPU 的裝置上執行 VOICEVOX。

不適用場景：朗讀標準普通話（見[中文讀音](#中文讀音實驗)）、GPU 級批次合成、需要與桌面編輯器同等精細的調音工作流。

## 功能

### 朗讀

| 能力 | 說明 |
| --- | --- |
| 對話頁 | 一條訊息一張卡片，每張卡片可單獨選聲庫、改文字、朗讀、拖動排序、刪除；草稿自動儲存 |
| 單句合成 | 文字框 + 語速 / 音高 / 語調 + 自動斷句 + 自動分行，合成後播放或匯出 WAV |
| 批次編輯 | 多選卡片後疊加或覆蓋整句引數，可統一換聲庫，可清空恢復自動韻律 |
| 連續播放 / 匯出 | 全部卡片按序朗讀；匯出為逐條 WAV 的 zip 包 |
| 引數預設 | 把語速 / 音高 / 語調 / 音量 / 前後靜音連同聲庫存為一套，點一下套用；長按刪除 |
| 使用者詞典 | 登記「寫法 → 片假名讀音」，合成前按最長匹配替換；可匯入匯出官方格式的詞典 JSON |
| 自動追蹤 | 朗讀時把當前卡片滾入視野並給正在讀的句子加底色，手動翻閱後 2.5 秒內不搶滾動 |

### 韻律編輯

長按卡片頭像進入編輯頁，編輯物件是可回存的 `ProsodyModel`，與官方編輯器的語義一致：短語（accent phrase）由若干 mora 組成，`accent` 是 1 起算的聲調核位置。

| 能力 | 說明 |
| --- | --- |
| 句界切分 | 在選中的 mora 前切一刀，左句聲調核夾取到左句末，右句聲調核按偏移折算；停頓與疑問語氣隨右句 |
| 句界合併 | 相鄰兩句合併，聲調核按 `a1 + a2 − 1` 折算並夾取，停頓取右句 |
| 聲調核移動 | 核前移 / 後移一位，音節條上核之前的音節加粗顯示 |
| 逐音節時長 | 子音 0–300 ms、母音 20–1000 ms、停頓 0–2000 ms；無子音的音節自動禁用子音滑塊 |
| 生效範圍 | 編輯結果進入 `VoiceEdit`，朗讀、匯出 `.vvproj` 與草稿恢復都按同一份資料重建 AudioQuery |
| 恢復 | 「重置」回到自動分析結果，未改動時不寫入工程檔案 |

### 歌唱

| 能力 | 說明 |
| --- | --- |
| 鋼琴捲簾 | 音域 MIDI 24–108，一拍預設 96 px（可縮放 0.25×–4×），點空白加音符，拖動改位置與時長，橫向吸附 1/16 拍、縱向吸附半音 |
| 歌詞 | 只接受假名，平假名存檔、送引擎前轉片假名；一個音符可寫多個音節，儲存時按拍（mora）自動拆開並均分時長 |
| 調音鉛筆 | 在音符上拖動寫入逐幀 f0 偏移，範圍 ±12 半音，按 1/16 拍 + 0.1 半音取整；可一鍵清除 |
| 逐音素長度 | 對選中音符設子音倍率與母音倍率（0.2–4.0），按 `FramePhoneme.noteId` 落到對應音素，改長度後重建 f0 與音量曲線 |
| 力度與顫音 | 力度曲線逐幀可畫；顫音有深度、頻率與相位三個引數 |
| 編輯手感 | 撤銷 / 重做、多選、複製貼上、迴圈區間、吸附開關、雙擊定位、延音「＋」合併音符 |
| 多軌 | 多條歌唱軌 + 音訊軌，逐軌音量 / 聲道 / 靜音 / solo；捲簾上方每軌一條泳道，音訊軌單獨一行波形（可拖起點、裁頭裁尾，泳道可隱藏），混音後輸出 |
| 長歌 | 按 4096 幀（約 43.7 秒）自動分段，段界只落在音符起點，合成時首尾只留約 1 幀靜默；分段結果進快取，改一個音只重算受影響的段 |
| 播放 | 邊渲染邊播，可從畫布任意位置起播，也可「從頭播放」 |

### 聲庫

| 能力 | 說明 |
| --- | --- |
| 內建 | `0.vvm`：四國めたん / ずんだもん / 春日部つむぎ / 雨晴はう，共 10 個風格；`s0.vvm`：約 30 個角色的歌唱模型 |
| 目錄 | core 0.17.1 全量目錄 27 個包、53 個角色、138 個風格，按需下載到應用私有目錄，下完熱載入，不用重啟 |
| 官方倉庫 | 可從 `VOICEVOX/voicevox_vvm` 的 Release 拉取目錄之外的新包，支援斷點續傳與 sha256 校驗 |
| 名字本地化 | 簡體中文用社群（萌娘百科）譯名，日文用原名，英文用羅馬字 / 意譯；表裡沒有的回落引擎原文 |

### 介面

| 能力 | 說明 |
| --- | --- |
| 語言 | 簡體中文 / 繁體中文 / English / 日本語 / 한국어，應用內切換或跟隨系統；技術日誌固定英文 |
| 外觀 | 深 / 淺色 + 動態取色（Android 12+），或固定綠色基線主題 |
| 首次設定 | 九頁引導：歡迎、條款、設定匯入、語言與外觀、預設聲庫、朗讀聲音、加速與更新、功能導覽、完成；可隨時重跑 |
| 頁面對照引導 | 遮罩蓋在真實介面上，一步步指向要點控制元件，而非另做一份圖文說明 |
| 設定搬家 | 匯出 / 匯入 JSON（不含本地 API 令牌），換裝置不必重配 |
| 更新 | 同時檢查 GitHub 與 HiWear，下載源可自選，啟動時每天自動查一次 |

## 安裝

APK 可從 [GitHub Releases](https://github.com/styisme/VoicevoxAndroid/releases) 或 [HiWear 資源頁](https://bbs.hiwear.net/resources/3506/) 取得：

| 資產 | 適用 |
| --- | --- |
| `VoicevoxAndroid-<版本>-arm64-v8a-release.apk` | 絕大多數真機（約 226 MB） |
| `VoicevoxAndroid-<版本>-x86_64-release.apk` | 模擬器與 x86 裝置（約 227 MB） |
| `SHA256SUMS-<版本>.txt` | 校驗用，下載後可 `sha256sum -c` 核對 |

要求：Android 8.0（API 26）及以上，arm64-v8a 或 x86_64。首次啟動會把內建詞典與模型解壓縮到應用私有目錄（約 290 MB），建議預留 1 GB 空間；若下載全部聲庫，另需約 1.65 GB。

首次開啟進入九頁引導：選擇語言與外觀、接受使用條款、按需匯入舊設定、確認內建聲庫、調好朗讀聲音，然後進入主介面。引導可在設定頁重跑。

> 換簽章版本（測試包轉正式包、或來自其他建置渠道）需先解除安裝：Android 不允許同包名換簽章覆蓋安裝。應用內自動更新使用同一憑證，可直接覆蓋。

## 使用

### 朗讀

對話頁是主介面。底部輸入框寫一條訊息並「傳送」，生成一張卡片；卡片頂部可為該條訊息單獨指定聲庫，正文可直接編輯，改完點「朗讀」生效。朗讀按句推進，正在讀的句子高亮。

卡片上的 ⋮ 選單提供朗讀、從這句開始播放、上移、下移、刪除。多選卡片後可批次疊加或覆蓋整句的音高與速度，也可統一換聲庫。長按頭像進入[韻律編輯](#韻律編輯)。

「單句合成」是更短的路徑：一段文字、一次合成、一個 WAV，適合快速試聽或需要一段乾淨音訊。

### 系統朗讀（TTS 引擎）

應用註冊了 `TextToSpeechService`。安裝後可在系統「設定 → 系統 → 文字轉語音 → 首選引擎」中選擇 `VOICEVOX（離線引擎）`，之後任意應用（閱讀器、瀏覽器、筆記）的朗讀按鈕都走本地推理。

- 每個「角色 / 風格」都註冊成一個系統 Voice，可在系統設定裡直接挑音色。
- 語速 `speechRate` 對映為 `speedScale = rate / 100`（限制 0.3–2.0），音高 `pitch` 對映為 `pitchScale = log₂(pitch / 100)`（限制 ±1.0）。
- 長文字按句末標點切塊（每塊 60 字，最多 64 塊），合成一塊送一塊 PCM，首字出聲不必等整段。
- 部分 ROM（華為 EMUI / HarmonyOS）在儲存首選引擎前會先發 `CHECK_TTS_DATA` 詢問語音資料是否就緒，本應用由無介面 Activity 直接應答「已就緒」，否則設定會被回退。
- 若系統頁顯示「不支援中文（中國）」或「聆聽示例」置灰：0.42.2 起預設音色名不再隨引擎預熱狀態變化。升級後在系統頁把首選引擎切到其他引擎再切回本應用一次；仍無效則開啟設定頁日誌，取 `tts` 開頭的若干行排查。

### 唱歌

入口在對話頁選單與設定頁。鋼琴捲簾上點空白加音符（預設歌詞「ら」，沿用上一個音符），拖音符主體移動、拖右邊緣改時長、長按彈窗修改歌詞 / 音高 / 刪除。

歌詞必須是假名，漢字或拉丁字母會被引擎拒收。一個音符內寫多個音節（空格分隔或連串假名均可）時，儲存時按拍自動拆開並均分時長，餘數給最後一個音，拆分前後總長不變。

走帶條上的「調音」開關把手指變成鉛筆：在音符上橫向拖動，縱向決定相對該音符升高或降低多少半音（±12，按 1/16 拍 + 0.1 半音取整）。調音值隨音符儲存，匯出時換算成逐幀絕對 Hz。

「音素長度」對話方塊（0.45.0）對選中音符設子音倍率與母音倍率：子音拉伸 k / s / t 段，母音拉伸演唱段，取值範圍 0.2–4.0，「重置 1.0」恢復引擎預設。倍率在 `createSingFrameQuery` 之後、調音寫入之前應用到幀序列，因此調音曲線仍落在正確的幀號上。

播放從畫布左側起播，滾到副歌按播放只渲染後半段；「從頭播放」用於整曲試聽。

### 工程檔案

| 格式 | 來源 | 支援 |
| --- | --- | --- |
| `.vvmproj` | 本應用自有格式 | 完整儲存音符、歌手、多軌、力度、顫音、調音、逐音素倍率，往返無損 |
| `.vvproj` | VOICEVOX 編輯器 | 讀寫朗讀與歌唱軌道；匯入時保留每個 mora 的明細，匯出優先 |
| `.ustx` | OpenUtau | 讀寫音符、音高、歌詞、拍號、BPM、多軌；匯出檔案可直接在桌面 OpenUtau 開啟 |
| `.ust` | UTAU | 以只讀為主：按塊累加還原位置，`R` / `-` 作休止，編碼按 BOM → UTF-8 → Shift-JIS 降級 |

上述檔案已註冊 `VIEW` intent，在檔案管理器中點選即可開啟，三種格式共用一個入口，按副檔名分流。

### 聲庫

「聲庫」頁列出全部 27 個官方包：內建包標「內建」且不可刪，其餘可下載、可刪除。下載先寫 `.part`，長度與 sha256 對上才改名，隨後熱載入進當前引擎。「從 GitHub 安裝」用於拉取目錄裡沒有的新包，按三條路徑降級取清單（REST API → `releases.atom` → 展開的資源頁），三者都失敗時使用上次快取。

### 本地 API 與 MCP

開啟後在本機迴環地址上提供 HTTP 服務（預設埠 8765，可選令牌），同一埠並存三套協議：

| 協議 | 字首 | 用途 |
| --- | --- | --- |
| 官方 VOICEVOX ENGINE API | `/` | 供 VOICEVOX 生態客戶端直接連線 |
| UtauTTS 外部聲庫協議 | `/v1/` | 讓 UtauTTS 把本應用登記成「外部聲庫引擎」 |
| MCP（JSON-RPC 2.0） | `/mcp` | 讓 MCP 客戶端列出角色、取 query、合成、管理使用者詞典 |

欄位、狀態碼與示例見 [docs/API.md](docs/API.md)。UtauTTS 側若報 `Cleartext HTTP traffic to 127.0.0.1 not permitted`，是該客戶端缺少 `networkSecurityConfig` 白名單，與本應用無關。

### 中文讀音（實驗）

內建中日對照表（26,704 字、3,365 詞）讓日語音庫讀中文：漢字轉假名，再按假名發音合成，實現的是「字→音」對映，接近日本人讀漢字的效果，不是標準普通話。

0.42.0 起可選「中文語調」：把普通話四聲寫進音高目標，並把每個音節切成獨立短語、自插 60 ms 停頓，以免音高目標被同一短語內的插值抹平。預設關閉，強度 0–2，僅作用於朗讀（對話、單句、系統朗讀），不影響歌唱。

### 更新與備份

設定頁可檢查更新：同時查 GitHub Releases 與 HiWear，預設啟動時每天一次，也可隨時手動檢查，下載源可選定 GitHub 或 HiWear，安裝走系統安裝器。

設定匯出與匯入使用同一個 JSON 檔案，涵蓋朗讀與歌唱引數、外觀、語言、預設聲庫、加速與更新開關；本地 API 令牌不在其中，換裝置後需重新填寫。

## 技術實現

| 層 | 元件 |
| --- | --- |
| Java API | `jp.hiroshiba.voicevoxcore.blocking.*`：`Onnxruntime` / `OpenJtalk` / `Synthesizer` / `VoiceModelFile` |
| JNI + core | `libvoicevox_core_java_api.so`，隨官方 AAR 打包（arm64-v8a / x86_64） |
| 推理後端 | `libvoicevox_onnxruntime.so`（VOICEVOX 自建版 1.17.3） |
| 資料 | `open_jtalk_dic_utf_8-1.11` 與 `*.vvm`，置於 assets，首次啟動解壓縮到私有目錄 |

官方自 0.16 起同時釋出 Java / Kotlin 繫結與 Android AAR，並在 `Dll.loadLibrary()` 中顯式支援 ART，因此這條路徑為上游認可。工程重心在資產落盤、生命週期、合成排程與介面，而非重寫 native 層。

三個必須繞開的硬約束：

1. **0.17 的 `.vvm` 是 vv-bin 量化格式**，微軟版 `onnxruntime-android` 無法載入，必須使用 VOICEVOX 自建的 `voicevox_onnxruntime`。
2. **ORT 版本視窗是硬約束**：`LIB_MIN_REQUIRED_MINOR_VERSION = 17`、`MAX_SUPPORTED_MINOR_VERSION = 29`，自建版只發布到 1.17.3，落在下沿但可用。
3. **Android 上只接受真實檔案路徑**：`OpenJtalk(字典目錄)` 與 `VoiceModelFile(path)` 不接受 assets 條目，必須先解壓縮；`OpenJtalk.useUserDict()` 還要求先設 `TMPDIR`。100 MB 的 `sys.dic` 需用 1 MB 緩衝複製，否則首次啟動明顯變慢。

合成是序列的（單引擎單例項，介面與 TTS 服務共用，避免兩份模型撐爆記憶體）。歌唱按 4096 幀分段，段界只切在音符起點，段內首尾靜默壓到約 1 幀；拼接時按 chunk 定位 `data` 段回填 RIFF 長度。渲染速度約為實時的 3 倍：50 秒的曲子約 17 秒出結果，5 分鐘的歌約 100 秒。

## 建置

```bash
git clone https://github.com/styisme/VoicevoxAndroid.git && cd VoicevoxAndroid
tools/fetch-assets.sh                       # 拉詞典、0.vvm、s0.vvm、onnxruntime
./gradlew :app:assembleDebug                # 需要 JDK 17 與 SDK 34
```

產物在 `app/build/outputs/apk/debug/`，按 ABI 分為兩個包：

```bash
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
```

正式包需要倉庫根目錄的 `keystore.properties`（已 gitignore，格式見 `app/build.gradle.kts` 頂部註釋）；沒有 keystore 時建置 debug 包即可，功能一致，只是簽名不同、兩者不能互相覆蓋。

以下資產不入庫（單檔案超過 GitHub 100 MB 上限），由 `fetch-assets.sh` 拉取：`app/src/main/assets/models/*.vvm`、`app/src/main/assets/dict/`、`jniLibs/*/libvoicevox_onnxruntime.so`。

### 持續整合

推送 `main` 或提交 PR 會觸發 `.github/workflows/android.yml`：JDK 17 + SDK 34 → 單測 → 拉資產（帶快取）→ 打包兩個 ABI → `zipalign` / `aapt2` 校驗 → `tools/check-docs.sh` 與 `tools/check-legal.sh` 自檢 → 上傳 artifact。

簽名憑據走 secrets（`ANDROID_KEYSTORE_BASE64`、`VOICEVOX_STORE_PASSWORD`、`VOICEVOX_KEY_ALIAS`、`VOICEVOX_KEY_PASSWORD`），倉庫中不放 keystore。缺失時自動退回 debug 包並標記 prerelease。打 `v*` tag 會自動建立 Release 並附兩個 APK 與 `SHA256SUMS.txt`。

### 自檢

```bash
./gradlew --offline testReleaseUnitTest    # 單元測試（0.47.10 共 217 例）
bash tools/check-docs.sh                   # 五語文件齊備性、切換行、版本與用例數一致
bash tools/check-legal.sh <apk>            # 包內條款原文是否齊全
```

## 目錄結構

```
app/src/main/java/com/styisme/voicevoxport/
├─ VoicevoxEngine.kt     引擎初始化與合成封裝（ORT → OpenJtalk → Synthesizer → .vvm）
├─ VoicevoxRuntime.kt    程序級單例，介面與 TTS 服務共用
├─ Prosody.kt            韻律資料層：句界 / 聲調核 / 音素長度，AudioQuery 與 .vvproj 互轉
├─ VoiceEdit.kt          逐句編輯狀態（音高、時長、韻律模型）
├─ MoraEditorActivity.kt 韻律編輯頁
├─ AssetInstaller.kt     assets 解壓縮到私有目錄，帶版本標記
├─ TtsService.kt         系統 TTS 引擎實現
├─ TtsCompat.kt          系統與引擎的握手細節（語言 / 國家碼 / 佔位音色）
├─ ChatActivity.kt       對話朗讀頁
├─ SettingsActivity.kt   設定頁
├─ PianoRollView.kt      鋼琴捲簾繪製與手勢
├─ SongProject.kt        多軌工程模型
├─ SongScore.kt          樂譜 → 引擎 Score（含逐音素倍率）
├─ SongPhonemes.kt       歌唱逐音素長度與幀重取樣
├─ SongRenderer.kt       分段渲染、快取與拼接
├─ ProjectBinder.kt      格式識別與分發（.vvmproj / .vvproj / .ustx / .ust）
├─ LocalApiServer.kt     迴環 HTTP 服務
├─ Mcp.kt                MCP（JSON-RPC 2.0）端點
├─ PresetStore.kt / UserDict.kt  預設與使用者詞典
└─ ZhJa.kt / ZhTone.kt   中文讀音與四聲語調
```

## 已知限制

- 中文只能用日語音韻讀，四聲語調是實驗功能，效果不等同普通話。
- 歌唱依賴日語假名音系，歌詞寫漢字或拉丁字母會被拒收。
- 調音是逐幀 f0 偏移加逐音素倍率，沒有 OpenUtau 的音素級包絡與韻律標籤工作流。
- 逐音素長度依賴 core 把 `Score` 的音符 id 回填到 `FramePhoneme.noteId`；若某條鏈路的 id 未回填，倍率靜默不生效（單測只覆蓋純計算部分）。
- 切分 / 合併後的 AudioQuery 校驗失敗時靜默回退，不彈錯誤提示。
- 合成序列：一條朗讀請求在途時，第二條排隊。
- 長歌分段後，段與段之間是極短靜默而非連續波形，聽感上是一幀換氣。
- 官方目錄固定在 core 0.17.1；更新的官方包可經「從 GitHub 安裝」拉取，但目錄表不會自動更新。
- `.ust` 的彎音（`PBS/PBW/PBY`）不轉換，跨工具縱軸量綱不統一；一個 `.ust` 檔案對應一條軌。
- 繁體中文介面的聲庫名來自簡體譯名的字元轉換，日語角色名未做繁體專用轉寫；韓語介面使用英文角色名（官方無韓文名稱）。
- 引擎埠 / 執行緒數 / 後台啟停、聲庫目錄自動更新尚未實現。

## 許可與署名

程式碼是 MIT。一個 APK 裡不止有程式碼：

| 元件 | 條款 | 要點 |
| --- | --- | --- |
| 本專案原始碼 | MIT | 保留版權與許可宣告 |
| `voicevox_core` | MIT（© 2021 Hiroshiba Kazuyuki） | 0.16 起為 MIT，更早版本是 LGPL |
| `voicevox_onnxruntime` | VOICEVOX ONNX Runtime 利用規約 | 非 MIT，基於 MIT 的 ONNX Runtime 另附條款 |
| Open JTalk 詞典 | 修改 BSD（© 2009 奈良先端大） | 保留 `assets/dict/COPYING` |
| 音源 `.vvm` | VOICEVOX 音聲モデル利用規約 | 允許隨應用再分發，公開合成音訊須署名 |

公開合成音訊時必須寫明 `VOICEVOX:角色名`，例如 `VOICEVOX:四國めたん`、`VOICEVOX:ずんだもん`、`VOICEVOX:波音リツ`；禁止反編譯並公開其方法、禁止損害作者或第三方、禁止違反公序良俗，部分角色另有限制。

應用內「設定 → 許可與署名」按原文渲染 MIT、許可範圍說明、第三方清單、兩份 VOICEVOX 規約與詞典 `COPYING`，並提供「複製署名」按鈕。這些文字由建置指令碼從倉庫根目錄複製進 `assets/legal/`，與倉庫檔案為同一份。

## 參與

歡迎提交 issue 與 PR。開始前請閱讀 [CONTRIBUTING.md](CONTRIBUTING.zh-TW.md)：其中包含建置環境、程式碼風格、五語文案與五語文件的同步要求，以及 AI 輔助參與的披露規則（見 [AI_DISCLOSURE.md](AI_DISCLOSURE.zh-TW.md)）。迴歸樣本位於 `samples/ustx/`，由 `tools/make-test-fixtures.py` 程式生成，不含他人作品。

## 版本

當前 0.47.10（`versionCode 77`）。逐版變更、修復與驗證資料見 [CHANGELOG.md](CHANGELOG.zh-TW.md)。
