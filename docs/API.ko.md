# 로컬 API 문서

[简体中文](API.md) · [繁體中文](API.zh-TW.md) · [English](API.en.md) · [日本語](API.ja.md) · **한국어**

앱에는 HTTP 서버(`LocalApiServer`)가 내장되어 있고 **`127.0.0.1`만 수신**하며 기본 포트는 `8765`입니다.
같은 포트에서 두 프로토콜이 돕니다.

| 프로토콜 | 접두사 | 대표 클라이언트 |
| --- | --- | --- |
| 공식 VOICEVOX ENGINE API | `/`(루트 경로, 예: `/audio_query`) | VOICEVOX 생태계 클라이언트, 각종 읽기 플러그인 |
| UtauTTS 외부 음성 엔진 프로토콜 | `/v1/` | UtauTTS-Android("설정 → 외부 음성 엔진") |

켜는 방법: 앱 → 설정 → "로컬 API → 다른 앱에 음성 엔진 제공".

## 인증과 보안

- `/v1/*`: 토큰을 설정했다면 `X-UtauTTS-Token: <token>` 또는 `Authorization: Bearer <token>`이 필요합니다.
- 공식 엔드포인트는 **토큰을 검사하지 않습니다**(공식 클라이언트가 이 헤더를 모름). 보안은 "127.0.0.1에만 바인딩"이라는 한 겹에 의존합니다.
- 요청 본문 상한 8 MB(`sing_frame_*`의 f0 배열이 길어서), 최대 동시 연결 4개.

## 공식 ENGINE API

### 메타 정보

| 메서드 | 경로 | 설명 |
| --- | --- | --- |
| GET | `/version` | `"0.17.1"`(core 버전) 반환 |
| GET | `/supported_devices` | `{"cpu":true,"cuda":false,"dml":false}` |
| GET | `/engine_manifest` | 클라이언트 호환성 판단용, `manifest_version: 2.0` |
| GET | `/speakers` | 캐릭터와 스타일 목록 |
| GET | `/speaker_info?speaker_uuid=` | 캐릭터 상세(아이콘·일러스트·미리듣기는 비어 있음) |
| GET | `/models` | 폐기된 구 엔드포인트, 호환용으로 유지 |
| GET | `/setting` | `{"use_gpu":false}` |

`/speakers` 예시(잘라 냄):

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

> `type` 값: `talk` / `sing` / `singing_teacher` / `frame_decode`.
> `s0.vvm`(노래 모델)에서는 波音リツ를 뺀 모두가 `frame_decode`를 보고하며, 이런 스타일은 **가수**로만 쓸 수 있고
> 교사로 쓰면 404가 됩니다. core 0.17.1의 실제 동작이며 이 앱의 매핑 오류가 아닙니다.

### 텍스트 합성

| 메서드 | 경로 | 파라미터 |
| --- | --- | --- |
| POST | `/audio_query` | `text`, `speaker`(styleId), 선택 `is_kana=true` |
| POST | `/accent_phrases` | 위와 같음 |
| POST | `/validate_kana` | `text`, `speaker`. 유효하면 `true`, 아니면 422 `parse_kana` |
| POST | `/synthesis` | `speaker` + 본문이 AudioQuery JSON → `audio/wav` |
| POST | `/multi_synthesis` | `speaker` + AudioQuery 배열 → zip(`000.wav`, `001.wav`…) |
| POST | `/cancellable_synthesis` | `/synthesis`와 같음(기기 내 추론이 즉시 끝나 중간 취소를 하지 않음) |
| POST | `/connect_waves` | 본문이 base64 WAV 배열, 앞뒤로 이어 붙임 |

전체 흐름:

```bash
# 1. query 받기
curl -s "http://127.0.0.1:8765/audio_query?text=こんにちは&speaker=2" -X POST > query.json

# 2. 파라미터 수정(jq로 바로 고쳐도 됨)
jq '.speedScale = 1.2 | .pitchScale = 0.03' query.json > query2.json

# 3. 합성
curl -s "http://127.0.0.1:8765/synthesis?speaker=2" \
     -X POST -H 'Content-Type: application/json' --data-binary @query2.json \
     -o hello.wav
```

