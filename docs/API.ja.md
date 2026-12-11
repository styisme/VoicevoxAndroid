# ローカル API リファレンス

[简体中文](API.md) · [繁體中文](API.zh-TW.md) · [English](API.en.md) · **日本語** · [한국어](API.ko.md)

アプリには HTTP サーバ（`LocalApiServer`）が内蔵されており、**`127.0.0.1` のみにバインド**します。既定ポートは `8765`。
同じポートで 2 つのプロトコルが動きます：

| プロトコル | プレフィックス | 主なクライアント |
| --- | --- | --- |
| 公式 VOICEVOX ENGINE API | `/`（`/audio_query` などのルートパス） | VOICEVOX エコシステムのクライアント、読み上げプラグイン |
| UtauTTS 外部音源プロトコル | `/v1/` | UtauTTS-Android（「設定 → 外部音源エンジン」） |

有効化：アプリ → 設定 →「ローカル API → 他のアプリに音源を提供する」。

## 認証とセキュリティ

- `/v1/*`：トークンを設定した場合、`X-UtauTTS-Token: <token>` または `Authorization: Bearer <token>` が必要；
- 公式エンドポイント：**トークン検証なし**（公式クライアントはこのヘッダを知りません）。127.0.0.1 のみにバインドする層だけに依存；
- リクエストボディ上限 8 MB（`sing_frame_*` の f0 配列が長くなるため）、同時接続は最大 4。

## 公式 ENGINE API

### メタ情報

| メソッド | パス | 説明 |
| --- | --- | --- |
| GET | `/version` | `"0.17.1"`（core のバージョン）を返す |
| GET | `/supported_devices` | `{"cpu":true,"cuda":false,"dml":false}` |
| GET | `/engine_manifest` | クライアントの互換性判断用、`manifest_version: 2.0` |
| GET | `/speakers` | キャラとスタイルの一覧 |
| GET | `/speaker_info?speaker_uuid=` | キャラ詳細（アイコン / 立ち絵 / 試聴は空） |
| GET | `/models` | 上流で廃止された旧エンドポイント、互換のため維持 |
| GET | `/setting` | `{"use_gpu":false}` |

`/speakers` の例（抜粋）：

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

> `type` の値：`talk` / `sing` / `singing_teacher` / `frame_decode`。
> `s0.vvm`（歌唱モデル）では「波音リツ」以外はすべて `frame_decode` を返し、これらは**歌手**としてしか使えません。教師として
> 使うと 404 になります——これは core 0.17.1 の実際の挙動で、本アプリのマッピング誤りではありません。

### テキスト合成

| メソッド | パス | パラメータ |
| --- | --- | --- |
| POST | `/audio_query` | `text`、`speaker`（styleId）、任意で `is_kana=true` |
| POST | `/accent_phrases` | 上と同じ |
| POST | `/validate_kana` | `text`、`speaker`；正当なら `true`、不正なら 422 `parse_kana` |
| POST | `/synthesis` | `speaker` + ボディが AudioQuery JSON → `audio/wav` |
| POST | `/multi_synthesis` | `speaker` + AudioQuery 配列 → zip（`000.wav`、`001.wav`…） |
| POST | `/cancellable_synthesis` | `/synthesis` と同じ（ローカル推論は一瞬で終わるため途中キャンセルなし） |
| POST | `/connect_waves` | ボディは base64 WAV の配列、先頭から連結 |

一連の流れ：

```bash
# 1. クエリを取得
curl -s "http://127.0.0.1:8765/audio_query?text=こんにちは&speaker=2" -X POST > query.json

# 2. パラメータを変更（jq でそのまま編集できる）
jq '.speedScale = 1.2 | .pitchScale = 0.03' query.json > query2.json

# 3. 合成
curl -s "http://127.0.0.1:8765/synthesis?speaker=2" \
     -X POST -H 'Content-Type: application/json' --data-binary @query2.json \
     -o hello.wav
```

AudioQuery のフィールド（公式と同じ）：`accent_phrases[]`（`moras[]`、`accent`、`pause_mora`、`is_interrogative`）、
`speedScale`、`pitchScale`、`intonationScale`、`volumeScale`、`prePhonemeLength`、`postPhonemeLength`、
`outputSamplingRate`（24000 固定）、`outputStereo`（false 固定）、`kana`。

> アプリ内の韻律編集（句境界、アクセント核、モーラ単位の長さ）は端末内の読み上げと `.vvproj` の書き出しにのみ作用し、
> 対応する HTTP 端点は**ありません**。クライアント側で韻律を変える場合は AudioQuery の `accent_phrases` を直接編集してください。

`is_kana=true` のときテキストは AquesTalk 風のかな表記として解析され、**アクセント位置が必須**です。例：`コン'ニチワ`。
`コンニチワ` と書くと 422（`accent not found in accent phrase`）になります。

### プリセットとエンジン設定（0.44.0）

| メソッド | パス | パラメータ／ボディ |
| --- | --- | --- |
| GET | `/presets` | なし → `[{id, name, speaker_uuid, style_id, speedScale, pitchScale, intonationScale, volumeScale, prePhonemeLength, postPhonemeLength}]` |
| POST | `/add_preset` | ボディは Preset JSON 1 件。`id` 省略時は自動採番 → 204 |
| POST / DELETE | `/delete_preset` | `preset_id` → 204。存在しなければ 404 |
| POST | `/audio_query_from_preset` | `preset_id`、`text` → AudioQuery |
| GET | `/setting` | → `{use_gpu: bool}`（アプリの高速化設定を返す） |
| POST | `/setting` | `{"use_gpu": bool}` → 204 |

