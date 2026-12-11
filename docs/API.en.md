# Local API reference

[简体中文](API.md) · [繁體中文](API.zh-TW.md) · **English** · [日本語](API.ja.md) · [한국어](API.ko.md)

The app embeds an HTTP server (`LocalApiServer`) that **binds to `127.0.0.1` only**, default port `8765`. Two protocols run on
the same port:

| Protocol | Prefix | Typical client |
| --- | --- | --- |
| Official VOICEVOX ENGINE API | `/` (root paths such as `/audio_query`) | VOICEVOX ecosystem clients, reading plugins |
| UtauTTS external voicebank protocol | `/v1/` | UtauTTS-Android ("Settings → External voicebank engine") |

How to enable: App → Settings → "Local API → Serve voicebanks to other apps".

## Auth and security

- `/v1/*`: when a token is configured, `X-UtauTTS-Token: <token>` or `Authorization: Bearer <token>` is required;
- Official endpoints: **no token check** (official clients do not know the header); security relies on binding to 127.0.0.1 only;
- Request body limit 8 MB (`sing_frame_*` f0 arrays get long); maximum 4 concurrent connections.

## Official ENGINE API

### Metadata

| Method | Path | Notes |
| --- | --- | --- |
| GET | `/version` | returns `"0.17.1"` (core version) |
| GET | `/supported_devices` | `{"cpu":true,"cuda":false,"dml":false}` |
| GET | `/engine_manifest` | for client compatibility checks, `manifest_version: 2.0` |
| GET | `/speakers` | character and style list |
| GET | `/speaker_info?speaker_uuid=` | character details (icon/portrait/preview empty) |
| GET | `/models` | deprecated upstream endpoint, kept for compatibility |
| GET | `/setting` | `{"use_gpu":false}` |

`/speakers` example (truncated):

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

> `type` values: `talk` / `sing` / `singing_teacher` / `frame_decode`.
> Note that in `s0.vvm` (the singing model) every style except 波音リツ reports `frame_decode`; those can only be used as a
> **singer**, and using one as a teacher returns 404 — this is real core 0.17.1 behaviour, not a mapping bug here.

### Text synthesis

| Method | Path | Parameters |
| --- | --- | --- |
| POST | `/audio_query` | `text`, `speaker` (styleId), optional `is_kana=true` |
| POST | `/accent_phrases` | same as above |
| POST | `/validate_kana` | `text`, `speaker`; `true` when valid, otherwise 422 `parse_kana` |
| POST | `/synthesis` | `speaker` + AudioQuery JSON body → `audio/wav` |
| POST | `/multi_synthesis` | `speaker` + AudioQuery array → zip (`000.wav`, `001.wav`…) |
| POST | `/cancellable_synthesis` | same as `/synthesis` (local inference finishes instantly, no mid-flight cancel) |
| POST | `/connect_waves` | body is an array of base64 WAVs, concatenated |

Full flow:

```bash
# 1. get a query
curl -s "http://127.0.0.1:8765/audio_query?text=こんにちは&speaker=2" -X POST > query.json

# 2. tweak parameters (jq works fine)
jq '.speedScale = 1.2 | .pitchScale = 0.03' query.json > query2.json

# 3. synthesize
curl -s "http://127.0.0.1:8765/synthesis?speaker=2" \
     -X POST -H 'Content-Type: application/json' --data-binary @query2.json \
     -o hello.wav
```

AudioQuery fields (same as upstream): `accent_phrases[]` (`moras[]`, `accent`, `pause_mora`, `is_interrogative`),
`speedScale`, `pitchScale`, `intonationScale`, `volumeScale`, `prePhonemeLength`, `postPhonemeLength`,
`outputSamplingRate` (fixed 24000), `outputStereo` (fixed false), `kana`.

> In-app prosody editing (phrase boundaries, accent nucleus, per-mora lengths) only affects reading on the device and `.vvproj`
> export; there is **no** matching HTTP endpoint. A client that wants different prosody edits `accent_phrases` in the AudioQuery
> directly.

With `is_kana=true` the text is parsed as AquesTalk-style kana and **must carry the accent position**, e.g. `コン'ニチワ`;
writing `コンニチワ` returns 422 (`accent not found in accent phrase`).

### Presets and engine settings (0.44.0)

