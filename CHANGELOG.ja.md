# 変更履歴

[简体中文](CHANGELOG.md) · [English](CHANGELOG.en.md) · **日本語**

バージョンはセマンティックバージョニングに従います：バグ修正は PATCH、機能追加は MINOR、互換性の破壊は MAJOR。
`versionCode` は単純に +1（現在 0.25.1 = 32)。`メジャー*10000+マイナー*100+パッチ` 方式は使いません。

## [0.25.2] - 2026-12-06

### 修正

- **中国語 UI のキャラクター名を萌娘百科（Moegirlpedia）の訳名に変更**：従来の表は独自の音訳で、
  コミュニティでの呼び方と食い違っていました。萌娘百科「VOICEVOX」項目のキャラクター一覧と各記事に
  合わせて作り直しています：`四国玫碳`、`春日部䌷`、`九州宇宙`、`模型娘饼子`、`NurseRobot TypeT`、
  `樱歌Miko`、`冥鸣Himari`、`小夜`、`猫使R` / `猫使B`、`春歌Nana`、`栗田栗子`、`IL碳`、
  `满别花丸`、`琴咏Nia`、`夜语帷`、`里石Yuka`、`安可萌`、`VV·Cobaco`、`玄武`、`东北切蒲英`、
  `东北伊达子` など。
- **萌娘百科が中国語名を与えていないキャラは日本語名のまま**（`ちび式じい`、`ぞん子`、`中部つるぎ`、
  `暁記ミタマ`、`ユーレイちゃん`）。無理な音訳はしません。
- 英語名・スタイル名・その他の UI 文言は変更なし。

## [0.25.1] - 2026-12-06

### 修正

- **ホーム画面のアプリ名を「VOICEVOX Mobile」に統一**：`app_name` が `VOICEVOX mobile`（m が小文字）で、
  ストアやリポジトリの表記と揃っていませんでした。3 言語すべて `VOICEVOX Mobile` にしました。
- README のタイトルを 3 言語とも `VOICEVOX for Android` から `VOICEVOX Mobile` に変更し、
  バージョン番号も最新に合わせました。

## [0.25.0] - 2026-12-06

### 追加

- **1 つの音符に複数音節（自動分割）**：音符編集欄に `か え る` のような複数音節を直接書けるように
  なりました。保存時に音節ごとに音符を分け、元の長さを均等に割り当てます（余りは最後の音へ）。
  分割前後で全体の長さは変わらないため、後ろの音符はずれません。空白なしの連続かな（`かえる`）も
  モーラ単位で分割し、`きょ`・`っ`・`ー` などは前の音節にくっつけます。
- **メニュー「自動分割」**：音符を選択していればその音符だけ、未選択ならトラック全体を走査して
  複数音節の音符を展開します。1 音節あたり 1 tick 未満になる短い音符はスキップ（0 長の音符は
  エンジンが拒否します）。編集欄からの保存時はその旨を表示します。

## [0.24.0] - 2026-12-06

### 追加

- **ピアノロール左端からの再生**：「再生」は常に tick 0 からではなく、**キャンバスの現在の左端**
  （鍵盤の右端にあたる tick）から始まります。末尾の一音を直す、サビだけ聴き直す、といったときに
  スクロールして押すだけで、前半を作り直す必要がありません。開始位置が音符の途中に落ちる場合は
  その音符の頭へ戻します（ウィンドウ分割は窓内に完全に収まる音符だけを残すため、途中から切ると
  音節が丸ごと欠ける）。再生ヘッドも開始位置へ移動し、状態表示は「1:12.3 から再生」になります。
- **メニュー「先頭から再生」**：従来の曲全体再生も同じ経路で残しました。区間キャッシュ
  （`RenderCache`）はウィンドウ単位なので、途中からの再生は計算済みの窓をそのまま再利用します。

## [0.23.0] - 2026-12-06

### 追加