AudioQuery 필드(공식과 동일): `accent_phrases[]`(`moras[]`, `accent`, `pause_mora`, `is_interrogative`),
`speedScale`, `pitchScale`, `intonationScale`, `volumeScale`, `prePhonemeLength`, `postPhonemeLength`,
`outputSamplingRate`(24000 고정), `outputStereo`(false 고정), `kana`.

> 앱 안의 운율 편집(구 경계·악센트 핵·모라별 길이)은 기기 내 읽기와 `.vvproj` 내보내기에만 작용하며
> 대응하는 HTTP 엔드포인트는 **없습니다**. 클라이언트가 운율을 바꾸려면 AudioQuery의 `accent_phrases`를 직접 고치면 됩니다.

`is_kana=true`이면 텍스트를 AquesTalk식 가나 표기로 해석하며 **악센트 위치가 반드시 있어야 합니다**. 예: `コン'ニチワ`.
`コンニチワ`로 쓰면 422(`accent not found in accent phrase`)가 됩니다.

### 프리셋과 엔진 설정(0.44.0)

| 메서드 | 경로 | 파라미터 / 본문 |
| --- | --- | --- |
| GET | `/presets` | 없음 → `[{id, name, speaker_uuid, style_id, speedScale, pitchScale, intonationScale, volumeScale, prePhonemeLength, postPhonemeLength}]` |
| POST | `/add_preset` | 본문은 Preset JSON 하나. `id`가 없으면 자동 할당 → 204 |
| POST / DELETE | `/delete_preset` | `preset_id` → 204, 없으면 404 |
| POST | `/audio_query_from_preset` | `preset_id`, `text` → AudioQuery |
| GET | `/setting` | → `{use_gpu: bool}`(앱의 가속 설정을 읽음) |
| POST | `/setting` | `{"use_gpu": bool}` → 204 |

`/setting` 쓰기는 설정 값만 저장하고 **요청 안에서 백엔드를 재구성하지 않습니다**. 재구성에 몇 초가 걸려 클라이언트에는
타임아웃만 보이기 때문입니다. 설정 화면에서 바꾸면 즉시, 그 밖에는 다음 실행에 반영됩니다.

### MCP(0.44.0)

`POST /mcp`는 JSON-RPC 2.0이며 위의 모든 엔드포인트와 같은 포트(기본 `8765`)를 씁니다.

| 메서드 | 설명 |
| --- | --- |
| `initialize` | `protocolVersion`(`2025-06-18`), `capabilities.tools`, `serverInfo` 반환 |
| `tools/list` | `list_speakers`, `audio_query`, `synthesis`, `user_dict_list`, `user_dict_add` |
| `tools/call` | 도구 이름으로 호출, 결과는 `content[0].text`. 실패 시 `isError: true` |

`synthesis`는 `{wav_base64, bytes, sample_rate: 24000}`을 반환합니다. `resources/*`, `prompts/*`, SSE 진행 알림은
**구현하지 않았고** `-32601`로 응답합니다. 알림(`id` 없는 요청)은 규격대로 본문을 반환하지 않으며 HTTP 계층은 202를 줍니다.

### 사용자 사전(0.43.0)

| 메서드 | 경로 | 파라미터 / 본문 |
| --- | --- | --- |
| GET | `/user_dict` | 없음 → `{uuid: {word, pronunciation, accent_type, word_type, priority}}` |
| POST | `/user_dict` | `word`(구 이름 `surface` 허용), `pronunciation`, `accent_type`, `word_type`, `priority` → uuid 문자열 |
| PUT | `/user_dict_word` | `uuid` + 바꿀 필드 → 204, uuid가 없으면 404 |
| DELETE | `/user_dict_word` | `uuid` → 204, uuid가 없으면 404 |
| POST | `/import_user_dict` | 위와 같은 형태의 JSON, `override=true/false` → 204 |