| Method | Path | Parameters / body |
| --- | --- | --- |
| GET | `/presets` | none → `[{id, name, speaker_uuid, style_id, speedScale, pitchScale, intonationScale, volumeScale, prePhonemeLength, postPhonemeLength}]` |
| POST | `/add_preset` | body is one Preset JSON; `id` is allocated when omitted → 204 |
| POST / DELETE | `/delete_preset` | `preset_id` → 204; 404 when absent |
| POST | `/audio_query_from_preset` | `preset_id`, `text` → AudioQuery |
| GET | `/setting` | → `{use_gpu: bool}` (reads the app's acceleration preference) |
| POST | `/setting` | `{"use_gpu": bool}` → 204 |

A `/setting` write only stores the preference; it does **not** rebuild the backend inside the request, because a rebuild takes seconds and the client would only see a timeout. Switching on the settings page applies immediately, otherwise it applies at the next launch.

### MCP (0.44.0)

`POST /mcp` speaks JSON-RPC 2.0 on the same port as every other endpoint (8765 by default):

| Method | Notes |
| --- | --- |
| `initialize` | returns `protocolVersion` (`2025-06-18`), `capabilities.tools`, `serverInfo` |
| `tools/list` | `list_speakers`, `audio_query`, `synthesis`, `user_dict_list`, `user_dict_add` |
| `tools/call` | dispatch by tool name, result in `content[0].text`; failures set `isError: true` |

`synthesis` returns `{wav_base64, bytes, sample_rate: 24000}`. `resources/*`, `prompts/*` and SSE progress **are not implemented** and answer `-32601`. Notifications (requests without an `id`) return no content, and the HTTP layer answers 202.

### User dictionary (0.43.0)

| Method | Path | Parameters / body |
| --- | --- | --- |
| GET | `/user_dict` | none → `{uuid: {word, pronunciation, accent_type, word_type, priority}}` |
| POST | `/user_dict` | `word` (also accepts the old name `surface`), `pronunciation`, `accent_type`, `word_type`, `priority` → uuid string |
| PUT | `/user_dict_word` | `uuid` plus the fields to change → 204; 404 when the uuid is unknown |
| DELETE | `/user_dict_word` | `uuid` → 204; 404 when the uuid is unknown |
| POST | `/import_user_dict` | body in the same shape as above, `override=true/false` → 204 |

`pronunciation` must be katakana (hiragana or kanji gives 422 `invalid_pronunciation`). `word_type` is `PROPER_NOUN` / `COMMON_NOUN` / `VERB` / `ADJECTIVE` / `SUFFIX`, `priority` is 0–10. Entries replace text **before** synthesis by longest match; at equal length the higher `priority` wins.

**Difference from upstream**: upstream hands the dictionary to Open JTalk during analysis, so it also changes accent nuclei. This port replaces at the text layer, so `accent_type` is stored and returned but takes **no part in accent computation**. Requests with `is_kana=true` are already kana and are not replaced a second time.

### Singing

| Method | Path | Body |
| --- | --- | --- |
| POST | `/sing_frame_audio_query?speaker=` | `Score` → `FrameAudioQuery` |
| POST | `/frame_synthesis?speaker=` | `FrameAudioQuery` → `audio/wav` |
| POST | `/sing_frame_f0?speaker=` | `{score, frame_audio_query}` → `[Hz…]` |
| POST | `/sing_frame_volume?speaker=` | same → `[0..1…]` |

Hard requirements for `Score` (`Score.validate()`): **both ends must be rests** (`key: null, lyric: ""`), notes must be
contiguous, and `frame_length` is in frames (1 frame = 256 samples = 1/93.75 s).

```json
{
  "notes": [
    { "id": "pau", "key": null, "lyric": "", "frame_length": 47 },
    { "id": "n1", "key": 60, "lyric": "あ", "frame_length": 94 },
    { "id": "pau2", "key": null, "lyric": "", "frame_length": 47 }
  ]
}
```

The teacher (`speaker` of `sing_frame_audio_query`, which plans f0/volume) and the singer (`speaker` of `frame_synthesis`) may
be different styleIds — in `s0.vvm` the teacher is 波音リツ (6000) and the singer is any `frame_decode` id.

### Error format

```json
{ "error_name": "style_not_found", "detail": "no such speaker / style id: 9999" }
```

Common status codes: 400 missing/malformed parameter, 404 unknown style or character, 405 wrong method, 422 kana parsing
failure, 501 not implemented (a few endpoints), 503 engine not ready (no `.vvm` loaded yet).

## UtauTTS `/v1` protocol

| Method | Path | Notes |
| --- | --- | --- |
| GET | `/v1/health` | `{"ok":true,...}` |
| GET | `/v1/info` | engine information |
| GET | `/v1/voicebanks` | voicebank list (style granularity) |
| POST | `/v1/synthesize` | `{text, styleId, speed, pitch, intonation, volume}` → WAV |

This one exists so UtauTTS can use the app as an "external voicebank engine"; fields differ from the official protocol and the
client side is implemented in that repository. Both share one port without conflict: official endpoints live at the root with
no `/v1` prefix.

## Connecting official clients to this device

1. Phone and computer on the same hotspot (or work directly on the phone);
2. To expose `127.0.0.1:8765` to a computer, use `adb reverse tcp:8765 tcp:8765`;
3. In the client, set the engine URL to `http://127.0.0.1:8765` and probe `/version` and `/speakers` first.