- **`.ust` の読み込み（UTAU 旧形式）**：歌唱画面のメニューに「.ust を読み込む」を追加。UST には position
  フィールドがなく、各ブロックの `Length` を順に足して位置を決めます。`Lyric=R`（`-` を使うツールもあり）の
  休符は位置だけ進めて音符を作らないため、読み込み後はそのまま無音になります。`を → お / ゐ → い /
  ゑ → え` を正規化し、文字コードは BOM → UTF-8 → Shift-JIS の順に自動で切り替えます（古い日本語の
  プロジェクトは Shift-JIS が多い）。`PBS/PBW/PBY` のピッチベンドは、`tools/ust2ustx.py` と同じ理由で
  変換しません。
- **`.ust` の複数選択による結合**：ファイル選択で複数の `.ust` を選ぶと、ファイル名のトラックとして
  まとめて読み込みます。ミク／雨衣／AI の 3 プロジェクトを 1 曲にまとめる作業が、PC を経由せず
  スマホだけで完結します。
- **ピアノロールが再生に追従**：再生ヘッドが表示範囲から出るとキャンバスが自動でスクロールします。
  横方向はページ送り方式（左から 25% の位置に置く。40ms ごとに数ピクセル動かすと曲全体が揺れて見える）、
  縦方向は現在の音符の音高を中央に合わせるので、A メロとサビで音域が離れていても手動スクロール不要です。
  メニューに「再生に追従：オン/オフ」を追加し、状態は `ui_prefs` に保存。手動でスクロールした後は
  2.5 秒間は追従しません（読み上げ画面の `auto_follow` と同じ挙動）。

### テスト

- 新規 `UstFileTest`：位置の積算と休符、Shift-JIS、UTF-8 BOM、空プロジェクトの 4 ケース。
- 実在する 3 つの UST（ミク／雨衣／AI）で確認：472 / 359 / 50 音符、164 BPM、末尾 tick は
  181049 / 181732 / 131125 で、`tools/ust2ustx.py` の PyYAML 直読みと一致。

## [0.22.1] - 2026-12-06

### 修正

- **本物の OpenUtau プロジェクトを読み込むと必ず `no note found in .ustx`**: `UstxFile.parse` は C# のプロパティ名
  （`voiceParts` / `TrackName` / `trackNo` / `snapFirst`）しか見ておらず、OpenUtau が書き出す snake_case
  （`voice_parts` / `track_name` / `track_no` / `snap_first`）と一致しませんでした。セクション名が噛み合わず、
  パートが 1 つも作られない状態です。キー名は `_` と空白を除去して小文字化してから比較するようにし（`normKey`）、
  どちらの表記でも読めるようにしました。
- **`tracks` / `voice_parts` のリスト項目が行頭にあるとトップレベルのスカラーとして捨てられていた**：
  `xxx: value` の分岐に「`-` で始まらない」条件を追加。これがないとセクション名を直しても
  パートもトラックも作られず、トラック名が全部「無名トラック」になります。
- **音符内のネストしたリストを音符／パート／トラックと誤認**：`phoneme_expressions` の
  `- {index: 0, abbr: mod, value: 0}` や `voice_color_names: - ""` はインデントで判別して読み飛ばします。
  音符の判定も「インデントが最初の音符以上」から「一致」に変更し、パートとトラックはそれぞれ
  リスト項目のインデントを保持します。
- **調音点の判定を `data:` のインデント基準に変更**し、`pitch.data` 以外の `- {x: …}` を拾わないようにしました。

### 修正（書き出し）

- **書き出した .ustx を PC で開くと空のプロジェクト**：`UstxFile.build()` を OpenUtau 本来のキー名
  （`ustx_version` / `track_name` / `voice_parts` / `track_no` / `snap_first`、調音点には `shape: io`）に変更。
  従来は `ustxVersion` / `TrackName` / `voiceParts` を書いており、OpenUtau 側では完全に無視されていました。

### テスト

- 新しいサンプル `samples/ustx/openutau-0.7.ustx`（`tools/make-test-fixtures.py` で生成）を追加。
  USTX 0.7 の実際の書き出し形式（snake_case、行頭のリスト項目、音符内のネストしたリスト、
  `voice_color_names` の `- ""`）を再現し、上記 3 つの不具合をまとめてカバーします。
