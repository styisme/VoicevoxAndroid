
[简体中文](AI_DISCLOSURE.md) · **繁體中文** · [English](AI_DISCLOSURE.en.md) · [日本語](AI_DISCLOSURE.ja.md) · [한국어](AI_DISCLOSURE.ko.md)

> 最後更新：2026-12-11（版本 0.45.0）。參與範圍或風險發生實質變化時同步更新本檔案。
> 規範依據：[AI 開發規範](docs/AI-DEVELOPMENT-GUIDELINES.md)（v1.0.0）｜環境與驗證邊界：[開發環境約束](docs/DEVELOPMENT-CONSTRAINTS.md)

# AI 參與宣告

本專案（VoicevoxAndroid，VOICEVOX CORE 0.17.1 的 Android 移植）在開發過程中使用了大型語言模型。

**核心表述：約 95% 的程式碼由 AI 直接生成；人負責產品定義、驗收判斷、建置排錯、文件口徑與釋出決策。**

比例是按行估算的保守值，不是精確統計。刻意不說「100% AI 生成」：每個版本號、每條實測結論、每次「這樣不行換那樣」的判斷，都由人承擔。

## AI 參與的部分

- `app/src/main/java/com/styisme/voicevoxport/**`：幾乎全部 Kotlin 程式碼（引擎封裝、系統 TTS 服務與握手、對話頁、鋼琴捲簾、多軌工程、渲染與混音、本地 HTTP 服務、聲庫下載、格式讀寫、許可頁、引導流程）
- `app/src/main/res/**`：佈局、主題、多語言文案初稿（簡體中文 / 繁體中文 / 英 / 日 / 韓）
- `tools/**`：資產拉取、UST→USTX 轉換、中文讀音表生成、許可自檢、文件三語自檢指令碼
- `docs/**`、`README*`、`CHANGELOG*`、`licenses/*` 的譯文：初稿與結構化整理
- `.github/workflows/android.yml`：CI 流程初稿

## 人做的部分

- 需求與邊界：哪些功能要、哪些明確不做（例如否決「本 App 做成 UtauTTS 客戶端」「聊天氣泡式對話頁」）
- 建置排錯：JNI / ABI、ORT 版本視窗、`TMPDIR`、`assets.srcDir(Provider)` 不進包等坑
- 實測與資料：幀長 256 取樣 @ 24 kHz、4096 幀的記憶體量級、樂譜首尾必須休止、`.ustx` 欄位的真實結構、系統把 ISO3 國家碼傳給引擎
- 驗收：每個版本是否可釋出、許可是否合規、文件口徑是否誇大了能力
- 釋出：版本號、tag、Release 說明，以及「實驗性」「未驗證」這類表述的分寸

## 已知限制

1. **真機覆蓋面有限**：維護者在 MIUI / HyperOS 的一臺裝置上驗收，沒有多 ROM、多裝置矩陣；`MediaCodec` 解碼、SAF 匯出到第三方提供方、手勢邊界只做抽測。
2. **聽感缺少系統評測**：中文四聲語調、調音鉛筆、多軌混音以數值與抽樣主觀判斷為準，沒有盲聽對比與標註語料。
3. **簽名金鑰只有一份**：釋出用 keystore 由維護者單獨保管（不進倉庫），口令只存在 GitHub secrets 與本機。一旦丟失，後續正式版無法覆蓋安裝，只能換包名或讓使用者解除安裝重灌——這是單維護者專案的真實單點風險。
4. **公開樣本是程式生成的**：早期用真實歌曲轉換的工程已移出倉庫（本地 `.samples-private/`），公開倉庫不含他人作品的旋律或歌詞。
5. **AI 生成的文件可能有偏差**：版本號、連結、分支名已人工核對，但不排除遺漏；發現即以程式碼為準並提 issue。

## 許可

程式碼以 [MIT](LICENSE) 釋出，邊界見 [LICENSE-SCOPE.md](LICENSE-SCOPE.zh-TW.md)；APK 內的 VOICEVOX 音源、VOICEVOX ONNX Runtime、Open JTalk 詞典不受 MIT 覆蓋，各自遵循原廠條款（參考譯本見 [licenses/README.md](licenses/README.md)）。本宣告本身以 CC BY 4.0 提供，可自由引用。