`/setting` の書き込みは設定値の保存のみで、**リクエスト内でバックエンドを再構築しません**。再構築には数秒かかり、
クライアントにはタイムアウトしか見えないためです。設定画面からの切り替えは即時、それ以外は次回起動時に反映されます。

### MCP（0.44.0）

`POST /mcp` は JSON-RPC 2.0 で、他のすべてのエンドポイントと同じポート（既定 8765）で待ち受けます。

| メソッド | 内容 |
| --- | --- |
| `initialize` | `protocolVersion`（`2025-06-18`）、`capabilities.tools`、`serverInfo` を返す |
| `tools/list` | `list_speakers`、`audio_query`、`synthesis`、`user_dict_list`、`user_dict_add` |
| `tools/call` | ツール名で呼び出し、結果は `content[0].text`。失敗時は `isError: true` |

`synthesis` は `{wav_base64, bytes, sample_rate: 24000}` を返します。`resources/*`、`prompts/*`、SSE の進捗通知は
**未実装**で、`-32601` を返します。通知（`id` のないリクエスト）は仕様どおり本文を返さず、HTTP 層は 202 を返します。

### ユーザー辞書（0.43.0）

| メソッド | パス | パラメータ／ボディ |
| --- | --- | --- |
| GET | `/user_dict` | なし → `{uuid: {word, pronunciation, accent_type, word_type, priority}}` |
| POST | `/user_dict` | `word`（旧名 `surface` も可）、`pronunciation`、`accent_type`、`word_type`、`priority` → uuid 文字列 |
| PUT | `/user_dict_word` | `uuid` と変更するフィールド → 204。未知の uuid は 404 |
| DELETE | `/user_dict_word` | `uuid` → 204。未知の uuid は 404 |
| POST | `/import_user_dict` | 上と同じ形の JSON、`override=true/false` → 204 |

`pronunciation` は片仮名必須（平仮名や漢字が混じると 422 `invalid_pronunciation`）。`word_type` は
`PROPER_NOUN` / `COMMON_NOUN` / `VERB` / `ADJECTIVE` / `SUFFIX`、`priority` は 0〜10 です。
語彙は**合成前**に最長一致で置換され、同じ位置で長さが同じなら `priority` の高い方が優先されます。

**公式との差**：公式は辞書を Open JTalk の解析段階へ渡すためアクセント核も変わりますが、本移植版はテキスト層で
置換するため、`accent_type` は保存と返却のみで**アクセント計算には関与しません**。`is_kana=true` のリクエストは
すでに仮名なので二重置換しません。

### 歌唱

| メソッド | パス | ボディ |
| --- | --- | --- |
| POST | `/sing_frame_audio_query?speaker=` | `Score` → `FrameAudioQuery` |
| POST | `/frame_synthesis?speaker=` | `FrameAudioQuery` → `audio/wav` |
| POST | `/sing_frame_f0?speaker=` | `{score, frame_audio_query}` → `[Hz…]` |
| POST | `/sing_frame_volume?speaker=` | 同上 → `[0..1…]` |

`Score` の必須条件（`Score.validate()`）：**前後が必ず休符**（`key: null, lyric: ""`）、音符は隙間なく連続、`frame_length` の
単位はフレーム（1 フレーム = 256 サンプル = 1/93.75 秒）。

```json
{
  "notes": [
    { "id": "pau", "key": null, "lyric": "", "frame_length": 47 },
    { "id": "n1", "key": 60, "lyric": "あ", "frame_length": 94 },
    { "id": "pau2", "key": null, "lyric": "", "frame_length": 47 }
  ]
}
```

教師（`sing_frame_audio_query` の `speaker`、f0/volume を計画）と歌手（`frame_synthesis` の `speaker`）は別の styleId でも
構いません——`s0.vvm` では教師が「波音リツ」(6000)、歌手が `frame_decode` 系の id です。

### エラー形式

```json
{ "error_name": "style_not_found", "detail": "no such speaker / style id: 9999" }
```

よくあるステータスコード：400 パラメータ欠落/形式不正、404 スタイルまたはキャラが存在しない、405 メソッド違い、
422 かな解析失敗、501 未実装（`/import_user_dict`）、503 エンジン未準備（まだ `.vvm` を読み込んでいない）。

## UtauTTS `/v1` プロトコル

| メソッド | パス | 説明 |
| --- | --- | --- |
| GET | `/v1/health` | `{"ok":true,...}` |
| GET | `/v1/info` | エンジン情報 |
| GET | `/v1/voicebanks` | 音源一覧（スタイル単位） |
| POST | `/v1/synthesize` | `{text, styleId, speed, pitch, intonation, volume}` → WAV |

これは UtauTTS が「外部音源エンジン」として使うためのもので、フィールドは公式プロトコルと異なり、クライアント側は相手の
リポジトリに実装されています。両者は 1 つのポートを共有しますが競合しません：公式エンドポイントはルート直下で `/v1`
プレフィックスを持ちません。

## 公式クライアントから本機へ接続する

1. スマートフォンと PC を同じテザリング／ホットスポットに接続（スマートフォン単体でも可）；
2. `127.0.0.1:8765` を PC に公開する必要がある場合は `adb reverse tcp:8765 tcp:8765`；
3. クライアントのエンジン URL に `http://127.0.0.1:8765` を設定し、まず `/version` と `/speakers` で自己診断する。