- `UstxParseTest` に `openUtauDialect`（2 トラック、7 + 2 音符、調音点あり、-6 dB / -30 パン、
  `skipped == 0`）と `buildUsesOpenUtauKeys`（書き出しが OpenUtau のキー名で、読み戻せること）を追加。
- 実プロジェクト（3 トラック、881 音符、164 BPM）で確認：472 / 359 / 50 で PyYAML の直接読みと一致、
  書き出し → 再読み込みでも音符数は不変。

## [0.22.0] - 2026-12-06

### 追加

- **合成の高速化を切り替え可能に（CPU / GPU）**：設定に「合成の高速化」カードを追加し、CPU / GPU のラジオボタンで選択、
  設定は `engine_prefs` に保存（既定は CPU）。`VoicevoxEngine.switchAcceleration()` は基層の `Synthesizer` をその場で再構築
  します（旧ハンドルを解放 → 目標モードで構築 → 読み込み済みの `.vvm` をすべて再登録し metas を再取得）。エンジンの
  オブジェクト同一性は変わらないため、各画面や TTS サービスが保持する参照は再起動なしで新しいバックエンドを使います。
- **GPU 非対応時は自動フォールバック**：Android の ONNX Runtime は通常 CUDA / DirectML を同梱しておらず、GPU セッションの
  構築は `GpuSupportException` を投げます。これを捕捉して CPU へ戻し、例外文言を `gpuFallbackReason` に記録、設定には
  「現在のバックエンド：CPU（GPU 利用不可：…）」と正直に表示し、設定値とラジオ選択も CPU へ戻します（起動のたびに
  必ず失敗する構築を繰り返さないため）。
- **文単位の合成キャッシュ**：テキスト→WAV の 3 つの入口（`synthesizeWav` / `synthesizeEdited` / `synthesizeForTts`）が
  まずキャッシュを参照し、ヒット時はネイティブに入らずディスクから返します。新ディレクトリ `filesDir/sentencecache`、
  上限 256 MB、`RenderCache` の LRU を再利用（超過時は 80% まで削除）。キーは入口種別・実際のバックエンド・スタイル・
  全パラメータ・テキストを含み、編集は `VoiceEdit` 全体（map をキー順にシリアライズ）、TTS は `TtsPrefs.Conf` の全フィールド
  を含みます。設定に「合成キャッシュ」行を追加し、使用量とクリアボタン（解放量をトースト表示）を用意。

### 変更

- `VoicevoxEngine` はコンストラクタで synthesizer を構築する方式から「先にオブジェクトを作り、後で init」へ変更。`synth`
  フィールドは null を取り得るが、切り替え中は他の合成呼び出しが同じロックで待つため、半初期化のハンドルは観測されません。
- GPU 非対応が判明済みの場合、`switchAcceleration()` は失敗するセッションを再構築せず即座に戻ります。

### 補足

- 手元に Android 実機がないため、実際の GPU セッション構築は未検証です。「失敗 → フォールバック」の経路はコード上で
  閉じています。

## [0.21.0] - 2026-12-06

### リリース

- **初の署名済み正式版**：リリース用 keystore（RSA 4096 / SHA384withRSA / 有効期間 10000 日、エイリアス `voicevox`）を生成し、
  リポジトリ外で保管しています。4 つの secret（`ANDROID_KEYSTORE_BASE64`、`VOICEVOX_STORE_PASSWORD`、
  `VOICEVOX_KEY_ALIAS`、`VOICEVOX_KEY_PASSWORD`）を設定済みで、`v*` タグからは**署名済み正式版**が出ます（prerelease ではありません）。
  CI はパッケージ後に `apksigner verify --print-certs` を実行し、証明書 SHA-256 は `44:56:4a…d6:c9`（subject `CN=styisme`）です。
