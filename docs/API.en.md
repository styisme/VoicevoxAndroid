# Local API reference

[简体中文](API.md) · **English** · [日本語](API.ja.md)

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

With `is_kana=true` the text is parsed as AquesTalk-style kana and **must carry the accent position**, e.g. `コン'ニチワ`;
writing `コンニチワ` returns 422 (`accent not found in accent phrase`).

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
failure, 501 not implemented (`/import_user_dict`), 503 engine not ready (no `.vvm` loaded yet).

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