`pronunciation`은 가타카나여야 하며(히라가나나 한자가 섞이면 422 `invalid_pronunciation`),
`word_type`은 `PROPER_NOUN` / `COMMON_NOUN` / `VERB` / `ADJECTIVE` / `SUFFIX`, `priority`는 0–10입니다.
어휘는 **합성 전**에 최장 일치로 치환되고, 같은 위치에서 길이가 같으면 `priority`가 높은 쪽이 이깁니다.

**공식과의 차이**: 공식은 사전을 Open JTalk 분석 단계에 넘겨 악센트 핵까지 바뀌지만, 이 포팅판은 텍스트 계층에서
치환하므로 `accent_type`은 저장·반환만 하고 **악센트 계산에 관여하지 않습니다**. `is_kana=true` 요청은 이미 가나라
두 번 치환하지 않습니다.

### 노래

| 메서드 | 경로 | 본문 |
| --- | --- | --- |
| POST | `/sing_frame_audio_query?speaker=` | `Score` → `FrameAudioQuery` |
| POST | `/frame_synthesis?speaker=` | `FrameAudioQuery` → `audio/wav` |
| POST | `/sing_frame_f0?speaker=` | `{score, frame_audio_query}` → `[Hz…]` |
| POST | `/sing_frame_volume?speaker=` | 위와 같음 → `[0..1…]` |

`Score`의 필수 조건(`Score.validate()`): **앞뒤가 반드시 쉼**(`key: null, lyric: ""`), 음표는 빈틈없이 연속,
`frame_length` 단위는 프레임(1 프레임 = 256 샘플 = 1/93.75초).

```json
{
  "notes": [
    { "id": "pau", "key": null, "lyric": "", "frame_length": 47 },
    { "id": "n1", "key": 60, "lyric": "あ", "frame_length": 94 },
    { "id": "pau2", "key": null, "lyric": "", "frame_length": 47 }
  ]
}
```

교사(`sing_frame_audio_query`의 `speaker`, f0/volume 계획)와 가수(`frame_synthesis`의 `speaker`)는 다른 styleId여도 됩니다.
`s0.vvm`에서는 교사가 波音リツ(6000), 가수가 `frame_decode` 계열 id입니다.

### 오류 형식

```json
{ "error_name": "style_not_found", "detail": "no such speaker / style id: 9999" }
```

자주 나오는 상태 코드: 400 파라미터 누락·형식 오류, 404 스타일이나 캐릭터 없음, 405 메서드 불일치, 422 가나 해석 실패,
501 미구현(일부 엔드포인트), 503 엔진 준비 안 됨(아직 `.vvm`을 하나도 적재하지 않음).

## UtauTTS `/v1` 프로토콜

| 메서드 | 경로 | 설명 |
| --- | --- | --- |
| GET | `/v1/health` | `{"ok":true,...}` |
| GET | `/v1/info` | 엔진 정보 |
| GET | `/v1/voicebanks` | 음성 엔진 목록(스타일 단위) |
| POST | `/v1/synthesize` | `{text, styleId, speed, pitch, intonation, volume}` → WAV |

이 세트는 UtauTTS가 "외부 음성 엔진"으로 쓰기 위한 것이며 필드가 공식 프로토콜과 다릅니다. 클라이언트 쪽 구현은 상대 저장소에 있습니다.
두 프로토콜은 한 포트를 공유하지만 경로가 겹치지 않습니다. 공식 엔드포인트는 모두 루트 아래에 있고 `/v1` 접두사가 없습니다.

## 공식 클라이언트를 이 기기에 연결

1. 휴대폰과 컴퓨터를 같은 핫스폿에 두거나(또는 휴대폰에서 바로);
2. `127.0.0.1:8765`를 컴퓨터에 노출해야 하면 `adb reverse tcp:8765 tcp:8765`;
3. 클라이언트의 엔진 주소를 `http://127.0.0.1:8765`로 두고 `/version`과 `/speakers`로 먼저 자체 점검.