- **テスト版からの更新はアンインストールが必要**：debug と正式版は署名が異なり、Android は同一パッケージ名への
  別署名での上書きインストールを拒否します。

### ビルド

- `assembleRelease` で `lintVital` を無効化（`lint { checkReleaseBuilds = false }`）。`lint-gradle` の追加ダウンロードが
  必要でオフラインビルドが通らず、そもそも lint は本プロジェクトのゲートに入っていません
  （`docs/DEVELOPMENT-CONSTRAINTS.ja.md` 参照）。無効化によりオフラインでも正式パッケージを作れます。

## [0.20.2] - 2026-12-06

### 修正

- **調音点を含む `.ustx` が最初の音符しか読み込めない**：音符の `pitch.data` 以降、後続の音符の `- position:` 行を
  調音点として飲み込み、1 音だけ（長さが上書きされ続ける）になっていました。原因は調音点の判定が行頭の `-` だけを見て
  インデントを見ていなかったこと。音符行より深いインデントを要求し、新しい音符で pitch 状態を解除するよう修正しました。
  回帰サンプルに調音点付きのものが無かったため、これまで見つかっていませんでした。

### リポジトリ

- **リポジトリを公開**：コードは MIT、同梱する音源・ランタイムの規約は `licenses/` にあります。そのために
  `samples/ustx/` の**実曲**から変換した 4 本をリポジトリ外（ローカルの `.samples-private/`、gitignore 済み）へ移動しました。
  第三者の旋律・歌詞を含むため、公開配布すると著作権上の問題になります。
- 代わりに `tools/make-test-fixtures.py` が生成する音階・和音のサンプル（音階／2 part／3 トラック／調音点）を MIT で
  同梱します。あわせて `UstxParseTest` を「ファイルが無ければ黙ってスキップ」から**無ければ失敗**に変更しました
  （それまで CI ではこの 5 件は何も検証していませんでした）。

## [0.20.1] - 2026-12-06

### 修正

- **歌唱プロジェクトの自動保存（下書き）**：プロジェクトはメモリ上にしかなく、プロセスが 1 回終了されるだけで
  （低メモリ回収、エミュレータのバックグラウンド化、ネイティブ abort、保存ダイアログ表示中の Activity 再生成）
  作業がすべて消えていました。これが「保存の途中でアプリが勝手に再起動した」ように見える症状で、戻るとサンプル旋律だけに
  なっていました。変更から 1.5 秒後に `filesDir/drafts/song.json` へ書き出し、バックグラウンド移行時は即時保存し、
  次回歌唱ページを開くと復元して「自動保存から復元しました（時刻）」と表示します。下書きは `.vvproj` ではなく独自形式です
  （VVPROJ は仕様上オーディオトラックを保存できないため）。音声キャッシュが消えている場合はそのトラックだけを飛ばします。
- **書き出し・保存にチェックポイントを追加**：`save ustx/vvproj begin/end`、`wav copy begin/end`、書き出し開始時の
  `heap=使用/上限`。OS に強制終了された場合スタックは残らないため、どこで止まったかを示す唯一の手掛かりになります。
- **診断ログをコピー可能に**：設定ページに「診断ログをコピー」を追加。エミュレータには `ACTION_SEND` を受け取るアプリが
  無く、「共有」は「この操作を実行できるアプリがありません」になるだけでした。共有に失敗したらクリップボードへ退避します。

## [0.20.0] - 2026-12-06

### 追加

- **ずん子系音源の本体規約を APK に同梱**（`licenses/ZUNKO-VOICE-TERMS.txt`、出典
  <https://zunko.jp/con_ongen_kiyaku.html>、2026-12-06 取得）：VOICEVOX の `voicevox_vvm_TERMS.txt` は各キャラの節で
  「詳細は zunko.jp をご確認ください」とリンクを置くだけです。クレジットの書き方、禁止用途、クレジットなし商用の
  料金を定めているのはそのページであり、完全オフラインの本アプリではリンクだけでは条文になりません。本文を同梱し、
  「ライセンスとクレジット」ページに全文を表示する欄を追加しました。中国語・英語の参考訳もリポジトリに置いています
  （非公式、日本語原文が優先）。
