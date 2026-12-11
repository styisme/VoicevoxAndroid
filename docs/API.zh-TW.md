# 本地 API 文件

[简体中文](API.md) · **繁體中文** · [English](API.en.md) · [日本語](API.ja.md) · [한국어](API.ko.md)

App 內建一個 HTTP 服務端（`LocalApiServer`），**只監聽 `127.0.0.1`**，預設埠 `8765`。
同一個埠上跑兩套協議：

| 協議 | 字首 | 典型客戶端 |
| --- | --- | --- |
| 官方 VOICEVOX ENGINE API | `/`（根路徑，如 `/audio_query`） | VOICEVOX 生態客戶端、各類朗讀外掛 |
| UtauTTS 外部聲庫協議 | `/v1/` | UtauTTS-Android（「設定 → 外部聲庫引擎」） |

開啟方式：App → 設定 → 「本地 API → 向其他應用提供聲庫」。

## 鑑權與安全

- `/v1/*`：若設定了令牌，需要 `X-UtauTTS-Token: <token>` 或 `Authorization: Bearer <token>`；
- 官方端點：**不校驗令牌**（官方客戶端不知道這個頭），只依賴「僅繫結 127.0.0.1」這一層；
- 請求體上限 8 MB（`sing_frame_*` 的 f0 陣列較長）；最大併發連線 4。

## 官方 ENGINE API

### 元資訊

| 方法 | 路徑 | 說明 |
| --- | --- | --- |
| GET | `/version` | 返回 `"0.17.1"`（core 版本） |
| GET | `/supported_devices` | `{"cpu":true,"cuda":false,"dml":false}` |
| GET | `/engine_manifest` | 供客戶端做相容性判斷，`manifest_version: 2.0` |
| GET | `/speakers` | 角色與風格列表 |
| GET | `/speaker_info?speaker_uuid=` | 角色詳情（圖示/立繪/試聽留空） |
| GET | `/models` | 已廢棄的老介面，保留相容 |
| GET | `/setting` | `{"use_gpu":false}` |

`/speakers` 示例（截斷）：

```json
[
  {
    "name": "四國めたん",
    "speaker_uuid": "7ffcb7ce-00ec-4bdc-82cd-45a8889e43ff",
    "styles": [
      { "name": "ノーマル", "id": 2, "type": "talk" },
      { "name": "あまあま", "id": 0, "type": "talk" }
    ],
    "version": "0.17.0",
    "order": 0
  }
]
```

> `type` 取值：`talk` / `sing` / `singing_teacher` / `frame_decode`。
> 注意 `s0.vvm`（歌唱模型）裡除「波音リツ」外都報 `frame_decode`，這類 style 只能當**歌手**用，
> 當教師會 404 —— 這是 core 0.17.1 的真實行為，不是本 App 的對映錯誤。

### 文字合成

| 方法 | 路徑 | 引數 |
| --- | --- | --- |
| POST | `/audio_query` | `text`、`speaker`（styleId）、可選 `is_kana=true` |
| POST | `/accent_phrases` | 同上 |
| POST | `/validate_kana` | `text`、`speaker`；合法回 `true`，不合法 422 `parse_kana` |
| POST | `/synthesis` | `speaker` + 請求體為 AudioQuery JSON → `audio/wav` |
| POST | `/multi_synthesis` | `speaker` + AudioQuery 陣列 → zip（`000.wav`、`001.wav`…） |
| POST | `/cancellable_synthesis` | 同 `/synthesis`（本地推理瞬間完成，不做中途取消） |
| POST | `/connect_waves` | 請求體為 base64 WAV 陣列，首尾拼接 |

完整流程：

```bash
# 1. 取 query
curl -s "http://127.0.0.1:8765/audio_query?text=こんにちは&speaker=2" -X POST > query.json

# 2. 改引數（可直接 jq 改）
jq '.speedScale = 1.2 | .pitchScale = 0.03' query.json > query2.json

# 3. 合成
curl -s "http://127.0.0.1:8765/synthesis?speaker=2" \
     -X POST -H 'Content-Type: application/json' --data-binary @query2.json \
     -o hello.wav
```

AudioQuery 欄位（與官方一致）：`accent_phrases[]`（`moras[]`、`accent`、`pause_mora`、
`is_interrogative`）、`speedScale`、`pitchScale`、`intonationScale`、`volumeScale`、
`prePhonemeLength`、`postPhonemeLength`、`outputSamplingRate`（固定 24000）、`outputStereo`（固定 false）、`kana`。

> 應用內的韻律編輯（句界 / 聲調核 / 逐音節長度）只作用於本機朗讀與 `.vvproj` 匯出，**沒有**對應的 HTTP 端點；
> 客戶端要改韻律，直接改 AudioQuery 的 `accent_phrases` 即可。

`is_kana=true` 時文字按 AquesTalk 風假名寫法解析，**必須帶重音位置**，例如 `コン'ニチワ`；
寫成 `コンニチワ` 會 422（`accent not found in accent phrase`）。

### 預設與引擎設定（0.44.0）

| 方法 | 路徑 | 引數 / 請求體 |
| --- | --- | --- |
| GET | `/presets` | 無 → `[{id, name, speaker_uuid, style_id, speedScale, pitchScale, intonationScale, volumeScale, prePhonemeLength, postPhonemeLength}]` |
| POST | `/add_preset` | 請求體是一個 Preset JSON；`id` 預設時自動分配 → 204 |
| POST / DELETE | `/delete_preset` | `preset_id` → 204；不存在 404 |
| POST | `/audio_query_from_preset` | `preset_id`、`text` → AudioQuery |
| GET | `/setting` | → `{use_gpu: bool}`（讀的是應用裡的加速偏好） |
| POST | `/setting` | `{"use_gpu": bool}` → 204 |

