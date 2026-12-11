# 本地 API 文档

**简体中文** · [繁體中文](API.zh-TW.md) · [English](API.en.md) · [日本語](API.ja.md) · [한국어](API.ko.md)

App 内置一个 HTTP 服务端（`LocalApiServer`），**只监听 `127.0.0.1`**，默认端口 `8765`。
同一个端口上跑两套协议：

| 协议 | 前缀 | 典型客户端 |
| --- | --- | --- |
| 官方 VOICEVOX ENGINE API | `/`（根路径，如 `/audio_query`） | VOICEVOX 生态客户端、各类朗读插件 |
| UtauTTS 外部声库协议 | `/v1/` | UtauTTS-Android（「设置 → 外部声库引擎」） |

开启方式：App → 设置 → 「本地 API → 向其他应用提供声库」。

## 鉴权与安全

- `/v1/*`：若设置了令牌，需要 `X-UtauTTS-Token: <token>` 或 `Authorization: Bearer <token>`；
- 官方端点：**不校验令牌**（官方客户端不知道这个头），只依赖「仅绑定 127.0.0.1」这一层；
- 请求体上限 8 MB（`sing_frame_*` 的 f0 数组较长）；最大并发连接 4。

## 官方 ENGINE API

### 元信息

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/version` | 返回 `"0.17.1"`（core 版本） |
| GET | `/supported_devices` | `{"cpu":true,"cuda":false,"dml":false}` |
| GET | `/engine_manifest` | 供客户端做兼容性判断，`manifest_version: 2.0` |
| GET | `/speakers` | 角色与风格列表 |
| GET | `/speaker_info?speaker_uuid=` | 角色详情（图标/立绘/试听留空） |
| GET | `/models` | 已废弃的老接口，保留兼容 |
| GET | `/setting` | `{"use_gpu":false}` |

`/speakers` 示例（截断）：

```json
[
  {
    "name": "四国めたん",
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
> 注意 `s0.vvm`（歌唱模型）里除「波音リツ」外都报 `frame_decode`，这类 style 只能当**歌手**用，
> 当教师会 404 —— 这是 core 0.17.1 的真实行为，不是本 App 的映射错误。

### 文本合成

| 方法 | 路径 | 参数 |
| --- | --- | --- |
| POST | `/audio_query` | `text`、`speaker`（styleId）、可选 `is_kana=true` |
| POST | `/accent_phrases` | 同上 |
| POST | `/validate_kana` | `text`、`speaker`；合法回 `true`，不合法 422 `parse_kana` |
| POST | `/synthesis` | `speaker` + 请求体为 AudioQuery JSON → `audio/wav` |
| POST | `/multi_synthesis` | `speaker` + AudioQuery 数组 → zip（`000.wav`、`001.wav`…） |
| POST | `/cancellable_synthesis` | 同 `/synthesis`（本地推理瞬间完成，不做中途取消） |
| POST | `/connect_waves` | 请求体为 base64 WAV 数组，首尾拼接 |

完整流程：

```bash
# 1. 取 query
curl -s "http://127.0.0.1:8765/audio_query?text=こんにちは&speaker=2" -X POST > query.json

# 2. 改参数（可直接 jq 改）
jq '.speedScale = 1.2 | .pitchScale = 0.03' query.json > query2.json

# 3. 合成
curl -s "http://127.0.0.1:8765/synthesis?speaker=2" \
     -X POST -H 'Content-Type: application/json' --data-binary @query2.json \
     -o hello.wav
```

AudioQuery 字段（与官方一致）：`accent_phrases[]`（`moras[]`、`accent`、`pause_mora`、
`is_interrogative`）、`speedScale`、`pitchScale`、`intonationScale`、`volumeScale`、
`prePhonemeLength`、`postPhonemeLength`、`outputSamplingRate`（固定 24000）、`outputStereo`（固定 false）、`kana`。

> 应用内的韵律编辑（句界 / 声调核 / 逐音节长度）只作用于本机朗读与 `.vvproj` 导出，**没有**对应的 HTTP 端点；
> 客户端要改韵律，直接改 AudioQuery 的 `accent_phrases` 即可。

`is_kana=true` 时文本按 AquesTalk 风假名写法解析，**必须带重音位置**，例如 `コン'ニチワ`；
写成 `コンニチワ` 会 422（`accent not found in accent phrase`）。

### 预设与引擎设置（0.44.0）

| 方法 | 路径 | 参数 / 请求体 |
| --- | --- | --- |
| GET | `/presets` | 无 → `[{id, name, speaker_uuid, style_id, speedScale, pitchScale, intonationScale, volumeScale, prePhonemeLength, postPhonemeLength}]` |
| POST | `/add_preset` | 请求体是一个 Preset JSON；`id` 缺省时自动分配 → 204 |
| POST / DELETE | `/delete_preset` | `preset_id` → 204；不存在 404 |
| POST | `/audio_query_from_preset` | `preset_id`、`text` → AudioQuery |
| GET | `/setting` | → `{use_gpu: bool}`（读的是应用里的加速偏好） |
| POST | `/setting` | `{"use_gpu": bool}` → 204 |

`/setting` 的写入只落偏好，**不在请求里重建后端**：重建要几秒，客户端只会看到超时。
从设置页切换立即生效，否则下次启动生效。

### MCP（0.44.0）

`POST /mcp`，JSON-RPC 2.0，与上面所有端点共享同一个端口（默认 `8765`）：

| 方法 | 说明 |
| --- | --- |
| `initialize` | 回 `protocolVersion`（`2025-06-18`）、`capabilities.tools`、`serverInfo` |
| `tools/list` | `list_speakers`、`audio_query`、`synthesis`、`user_dict_list`、`user_dict_add` |
| `tools/call` | 按工具名调用，结果放在 `content[0].text`；失败时 `isError: true` |

`synthesis` 返回 `{wav_base64, bytes, sample_rate: 24000}`。
`resources/*`、`prompts/*`、SSE 流式进度**未实现**，统一回 `-32601`。
通知（没有 `id` 的请求）按规范不回内容，HTTP 层给 202。

### 用户词典（0.43.0）

| 方法 | 路径 | 参数 / 请求体 |
| --- | --- | --- |
| GET | `/user_dict` | 无 → `{uuid: {word, pronunciation, accent_type, word_type, priority}}` |
| POST | `/user_dict` | `word`（兼容旧名 `surface`）、`pronunciation`、`accent_type`、`word_type`、`priority` → uuid 字符串 |
| PUT | `/user_dict_word` | `uuid` + 要改的字段 → 204；uuid 不存在 404 |
| DELETE | `/user_dict_word` | `uuid` → 204；uuid 不存在 404 |
| POST | `/import_user_dict` | 请求体是上面同形的 JSON，`override=true/false` → 204 |

`pronunciation` 必须是片假名（混入平假名或汉字一律 422 `invalid_pronunciation`），
`word_type` 取 `PROPER_NOUN` / `COMMON_NOUN` / `VERB` / `ADJECTIVE` / `SUFFIX`，
`priority` 取 0–10。词条在**合成前**按最长匹配替换文本，同一位置长度相同看 `priority`。

**与官方的差别**：官方把词典交给 OpenJTalk 在分析阶段使用，会连带改变音调核；
本移植版在文本层替换，所以 `accent_type` 只保存与回传，**不参与重音计算**。
`is_kana=true` 的请求已经是假名，不再二次替换。

### 歌唱

| 方法 | 路径 | 请求体 |
| --- | --- | --- |
| POST | `/sing_frame_audio_query?speaker=` | `Score` → `FrameAudioQuery` |
| POST | `/frame_synthesis?speaker=` | `FrameAudioQuery` → `audio/wav` |
| POST | `/sing_frame_f0?speaker=` | `{score, frame_audio_query}` → `[Hz…]` |
| POST | `/sing_frame_volume?speaker=` | 同上 → `[0..1…]` |

`Score` 的硬性要求（`Score.validate()`）：**首尾都必须是休止**（`key: null, lyric: ""`），
音符首尾相接，`frame_length` 单位是帧（1 帧 = 256 采样 = 1/93.75 秒）。

```json
{
  "notes": [
    { "id": "pau", "key": null, "lyric": "", "frame_length": 47 },
    { "id": "n1", "key": 60, "lyric": "あ", "frame_length": 94 },
    { "id": "pau2", "key": null, "lyric": "", "frame_length": 47 }
  ]
}
```

教师（`speaker`，负责 f0/volume 规划）与歌手（`frame_synthesis` 的 `speaker`）可以是不同 styleId ——
`s0.vvm` 里教师用「波音リツ」(6000)，歌手用 `frame_decode` 系列的 id。

### 错误格式

```json
{ "error_name": "style_not_found", "detail": "no such speaker / style id: 9999" }
```

常见状态码：400 参数缺失/格式错，404 style 或角色不存在，405 方法不对，422 假名解析失败，
501 未实现（少数端点），503 引擎未就绪（还没加载任何 `.vvm`）。

## UtauTTS `/v1` 协议

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/v1/health` | `{"ok":true,...}` |
| GET | `/v1/info` | 引擎信息 |
| GET | `/v1/voicebanks` | 声库列表（style 级） |
| POST | `/v1/synthesize` | `{text, styleId, speed, pitch, intonation, volume}` → WAV |

这套是给 UtauTTS 做「外部声库引擎」用的，字段与官方协议不同，客户端已在对方仓库实现。
两边共用一个端口，路径不冲突：官方端点都在根下且不带 `/v1` 前缀。

## 用官方客户端连本机

1. 手机与电脑连同一热点（或在手机上直接用）；
2. 需要把 `127.0.0.1:8765` 暴露给电脑时，用 `adb reverse tcp:8765 tcp:8765`；
3. 在客户端里把引擎地址填 `http://127.0.0.1:8765`，先请求 `/version` 与 `/speakers` 自检。