- `tools/check-legal.sh` に `assets/licenses/ZUNKO-VOICE-TERMS.txt` の必須検査を追加。`tools/check-docs.sh` に
  参考訳・出典 URL・共通規約本文の検査を追加しました。

## [0.19.1] - 2026-12-06

### ドキュメントと運用

- **[AI 開発ガイドライン](docs/AI-DEVELOPMENT-GUIDELINES.ja.md) v1.0.0 を採用**（CC BY 4.0、クレジット styisme）：
  規範と制約テンプレートを原文のまま `docs/` に収録（変更は言語切り替え行と内部リンクのみ）。あわせて
  [AI 関与の開示](AI_DISCLOSURE.ja.md) と [開発環境の制約](docs/DEVELOPMENT-CONSTRAINTS.ja.md)（どの結論が
  「コンパイルが通っただけ」かを明記）を追加し、PR テンプレートに「AI 関与の申告 / 対象プラットフォームでの
  ビルド / セキュリティ重要コードのレビュー」の 3 項目を設け、`tools/check-docs.sh` に規範バージョン・上流 URL・
  開示日・PR テンプレートの検査を追加しました。新しい 3 文書はいずれも中国語・英語・日本語で用意しています。

### 修正

- **歌唱 WAV 書き出し時のクラッシュ調査と堅牢化**：
  - 区間合成のフレーム予算を 4096 → 2048 に（ネイティブのピーク約 140 MB → 約 35 MB）。低メモリ端末のマルチトラック
    書き出しで失敗しにくくなりました；
  - 各区間の合成を try/catch で囲み、失敗時は「何番目の区間 / tick 範囲 / 音符数 / フレーム数」をエラーに含めます
    （`Failed: ?` だけにならない）；
  - 書き出し前に再生を自動停止し、MediaPlayer と合成スレッドがエンジンを奪い合わないようにしました；
  - ミックスをブロック単位でまとめて書き出し（以前は 1 サンプルにつき `RandomAccessFile.write` 4 回、3 分の曲で
    3000 万回以上のシステムコールになり、書き出しが固まったように見えていました）。
- **クラッシュログの保存**：`VoicevoxApp` が `UncaughtExceptionHandler` を登録し、クラッシュ直前のログと完全な
  スタックトレースを `filesDir/diag/last-crash.txt` に書き出します。設定ページに「診断ログを共有」を追加し、
  クラッシュログ＋今回のログ＋端末情報をまとめて送れるようにしました。

## [0.19.0] - 2026-12-06

### 追加

- **アプリ内「ライセンスとクレジット」ページ**（`LicenseActivity`、設定ページから入る）：MIT、`LICENSE-SCOPE.md`、
  `THIRD-PARTY-NOTICES.md`、VOICEVOX 利用規約 2 種、Open JTalk の `COPYING` を原文のまま表示し、「クレジットをコピー」ボタン
  （`VOICEVOX:キャラ名` のテンプレート、動画概要欄にそのまま貼れる）を用意。
  法務テキストは `copyLegalDocs` がビルド時にリポジトリ直下から `assets/legal/` へコピーするため、唯一の出所で、内容が
  ずれることはありません。
- **ドキュメント**：全ドキュメントに英語・日本語版を追加し言語切り替え行を設置。`LICENSE` に中国語・日本語の参考訳を追加。
  `licenses/` の第三者規約 4 本に参考訳を追加（音声モデルは 44 キャラ分すべて）。三言語チェック用の
  `tools/check-docs.sh` を新設。

### 変更

- `tools/check-legal.sh` に `assets/legal/*` の 3 項目チェックを追加：ライセンスページが読むパスがパッケージに無ければ
  公開を拒否します。
- `versionCode` 21。`v*` タグを push すると CI が Release を作成（署名 secret 未設定なら debug のプレリリース）。

## [0.18.1] - 2026-12-06

### 修正