`/setting` 的寫入只落偏好，**不在請求裡重建後端**：重建要幾秒，客戶端只會看到超時。
從設定頁切換立即生效，否則下次啟動生效。

### MCP（0.44.0）

`POST /mcp`，JSON-RPC 2.0，與上面所有端點共享同一個埠（預設 `8765`）：

| 方法 | 說明 |
| --- | --- |
| `initialize` | 回 `protocolVersion`（`2025-06-18`）、`capabilities.tools`、`serverInfo` |
| `tools/list` | `list_speakers`、`audio_query`、`synthesis`、`user_dict_list`、`user_dict_add` |
| `tools/call` | 按工具名呼叫，結果放在 `content[0].text`；失敗時 `isError: true` |

`synthesis` 返回 `{wav_base64, bytes, sample_rate: 24000}`。
`resources/*`、`prompts/*`、SSE 流式進度**未實現**，統一回 `-32601`。
通知（沒有 `id` 的請求）按規範不回內容，HTTP 層給 202。

### 使用者詞典（0.43.0）

| 方法 | 路徑 | 引數 / 請求體 |
| --- | --- | --- |
| GET | `/user_dict` | 無 → `{uuid: {word, pronunciation, accent_type, word_type, priority}}` |
| POST | `/user_dict` | `word`（相容舊名 `surface`）、`pronunciation`、`accent_type`、`word_type`、`priority` → uuid 字串 |
| PUT | `/user_dict_word` | `uuid` + 要改的欄位 → 204；uuid 不存在 404 |
| DELETE | `/user_dict_word` | `uuid` → 204；uuid 不存在 404 |
| POST | `/import_user_dict` | 請求體是上面同形的 JSON，`override=true/false` → 204 |

`pronunciation` 必須是片假名（混入平假名或漢字一律 422 `invalid_pronunciation`），
`word_type` 取 `PROPER_NOUN` / `COMMON_NOUN` / `VERB` / `ADJECTIVE` / `SUFFIX`，
`priority` 取 0–10。詞條在**合成前**按最長匹配替換文字，同一位置長度相同看 `priority`。

**與官方的差別**：官方把詞典交給 OpenJTalk 在分析階段使用，會連帶改變音調核；
本移植版在文字層替換，所以 `accent_type` 只儲存與回傳，**不參與重音計算**。
`is_kana=true` 的請求已經是假名，不再二次替換。

### 歌唱

| 方法 | 路徑 | 請求體 |
| --- | --- | --- |
| POST | `/sing_frame_audio_query?speaker=` | `Score` → `FrameAudioQuery` |
| POST | `/frame_synthesis?speaker=` | `FrameAudioQuery` → `audio/wav` |
| POST | `/sing_frame_f0?speaker=` | `{score, frame_audio_query}` → `[Hz…]` |
| POST | `/sing_frame_volume?speaker=` | 同上 → `[0..1…]` |

`Score` 的硬性要求（`Score.validate()`）：**首尾都必須是休止**（`key: null, lyric: ""`），
音符首尾相接，`frame_length` 單位是幀（1 幀 = 256 取樣 = 1/93.75 秒）。

```json
{
  "notes": [
    { "id": "pau", "key": null, "lyric": "", "frame_length": 47 },
    { "id": "n1", "key": 60, "lyric": "あ", "frame_length": 94 },
    { "id": "pau2", "key": null, "lyric": "", "frame_length": 47 }
  ]
}
```

教師（`speaker`，負責 f0/volume 規劃）與歌手（`frame_synthesis` 的 `speaker`）可以是不同 styleId ——
`s0.vvm` 裡教師用「波音リツ」(6000)，歌手用 `frame_decode` 系列的 id。

### 錯誤格式

```json
{ "error_name": "style_not_found", "detail": "no such speaker / style id: 9999" }
```

常見狀態碼：400 引數缺失/格式錯，404 style 或角色不存在，405 方法不對，422 假名解析失敗，
501 未實現（少數端點），503 引擎未就緒（還沒載入任何 `.vvm`）。

## UtauTTS `/v1` 協議

| 方法 | 路徑 | 說明 |
| --- | --- | --- |
| GET | `/v1/health` | `{"ok":true,...}` |
| GET | `/v1/info` | 引擎資訊 |
| GET | `/v1/voicebanks` | 聲庫列表（style 級） |
| POST | `/v1/synthesize` | `{text, styleId, speed, pitch, intonation, volume}` → WAV |

這套是給 UtauTTS 做「外部聲庫引擎」用的，欄位與官方協議不同，客戶端已在對方倉庫實現。
兩邊共用一個埠，路徑不衝突：官方端點都在根下且不帶 `/v1` 字首。

## 用官方客戶端連本機

1. 手機與電腦連同一熱點（或在手機上直接用）；
2. 需要把 `127.0.0.1:8765` 暴露給電腦時，用 `adb reverse tcp:8765 tcp:8765`；
3. 在客戶端裡把引擎地址填 `http://127.0.0.1:8765`，先請求 `/version` 與 `/speakers` 自檢。