- **WAV 書き出しで前奏の無音とセグメント間の休符が消える**：`SongScore.chunks()` が「そのセグメントの最初の音」を開始点とし、
  音符を 0 へ平行移動して各セグメントを先頭から詰めて書いていたため、前奏と長い休符がデータレベルで消えていました。現在は
  セグメント 0 が tick 0 から、以降は前セグメントの終点から始まり、無音は `toEngineScore()` が休符として補います。
- **レンダリングしながら再生のセグメント長**：`renderSegments` は各セグメント長を「全ソースの最長」から取っていたため、
  歌唱トラックが短いとセグメント全体が短くなり、後続が前倒しになっていました。現在は窓のフレーム数 × 256 に固定。

### テスト

- `ChunkTimelineTest` を追加（4 例）：セグメント開始、セグメントの連続性、最終セグメントの終点、窓内の無音。

## [0.18.0] - 2026-12-06

### 追加

- **セグメント単位の合成キャッシュ**（`RenderCache`）：キーは「速度 + tpq + 歌手 + 教師 + そのセグメントの音符 + そのセグメントの
  調音曲線」の SHA-256 で、完全な WAV を保存。ディレクトリは `filesDir/rendercache/`、上限 512 MB、LRU で削除。試聴と
  書き出しで共有し、メニューから消去でき、状態バーにヒット数が出ます。
- **公式 VOICEVOX ENGINE HTTP API**（`EngineApi`）：`/version`、`/speakers`、`/speaker_info`、`/engine_manifest`、
  `/supported_devices`、`/models`、`/setting`、`/audio_query`、`/accent_phrases`、`/validate_kana`、`/synthesis`、
  `/multi_synthesis`、`/cancellable_synthesis`、`/connect_waves`、`/sing_frame_audio_query`、`/frame_synthesis`、
  `/sing_frame_f0`、`/sing_frame_volume`、`/initialize_speaker`、`/is_initialized_speaker`。UtauTTS の `/v1/*` と共存し、
  公式エンドポイントはトークンを検証しません。
- ピアノロールの縦ズーム：既定の行高 34dp → 22dp、音域 24..108 → 0..127、連続スクロール、ピンチ、`zoomVertical()`、
  `fitNotesVertically()`、メニュー 3 項目。
- 設定ページに公式 API の説明を追加；`MAX_BODY` 1 MB → 8 MB。

### 変更

- `LocalApiServer.dispatch()` が query string を受け取るようになりました（公式エンドポイントは `text` / `speaker` をここから取得）。

## [0.17.1] - 2026-12-05

### 修正

- **`.ustx` インポートが必ず失敗**：`when (key) { "notes:" -> ... }` の `key` は既にコロンで分割済みのため `inNotes` が真にならず、
  `voiceParts` 配下の `-` 行がすべて新しい part と扱われていました。インデントで part と音符を区別するよう変更し、
  `pitch.data` の読み込みも追加。
- インポート後に `fillSingers()` を実行し、`playSong()` に「歌手未割当」のフォールバックを追加して、曲全体が無音になるのを
  防ぎました。

### ドキュメント

- `THIRD-PARTY-NOTICES.md` を追加：voicevox_core、voicevox_onnxruntime、open_jtalk、音声モデル規約の帰属。

## [0.17.0] - 2026-12-05

### 追加

- **レンダリングしながら再生**：`SongProject.windows(maxFrames)` が全トラックの無音点で窓を切り、`SongRenderer.renderSegments()`
  が窓ごとにレンダリングとミックスを行い、最初の窓が書き終わった時点で再生開始。最初の音の遅延が「曲全体」から「1 窓」へ
  短縮されました。
- `renderToken` の増加で停止 / キャンセルを実装。

## [0.16.0] - 2026-12-04

### 追加

- **マルチトラックプロジェクト**：`SongProject` / `SongTrack`、トラックごとに歌手、ゲイン、パン、ミュート / ソロ。
- 音声トラック：任意の音声をインポートし、`AudioImporter` が 24 kHz モノラル PCM に統一。
- ミックスダウンを 24 kHz ステレオ WAV で書き出し。

## [0.15.0] - 2026-12-04

### 追加

- 長い曲の自動分割（フレーム予算 4096、切れ目は音符境界のみ）。
- 調音ペン：ピアノロール上で 1/16 拍単位の半音オフセットを描画し、セグメントを跨ぐ補間点を自動補完。

## [0.14.0] - 2026-12-03

### 追加

- **歌唱**：ピアノロールエディタ、`createSingFrameAudioQuery` + `frameSynthesis` の経路。
- `.ustx` と `.vvproj` のインポート / エクスポート、教師 / 歌手の選択。

## [0.13.0] - 2026-12-02

### 追加

- 公式 `voicevox_vvm` の GitHub リリースから音源をダウンロードしてインストール（`GithubVoicebankActivity`）。

## [0.12.0] - 2026-12-01

### 追加

- 音節（モーラ）ごとの編集：音高、長さ、子音の長さ。
- 一括編集：文単位の一括調整。

## [0.11.0] - 2026-11-30

### 追加

- 緑テーマ（Material 3 ダイナミックカラーの基盤）。
- システム読み上げパラメータ一式：話速、音高、抑揚、音量、前後のポーズ。

## [0.10.0] - 2026-11-29

### 変更

- 単文合成と設定を 2 ページに分離。

## [0.9.0] - 2026-11-28

### 追加

- `auto_follow`：読み上げ中のカードへ自動スクロール。

## [0.8.0] - 2026-11-27

### 追加

- 全音源のオンデマンドダウンロード（27 個の `.vvm`、53 キャラ、138 スタイル）。
- キャラ名をシステム言語に合わせてローカライズ。

## [0.7.0] - 2026-11-26

### 追加

- カード型会話ページの仕上げ：長押しメニュー（上へ / 下へ / 削除）、この文から再生。

## [0.6.0] - 2026-11-25

### 追加

- カード + アバター + ⋮ の会話ページ骨組み（UtauTTS の操作感に合わせる）。

## [0.5.0] - 2026-11-24

### 追加

- **本アプリがサーバになる**：`LocalApiServer` が `127.0.0.1:8765` で `/v1/health|info|voicebanks|synthesize` を公開し、
  UtauTTS の「設定 → 外部音源エンジン」から登録できるように。

## [0.3.0] - 2026-11-22

### 追加

- 多言語 UI：英語 / 簡体字中国語 / 日本語。

## [0.2.0] - 2026-11-21

### 追加

- システム TTS エンジンとして登録（`TtsService`）、任意のアプリから呼び出し可能。

## [0.1.0] - 2026-11-20

### 追加

- 最初の動作版：公式 AAR `voicevoxcore-android:0.17.1` + `voicevox_onnxruntime 1.17.3`、`0.vvm` 同梱、オフラインで日本語音声を合成。

[0.19.1]: https://github.com/styisme/VoicevoxAndroid/compare/v0.19.0...v0.19.1
[0.19.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.18.1...v0.19.0
[0.18.1]: https://github.com/styisme/VoicevoxAndroid/compare/v0.18.0...v0.18.1
[0.18.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.17.1...v0.18.0
[0.17.1]: https://github.com/styisme/VoicevoxAndroid/compare/v0.17.0...v0.17.1
[0.17.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.16.0...v0.17.0
[0.16.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.15.0...v0.16.0
[0.15.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.14.0...v0.15.0
[0.14.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.13.0...v0.14.0
[0.13.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.12.0...v0.13.0
[0.12.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.11.0...v0.12.0
[0.11.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.10.0...v0.11.0
[0.10.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.9.0...v0.10.0
[0.9.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.8.0...v0.9.0
[0.8.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.7.0...v0.8.0
[0.7.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.6.0...v0.7.0
[0.6.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.5.0...v0.6.0
[0.5.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.3.0...v0.5.0
[0.3.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.2.0...v0.3.0
[0.2.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/styisme/VoicevoxAndroid/releases/tag/v0.1.0
