# VOICEVOX Mobile（Android 移植版 / 0.37.0）

[![android](https://github.com/styisme/VoicevoxAndroid/actions/workflows/android.yml/badge.svg)](https://github.com/styisme/VoicevoxAndroid/actions/workflows/android.yml)
[![license: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![version](https://img.shields.io/badge/version-0.37.0-green.svg)](CHANGELOG.md)

[简体中文](README.md) · [English](README.en.md) · **日本語**

VOICEVOX CORE 0.17.1 を **完全オフライン・オンデバイス推論** の Android 読み上げアプリにしたものです。Python も VOICEVOX ENGINE もネットワークも不要です。

**ドキュメント**：[**使用ガイド(中文 / English / 日本語 Wiki)**](https://github.com/styisme/VoicevoxAndroid/wiki) · [ビルドとクラウドビルド](#0-リポジトリの中身と動かし方) · [ローカル API](docs/API.ja.md) · [変更履歴](CHANGELOG.ja.md) ·
[コントリビュート](CONTRIBUTING.ja.md) · [ライセンス範囲](LICENSE-SCOPE.ja.md) · [サードパーティ](THIRD-PARTY-NOTICES.ja.md) · [規約の参考訳](licenses/README.md) ·
[AI 関与の開示](AI_DISCLOSURE.ja.md) · [AI 開発ガイドライン](docs/AI-DEVELOPMENT-GUIDELINES.ja.md)

> コードは **MIT** ですが、APK には VOICEVOX の音声モデル、VOICEVOX ビルドの onnxruntime、Open JTalk 辞書も同梱されています。
> この 3 つは **MIT ではありません**。何ができてどう表記するかは [LICENSE-SCOPE.ja.md](LICENSE-SCOPE.ja.md) だけを見てください。

- 成果物：`dist/VoicevoxAndroid-0.19.0-arm64-v8a-debug.apk`（232 MB、歌唱モデル込み）、`dist/VoicevoxAndroid-0.19.0-x86_64-debug.apk`（エミュレータ用）
- 0.2.0 追加：**システム TTS エンジン**（「音声合成」で VOICEVOX を選べば、どのアプリの `speak()` もローカルの VOICEVOX で読み上げ）
- 同梱音声モデル：`0.vvm`（トーク、4 キャラ / 10 スタイル：四国めたん / ずんだもん / 春日部つむぎ / 雨晴はう）＋ `s0.vvm`（**歌唱**、約 30 キャラ、0.14.0 から同梱）
- 最低 OS：Android 8.0（API 26）
- 依存：`jp.hiroshiba.voicevoxcore:voicevoxcore-android:0.17.1`（公式 AAR、JNI と core を内包）＋ `voicevox_onnxruntime 1.17.3`

## 0. リポジトリの中身と動かし方

```bash
git clone <this repo> && cd VoicevoxAndroid
tools/fetch-assets.sh      # Open JTalk 辞書、0.vvm（トーク）、s0.vvm（歌唱）、onnxruntime を取得
./gradlew :app:assembleDebug
```

リポジトリに入っていないもの（すべて `.gitignore` で除外。単一ファイルが GitHub の 100 MB 上限を超えるため）：

| パス | サイズ | 入手方法 |
| --- | --- | --- |
| `app/src/main/assets/models/*.vvm` | 181 MB | `tools/fetch-assets.sh`、または `VVM_FILES="0.vvm s0.vvm"` |
| `app/src/main/assets/dict/` | 103 MB | 同じスクリプト（open_jtalk 辞書 v1.11.1） |
| `dist/*.apk` | 各 231 MB | 自分でビルド、または Release / ミラーから取得 |
| `local.properties` | — | ローカルの `sdk.dir` を書く |

サードパーティ製コンポーネントとライセンスは `THIRD-PARTY-NOTICES.ja.md`、ライセンスの境界は `LICENSE-SCOPE.ja.md`。

### クラウドビルド（GitHub Actions）

`main` への push または PR で `.github/workflows/android.yml` が走ります：JDK 17 + SDK 34 を導入 → 単体テスト →
音声モデルと辞書を取得（キャッシュあり）→ arm64-v8a と x86_64 をビルド → `zipalign`/`aapt2` 検証 →
`tools/check-legal.sh` でライセンス原文が APK 内にあるか確認 → artifact をアップロード。

署名は secret から注入し、keystore は**リポジトリに置きません**（パスワードも出力しません）：

| Secret | 用途 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | release.jks の base64。無い場合は debug APK に自動フォールバック |
| `VOICEVOX_STORE_PASSWORD` | keystore のパスワード |
| `VOICEVOX_KEY_ALIAS` | キーエイリアス（既定 `voicevox`） |
| `VOICEVOX_KEY_PASSWORD` | キーのパスワード |

`v*` タグを push すると Release が自動作成され、APK と `SHA256SUMS.txt` が添付されます。**4 つの secret は設定済み**なので、
タグからは**署名済みの正式版**（prerelease ではない）が出ます。`apksigner verify` が証明書を表示し、SHA-256 は
`44:56:4a` で始まります（`SHA256SUMS.txt` の隣のビルドログを参照）。

secret が無い場合（fork など）は**prerelease の debug ビルド**になり、正式版に紛れ込むことはありません。
**debug ビルドとは署名が異なる**ため、テスト版から正式版へ移る際は一度アンインストールが必要です。

同じ検証をローカルで再現：

```bash
bash tools/check-legal.sh dist/VoicevoxAndroid-0.19.0-arm64-v8a-debug.apk
```

`samples/ustx/` はインポート機能の回帰サンプル（4 件、`UstxParseTest` 参照）で、`tools/make-test-fixtures.py` による
**生成物**です（音階と和音のみ、第三者の旋律・歌詞を含まないため MIT で配布できます）。`tools/ust2ustx.py` は UST → USTX
変換スクリプトで、変換した工程はコミットしないでください。

## 1. 移植方針：なぜ Python も自前 JNI も使わないのか

上流は 0.16 から Java/Kotlin バインディングと Android 版 AAR を同時に配布しており、`Dll.loadLibrary()` の中で
`java.runtime.name == "Android Runtime"` を明示的に判定しています。つまりこの経路は公式にサポートされています：

| 層 | コンポーネント | 説明 |
| --- | --- | --- |
| Java API | `jp.hiroshiba.voicevoxcore.blocking.*` | `Onnxruntime` / `OpenJtalk` / `Synthesizer` / `VoiceModelFile` |
| JNI + core | `libvoicevox_core_java_api.so` | AAR に同梱、arm64-v8a / x86_64 |
| 推論バックエンド | `libvoicevox_onnxruntime.so` | **VOICEVOX ビルド版が必須**、後述 |
| データ | `open_jtalk_dic_utf_8-1.11` + `*.vvm` | assets に置き、初回起動時にプライベート領域へ展開 |

したがって本プロジェクトの作業は「データの配置 + ライフサイクル + UI」に集中しており、ネイティブ層の書き直しではありません。

## 2. 必ず越えなければならない 3 つの罠

**1）0.17 の `.vvm` は vv-bin 量子化形式で、Microsoft 版 onnxruntime では読めない**

最初に動かしたときは `com.microsoft.onnxruntime:onnxruntime-android:1.23.2` を使い、次のエラーが出ました：

```
This ONNX Runtime does not support "vv-bin" format
(note: load/link `voicevox_onnxruntime` instead of `onnxruntime`)
```

`VOICEVOX/onnxruntime-builder` の `voicevox_onnxruntime-android-arm64-1.17.3` に替えたら一発で通りました。
これは**公式の Android ドキュメントには書かれておらず**、最も詰まりやすい箇所です。

**2）ORT のバージョン窓は固定**

`Onnxruntime.LIB_MIN_REQUIRED_MINOR_VERSION = 17`、`MAX_SUPPORTED_MINOR_VERSION = 29`。voicevox_onnxruntime は
1.17.3 までしかビルドされておらず、窓の下端ぎりぎりですが動作します。それ以降の公式ビルド版は自分でコンパイルが必要です。

**3）Android での 2 つのパス制約**

- `OpenJtalk.useUserDict()` は事前に `Os.setenv("TMPDIR", cacheDir, true)` が必要で、無いとユーザー辞書で落ちます。
  `VoicevoxEngine.create()` で設定済みです。
- `OpenJtalk(辞書ディレクトリ)` と `VoiceModelFile(path)` は**実ファイルパスしか受け付けません**。assets の項目には
  パスが無いので、先に `filesDir` へ展開する必要があります。100 MB の `sys.dic` は 1 MB バッファでコピーしないと、
  初回起動が十数秒かかります。

## 3. プロジェクト構成

```
VoicevoxAndroid/
├─ app/src/main/
│  ├─ java/com/styisme/voicevoxport/
│  │  ├─ MainActivity.kt       # Toolbar + カード UI：音声パラメータ / テキストと分割 / ローカル API / ログ
│  │  ├─ TtsService.kt         # システム TTS エンジン（TextToSpeechService）、任意のアプリから呼べる
│  │  ├─ VoicevoxRuntime.kt    # プロセス単位のエンジン singleton：UI と TTS で共有し、二重ロードの OOM を回避
│  │  ├─ VoicevoxEngine.kt     # ORT→OpenJtalk→Synthesizer→.vvm の初期化と合成（合成は直列）
│  │  ├─ AssetInstaller.kt     # assets を filesDir へ展開、バージョン印で再コピーを防ぐ
│  │  ├─ WavPlayer.kt          # RIFF 解析 + AudioTrack(MODE_STATIC) 再生
│  │  ├─ LogStore.kt           # リングバッファログ、TTS が無音で失敗したときの調査根拠
│  │  ├─ LocaleUtil.kt         # アプリ内言語切替（per-app locale）
│  │  ├─ LocalApiServer.kt     # ループバック HTTP サーバ：UtauTTS 外部音源エンジン協議で音源を公開
│  │  ├─ EngineApiService.kt   # そのサーバのフォアグラウンドサービス（常駐通知 + エンジンのウォームアップ）
│  │  ├─ SentenceSplitter.kt   # 自動文分割 / 自動改行（UtauTTS のルールをそのまま移植）
│  │  └─ WavMux.kt             # 複数 WAV の連結（文ごとに合成して 1 本に）
│  ├─ jniLibs/{arm64-v8a,x86_64}/libvoicevox_onnxruntime.so
│  ├─ assets/dict/             # open_jtalk 辞書
│  ├─ assets/models/0.vvm      # 音声モデル（自由に追加・削除可）
│  ├─ assets/licenses/         # 音声モデルと ORT の利用規約原文
│  ├─ res/values/               # 既定言語 = 英語
│  ├─ res/values-ja/ values-zh-rCN/   # 日本語 / 簡体字中国語
│  ├─ res/xml/locales_config.xml      # システムの「アプリの言語」一覧
│  ├─ res/mipmap-anydpi-v26/ic_launcher.xml  # アダプティブアイコン（土台 + マイクと波形 + 単色層）
│  ├─ res/drawable/ic_launcher_foreground.xml / _monochrome.xml
│  ├─ res/menu/main_menu.xml          # Toolbar 右側の言語入口
│  ├─ res/colors.xml                  # UtauTTS と同じ MD3 紫
│  └─ res/xml/tts_engine.xml          # システム TTS 設定画面への入口
├─ app/libs/voicevoxcore-android-0.17.1.aar   # 公式は Maven Central 未公開のため flatDir で参照
└─ tools/                     # SmokeTest.java（同じ呼び出し経路のスモークテスト）+ PitchProbe.java（話速・音高マッピング測定）
```

## 4. ビルド

```bash
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk     # platforms;android-34 + build-tools;34.0.0 が必要

./gradlew assembleDebug
# 出力：app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
```

実機へのインストール：

```bash
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
adb logcat -s VoicevoxEngine VoicevoxCore     # 初回展開時にログが出ます
```

エミュレータは `app-x86_64-release.apk`（または debug）を使ってください。ローカルで正式パッケージを作るには
リポジトリ直下の `keystore.properties` が必要です（gitignore 済み。書式は `app/build.gradle.kts` 冒頭のコメント参照）。
keystore が無くても debug パッケージで機能は同じですが、署名が異なるため相互に上書きインストールはできません。

アセット（辞書 / `.vvm` / `voicevox_onnxruntime`）は `tools/fetch-assets.sh` で再取得できます。バージョンを変えるときは
`VVM_VERSION`、`ORT_VERSION` 環境変数を書き換えてください。

## 5. システム TTS エンジン（0.2.0）

骨組みは UtauTTS Android 移植版のもの（641 行の `TtsService` が動作実績あり）をそのまま使い、合成層だけ VOICEVOX に
差し替えています。

**登録**：マニフェストの service は 3 点セットが揃わないと「インストールされたが一覧に出ない」状態になります：

```xml
<service android:name=".TtsService" android:exported="true"
         android:label="@string/tts_engine_label"
         android:permission="android.permission.BIND_TTS_SERVICE">
  <intent-filter>
    <action android:name="android.intent.action.TTS_SERVICE" />
    <category android:name="android.intent.category.DEFAULT" />  <!-- これが無いと「優先エンジン」に出ない -->
  </intent-filter>
  <meta-data android:name="android.speech.tts" android:resource="@xml/tts_engine" />
</service>
```

**パラメータを実際に効かせる**（UtauTTS 版が踏んだ罠：対応しないと「表示はあるが無音、話速も無効」になります）：

| システムパラメータ | VOICEVOX のフィールド | 換算 | 実測 |
| --- | --- | --- | --- |
| `speechRate` 100/150/60 | `speedScale` | `rate / 100`（0.3–2.0 に制限） | 1.81s / 1.21s / 3.02s、比はちょうど 1.5 倍と 0.6 倍 |
| `pitch` 100/150/50 | `pitchScale` | `log2(pitch/100)`（±1.0 に制限） | ±0.5 → 基本周波数で約 1.37 倍 / 0.71 倍 |

`pitchScale` の意味はドキュメントに書かれていないため、デスクトップ JVM で実測しました：±0.5 で純母音を合成し、
フレームごとに基本周波数を測ると比は 2^±0.5 付近に収まるので `log2` 写像にしています。負値で低く、正値で高くなります。

**その他の処理**：

- 合成は専用 worker スレッドで行い、`onSynthesizeText` は即座に戻って Binder スレッドを塞ぎません；
- `onCreate` でエンジンをウォームアップ（160 MB のアセット展開 + 辞書・モデル読み込み）。そうしないと最初の `speak` 呼び出し側は
  音声が来る前に諦めてしまうことが多いです；
- 長文は文末記号で分割（60 文字/ブロック、最大 64 ブロック）し、合成しながら `audioAvailable` で PCM を流すので、
  最初の音は段落全体を待ちません；
- リクエストごとに generation カウンタを持ち、`onStop` 後は古いリクエストがブロック境界で抜けるので、期限切れの音声が
  新しいリクエストに流れ込むことはありません；
- `voiceStyles` の各「キャラ / スタイル」をシステムの `Voice`（`voicevox-<styleId>`）として登録するので、システム設定から
  直接音色を選べます；
- 失敗は必ず `LogStore`（400 行のリングバッファ）に書き、同時に logcat にも出すので、無言で失敗しません。

**正直な但し書き**：VOICEVOX のテキスト解析は Open JTalk（日本語規則）です。`ja` は完全対応、`zh`/`en` も「利用可能」と
返しています。そうしないと `zh` だけを見る中国語読み上げアプリの多くがエンジンを利用不可と判断して飛ばしてしまうためです。
代償として中国語は日本語音韻で読むことになり、発音は不自然です。本当に中国語を読むには中国語モデル/フロントエンドが
必要で、それは別の話です。

**使い方**：インストール後、「設定 → システム → 音声合成 → 優先エンジン」で `VOICEVOX（オフライン）` を選び、
「サンプルを聞く」で確認します。以降は任意のアプリ（リーダー、ブラウザ、微信読書など）の読み上げボタンがローカル推論を
通ります。

## 6. 多言語 UI（0.3.0）

UtauTTS Android 移植版と同じ仕組みで作り、独自の車輪は発明していません：

| 層 | UtauTTS | 本プロジェクト |
|---|---|---|
| 切替 API | `AppCompatDelegate.setApplicationLocales()` | 同じ（`LocaleUtil.kt`） |
| リソース構成 | 既定は英語 / `values-ja` / `values-zh-rCN` | 同じ |
| システム「アプリの言語」 | `res/xml/locales_config.xml` | 同じ、`en` / `zh-CN` / `ja` を列挙 |
| API 33 未満の永続化 | `AppLocalesMetadataHolderService` + `autoStoreLocales=true` | 同じ |
| 入口 | 設定ページの言語項目 | メイン画面右上の「言語」ボタン → PopupMenu |

要点：

- 既定リソースは**英語**で、日本語ではありません。理由は UtauTTS と同じで、システム言語が 3 言語の外にあるとき英語が
  最も通じるためです。
- `LocaleUtil.apply("")` は「システムに従う」。`current()` は `toLanguageTags()` の接頭辞を `zh-CN` / `ja` / `en` に
  正規化するので、`zh-Hans-CN` や `zh-TW` も `zh-CN` に寄ります。
- 切替後は AppCompat が Activity を再生成します。エンジンは `VoicevoxRuntime` のプロセス単位 singleton なので、
  160 MB のアセットを読み直すことはなく、文言だけが変わります。
- 技術ログ（`LogStore` の `asset` / `tts` / `ui` 行）は UI 言語に関係なく英語に統一しています。ログは調査用で、3 言語が
  混ざると読みにくくなるためです。UI 文言はすべて `strings.xml` に入り、Kotlin 側にハードコードされたユーザー可視文字列は
  ありません。
- システム TTS のエンジン名もローカライズしています（`tts_engine_label`：`VOICEVOX (Offline)` /
  `VOICEVOX（オフライン）` / `VOICEVOX（离线引擎）`※）。この名前はシステム設定画面がリソースから直接読むためです。
  ※ 3 番目は zh-rCN リソースの実値で、そのまま引用しています。

## 7. 外部音源エンジン：UtauTTS に音源を提供する（0.5.0）

**方向の修正**：0.4.0 は「本アプリが UtauTTS のローカル API を呼ぶ」という逆方向でした。UtauTTS の設計は逆で、
第三者のソフトが**ローカルポートで自分の音源を提供**し、UtauTTS がそれを「外部音源エンジン」として登録し、以降は
UtauTTS 側で音源選択・編集・文分割を行い、合成は第三者に任せる、というものです。したがってここで必要なのは
**本アプリがサーバになること**です。

0.4.0 のクライアントコード（`ExternalEngine.kt`）とその UI カードは、逆方向の 2 つが衝突しないよう丸ごと削除しました。

### 相手側が要求する最小インターフェース（UtauTTS の `ExternalEngineClient` / `ExternalEngines.toLocalBank` から判明）

| エンドポイント | 用途 |
|---|---|
| `GET /v1/health` | 「エンジン追加」時の疎通確認。200 かつ `ok` が false でなければ合格 |
| `GET /v1/voicebanks` | 音源一覧。各項目に `id` / `name` / `language` / `phonemizers[]` / `sample_rate` / `description`（`icon_url`、`portrait_url` は任意） |
| `POST /v1/synthesize` | WAV バイト列を返す（`Content-Type: audio/wav`）、長さは 44 より大きいこと |

UtauTTS が送る合成リクエストのフィールド：`text` / `reading` / `voicebank_id` / `language` / `phonemizer` / `settings` /
`mora_durations_ms` / `pitch_offset_cent` / `api_version` / `client`。

### 本アプリの実装

| ファイル | 役割 |
|---|---|
| `LocalApiServer.kt` | ループバック HTTP サーバ（`ServerSocket` + 手書き HTTP/1.1、`Connection: close`）、4 エンドポイント + `GET /` の説明ページ |
| `EngineApiService.kt` | フォアグラウンドサービス、常駐通知。起動時にエンジンをウォームアップし、最初のリクエストが 160 MB のアセットを待たないようにする |
| `ApiPrefs` | ポート（既定 8765）/ トークン / 有効フラグ |
| メイン画面の「ローカル API」カード | 有効化、ポート、トークン、アドレスコピー、UtauTTS を開く、リアルタイム状態（ポート · 音源数 · リクエスト数） |

- 音源の粒度 = VOICEVOX のスタイル（`id` は styleId の十進文字列）、名前は `キャラ / スタイル` ラベルをそのまま使用。
- `settings.mora_duration_ms` → `speedScale = 150 / mora_duration_ms`（0.3–2.0 に制限）、
  `settings.intonation_strength` → `intonationScale`、そのまま渡します。
- `mora_durations_ms` / `manual_pitch` は**正直に無視**し、ログに残します：Open JTalk のフロントエンドは外部の音節タイミングを
  受け付けません。
- `pitch_offset_cent` は現状未使用（UtauTTS の settings にも音高は無い）で、1.0 のままです。

### ⚠️ インストールしても繋がらない原因（本アプリではなく UtauTTS 側）

スクリーンショットの `Cleartext HTTP traffic to 127.0.0.1 not permitted` は **UtauTTS 自身**が投げています：
`targetSdk = 35` で、マニフェストに `usesCleartextTraffic` も `networkSecurityConfig` も無く、Android 9 以降は
平文 HTTP が既定で禁止——**127.0.0.1 でも禁止**です。`ExternalEngineClient` は `http://` を使うため、「外部音源エンジン」
機能は現在のリリースでは必ず失敗します（提供側が誰であっても同じ）。

UtauTTS 側の修正（2 箇所、ビジネスロジックは変更なし）：

1. `android/app/src/main/res/xml/network_security_config.xml` を新規作成：

```xml
<?xml version="1.0" encoding="utf-8"?>
<network-security-config>
    <!-- ループバックのみ平文を許可。他のドメインは既定で禁止のまま -->
    <domain-config cleartextTrafficPermitted="true">
        <domain includeSubdomains="false">127.0.0.1</domain>
        <domain includeSubdomains="false">localhost</domain>
    </domain-config>
</network-security-config>
```

2. `android/app/src/main/AndroidManifest.xml` の `<application>` に
   `android:networkSecurityConfig="@xml/network_security_config"` を追加。

## 7b. UI の作り直し、アイコン、自動文分割と自動改行（0.5.0）

### アイコン

`res/mipmap-anydpi-v26/ic_launcher.xml`（アダプティブアイコン：土台 `#101A24` + マイクと波形の前景 + Android 13 の
単色層）。純粋な vector でビットマップを含まないため、どの dpi でも鮮明で、密度ごとの PNG も不要です。`roundIcon` も同様。

### UI

UtauTTS Android 移植版の骨組みに合わせて並べ直し、コントロールを縦に積んだ長い 1 ページではなくなりました：

- `CoordinatorLayout` + `AppBarLayout` + `MaterialToolbar`（右側に言語切替、相手の `main_menu` に対応）
- `NestedScrollView` + `Widget.Material3.CardView.Filled` カード
- 入力は `Widget.Material3.TextInputLayout.OutlinedBox(.ExposedDropdownMenu)` に統一、キャラ選択は `Spinner` から
  `MaterialAutoCompleteTextView` のドロップダウンへ
- ボタンは 3 段階：主操作 `Button`、次操作 `TonalButton`、弱操作 `TextButton`
- 配色は UtauTTS の MD3 紫（`#6750A4`）に変更し、2 つのアプリを並べると同じ見た目になります

### 自動文分割

`SentenceSplitter.kt` は UtauTTS の `SentenceSplitter.java` をそのまま移植（ルールは一字も変えていません）：

1. 改行は必ず区切る；
2. 文末記号 `。！？；…!?;` の後で区切る。英語のピリオドは「後が空白か文末」のときだけ文末とみなす（`3.5` や
   `example.com` は切らない）；
3. 1 文が 48 文字を超える場合は、最も近い読点／カンマ／空白／コロンでさらにもう一度切る。

「自動文分割」を有効にすると、合成は**文ごとの合成 + 連結**になります：各文を個別にエンジンへ送り（Open JTalk は長すぎる
文のイントネーション判定が元々不安定です）、`WavMux.concat()` が複数 WAV の `data` チャンクを 1 本に連結します（`fmt` が
食い違う場合はノイズを出すのではなくエラーにします）。進捗バーには「合成中 3 / 7：……」のような状態が出ます。

### 自動改行

`wrapAtSentenceEnds()`：各文末記号の後ろにだけ `\n` を入れ、既存の文字は一切変えません。連続する記号（「！？」「……」）は
末尾に 1 回だけ、既に改行がある位置には追加しません。このボタンは入力欄の内容自体を書き換えるので、その後手作業で
抑揚を調整できます。

## 7c. 会話ページ（0.6.0、0.7.0 で UtauTTS 本家に合わせて作り直し）

起動画面を「合成設定」から会話ページに変え、設定ページは 2 階層目（右上の歯車から入り、戻る矢印付き）に下げました。

**0.6.0 の最初の版はチャットバブル風で、UtauTTS の見た目とは大きく違いました**：本家は「1 メッセージ = 1 カード」で、
カード自体に音源ドロップダウン、編集可能な本文、状態行、読み上げボタン、⋮ メニューが入っています。0.7.0 は本家の
`res/layout/item_chat_card.xml` に合わせて作り直しました：

| 領域 | 実装 |
| --- | --- |
| 上部 | 音源ドロップダウン、ヒントは「このメッセージで使う音源」。下に状態行（「N 件復元しました。」「N 文をインポートしました」など） |
| カードヘッダ | 44dp の丸いアバター + `Dense.ExposedDropdownMenu` の音源選択 + ⋮ メニュー |
| カード本文 | 枠なし `TextInputEditText`、`BodyLarge`、最大 8 行、選択可。編集すると即座に「変更済み、読み上げで反映」と表示 |
| カードフッタ | 状態行（未読 / 1/3 合成中… / 1/3 再生中… / 完了）+「読み上げ」テキストボタン |
| カードメニュー | 読み上げ、この文から再生、上へ、下へ、削除 |
| 下部 | 複数行入力（最大 4 行）+「停止」+「送信」 |

**唯一の代替**：UtauTTS はカード左側と背景にキャラ立ち絵を使いますが、本プロジェクトは立ち絵を同梱していないため、
「名前の頭文字 + キャラごとに固定の淡い色の丸」に置き換え、背景は非常に淡い縦グラデーション（`bg_chat_gradient.xml`）に
しています。本物の立ち絵が必要なら絵師に依頼するか、キャラごとの利用規約に従って画像を用意する必要があり、これはコードでは
なくリソースの問題です。

再生ルールは本家のまま：`Synthesis → MediaPlayer.onCompletion → 次の文`。カード内に複数の文があれば文ごとに進み、
`generation` カウンタが中断された実行中の結果を無効化します。

**下書きの永続化**：追加・編集・削除のたびに `{text, style}` のリストを `filesDir/chat_draft.json` へ書き（worker スレッド）、
次回起動時に自動復元して状態行に「N 件復元しました。」と表示します。会話を消去すると下書きも消えます。

## 7d. `.vvproj` のインポート / エクスポート（0.7.0）

`.vvproj` は VOICEVOX エディタのプロジェクト形式で、UTF-8 JSON の
`{appVersion, talk:{audioKeys,audioItems}, song:{...}}` です。各 `audioItem` は
`{text, voice:{engineId,speakerId,styleId}, query:{accentPhrases,...}}`。本プロジェクトは talk トラックだけを扱い、
`song` には触れません。

- **エクスポート**（⋮ → .vvproj を書き出す、SAF の `CreateDocument`、ストレージ権限不要）：各カードで
  `VoicevoxEngine.createQuery()` を呼んでその場で解析させ、実際の AudioQuery を `query` にシリアライズします。したがって
  エディタで開いたときのモーラ長や音高曲線はエンジンが算出した元の結果で、こちらで作った値ではありません。解析に失敗した文は
  その文だけスキップしてログに残し、残りは通常どおり出力します。ファイル名は `voicevox-chat-<タイムスタンプ>.vvproj`。
- **インポート**（⋮ → .vvproj を読み込む、`OpenDocument`、`*/*`）：`talk.*` と旧版のトップレベル
  `audioKeys/audioItems` の両方に対応。`voice.styleId` から同名スタイルへ可能な限り復元し（見つからなければ現在選択中の
  スタイル）、1 件ずつカードを作って下書きに書きます。開けない空文は skipped として数え、状態行に
  「N 文をインポート（空文 M 件をスキップ）」と出します。
- 明言しておくと、インポート時に使うのは**テキスト + styleId + 4 つの係数（速度・音高・抑揚・音量）**だけで、モーラごとの
  長さと音高の点位は復元しません。VOICEVOX CORE の Java バインディングには「与えられた query で合成する」以外の手動モーラ
  編集インターフェースが無く、無理に復元しても意味がないためです。エクスポート側は query をエンジン自身が生成するので完全です。

## 7e. 全音源のオンデマンドダウンロード + 名前のローカライズ（0.8.0）

### なぜ「全部同梱」ではないのか

公式 `voicevox_vvm` 0.17.1 の talk パッケージは **27 個の `.vvm`、53 キャラ、138 スタイル、約 1.65 GB** です
（歌唱用の `s0.vvm` は含まず、本移植は talk のみ）。1.65 GB を APK に入れるのは非現実的で、CDN から落とさせるのも
誰得でもありません。

そこで：**カタログを内蔵 + パッケージ単位でオンデマンド取得**。

- `VoiceCatalog.kt` は完全なカタログで、**手写しではありません**：各 `.vvm` の zip ヘッダ先頭 128 KB だけを HTTP Range で
  取得し、`metas.json`（zip 内は STORED で平文）を読んで生成しています。バージョンを変えたら再生成するだけです。
- 同梱するのは `0.vvm`（59 MB、四国めたん / ずんだもん / 春日部紬 / 雨晴はう の 10 スタイル）だけで、これは保険です：
  これが無いと初回起動でエンジンが立ち上がらないため、音源ページでは「同梱」と表示し削除不可にしています。
- 残り 26 パッケージは「音源」ページ（`VoicebankActivity`）から `filesDir/voicevox/models/` へ個別にダウンロードします。
  取得元は `https://github.com/VOICEVOX/voicevox_vvm/releases/download/0.17.1/<key>.vvm`。
- ダウンロードはまず `.part` に書き、長さ検証を通ってから改名します。完了後は**即座にホットロード**して実行中のエンジンへ
  読み込み（`VoicevoxEngine.loadModel`）、会話ページに戻ると `onResume` でドロップダウンが更新されます。再起動は不要です。

### 名前のローカライズ

VOICEVOX に公式の中国語／英語名は無いため、固定の音訳表を使います（`VoiceCatalog` 内の 4 つの表：キャラ × 中/英、
スタイル × 中/英）：

- UI 言語が**日本語** → 原文表示（`ずんだもん / ノーマル`）
- **中国語** → `俊达萌 / 普通`、`春日部紬 / 傲娇`
- **英語** → `Zundamon / Normal`、`Kasukabe Tsumugi / Tsundere`
- 表に無い名前は**エンジンが返す原文にフォールバック**し、空文字列にはなりません。

言語の取得元は `LocaleUtil.displayLanguage()`：手動選択が優先、`AUTO` のときはシステム言語に従います（中国語→zh、
日本語→ja、それ以外→en）。

### カードの紐付け方法を変更

以前はカードが「一覧内のインデックス」を保持していたため、新しいパッケージを落として一覧が伸びると別の音源を指して
しまいました。0.8.0 では各カードと `UiPrefs` が **styleId**（例：`3` = ずんだもん/ノーマル）を保持します。styleId は
カタログ全体で一意かつ固定で、旧下書きの `style` フィールドも元々 styleId だったため後方互換です。

## 7f. 連続再生 / 全音声の書き出し（0.8.0）

- **連続再生**（メニュー「連続再生」）：空でないカードを queue に積み、1 枚ずつ読み上げます（空カードはスキップ）。
  再生中にもう一度押すと先頭からやり直し（`generation` を増やして実行中の結果を無効化）。
- **全音声の書き出し**（メニュー「全音声を書き出す」）：SAF の `CreateDocument("application/zip")` を使用。各カード内は
  引き続き `SentenceSplitter` で文ごとに合成し、`WavMux` で 1 本の WAV にまとめ、`ZipOutputStream` で
  `01_<先頭16文字>.wav` のような zip にします。会話全体の音声を一度に受け取れます。エントリ名は `\ / : * ? " < > |`
  と空白を `_` に置換し、展開時にどの OS でも壊れないようにしています。

## 7g. 読み上げ時の自動追従（0.9.0、UtauTTS の auto_follow から移植）

本家 UtauTTS では「読み上げ時の自動追従」と呼ばれ、挙動は「自動ページ送り」です：読んでいるカードを画面内にスクロールし、
読んでいる文に淡い黄色の下地を付けます。ユーザーが自分で上にスクロールして見返しているときは 2.5 秒間スクロールを奪わず、
背景でハイライトだけを切り替えます。

移植点（`ChatActivity.java` の `followCard` / `setActiveCard` / `highlightSentence` / `scrollCardIntoView` に対応）：

- **スイッチ**：⋮ メニュー「読み上げ時の自動追従」（checkable）、`ui_prefs` の `auto_follow` に永続化、既定はオン。
- **枠線**：再生中の `MaterialCardView` に `strokeWidth=2dp`、`strokeColor=#6750A4` を設定し、他は 0 に戻します。
  枠線だけで背景色は触らないので、カードは Filled スタイルのままに見えます。
- **文のハイライト**：`SentenceSplitter` が trim するため長さで累積して位置を出すことはできず、順に `indexOf` で進める方式
  （`sentenceRange`）にしています。見つからなければハイライトは諦めます（誤って描くよりまし）。
- **譲歩**：`chatScroll.setOnTouchListener` は `ACTION_DOWN/MOVE` のタイムスタンプを記録するだけで `false` を返し、
  イベントを消費しません。2.5 秒以内のスクロール要求は捨てます。
- **スクロール**：カードが完全に見えていれば何もしない、そうでなければ `smoothScrollTo(top - 12dp)` で、カードを画面最上部に
  押し付けません。
- **タイミング**：`beginCard` で 1 回スクロール（長い会話で「最下部へ」が再生中のカードを押し出すのを防ぐ）、
  `playFile` で文ごとに追従、`finishCard` / `finishConversation` / `stopAll` で枠線と下地を解除。

## 7h. 単文合成と設定の分離（0.10.0）

以前は 1 つの `MainActivity`（タイトル「合成設定」）が「1 文 → WAV」と「ローカル API / ポート / トークン / 言語 / ログ」を
同居させていましたが、更新のタイミングがまったく異なります：合成はエンジンが準備できたかだけを見て、設定はポートや接続数、
言語を見ます。0.10.0 で 2 ページに分割しました：

| ページ | クラス | 内容 | 入り方 |
| --- | --- | --- | --- |
| 単文合成 | `MainActivity` | 音源ドロップダウン + 速度/音高/抑揚 + テキスト欄 + 分割スイッチ/自動改行 + 合成して再生 / WAV 書き出し + 進捗/状態 | 会話ページ ⋮ →「単文合成」 |
| 設定 | `SettingsActivity`（新規） | ローカル API（有効化、ポート、トークン、アドレスコピー、UtauTTS を開く、自己診断、状態行）+ 音源 / UI 言語 / 単文合成の 3 入口 + ログ | 会話ページの歯車、設定ページ内で相互移動 |

- レイアウトは `activity_main.xml`（合成関連のみ）と新しい `activity_settings.xml` に分割、`main_menu.xml` は削除
  （合成ページにメニューは不要、設定項目はすべて設定ページにあります）。
- 言語切替は合成ページのメニューから設定ページへ移動（`btnLanguage`、「UI 言語：中文」と表示して `PopupMenu` を開く）。
  会話ページのメニュー項目は残し、どちらも `LocaleUtil` を書き換えるので結果は同じです。
- API の自己診断、接続数、毎秒の状態更新はそのまま設定ページへ移動し、ロジックは変えていません（`api_status_on` は
  引き続き 4 引数）。

## 7i. 緑テーマ + システム読み上げ設定一式（0.11.0）

### テーマ色

MD3 のパレットを紫から緑へ変更し、色相は公式アイコンの土台 `#A5D4AD` と同じ系統にしました：primary `#2E6B45`、
container `#B0F1C6`、`onPrimaryContainer #06210F`、surface `#F7FBF4`。会話ページでハードコードされていた 2 箇所の紫
（読み上げカードの枠線、アバター文字）は `R.color.md_primary` / `md_on_primary_container` を読むようにしたので、以後の
テーマ変更は `colors.xml` だけで済みます。

### システム読み上げ：UtauTTS の TTS 設定一式を移植

本家 UtauTTS の TTS 機能は 2 つに分かれます：`TtsService`（TextToSpeechService 実装）と、`SynthSettings` +
設定ページの 4 枚のカード。0.11.0 で両方を揃えました：

- `TtsPrefs`：フィールド、既定値（mora 120 / pause 180 / lead 0 / intonation 4.0）、範囲、SharedPreferences のキー名を
  すべて `SynthSettings` に合わせ、両アプリの既定の聞こえ方を一致させています。
- `VoicevoxEngine.synthesizeForTts()`：各項目を実際に `AudioQuery` へ反映します（飾りではありません）：

| 設定 | VOICEVOX の反映先 |
| --- | --- |
| mora 音節長 | 各 `mora.vowelLength` を比例スケーリング（`consonantLength` も同様） |
| pause 文間ポーズ | 各 `accentPhrase.pauseMora.vowelLength`、最終文は `postPhonemeLength` |
| lead 前置無音 | `prePhonemeLength` |
| intonation 抑揚 | `intonationScale = intonation / 4`（4.00 = 中立） |
| boundary 境界声調 | オフ時は `isInterrogative` を消し、文末を上げない |
| stretch 伸縮適応 | オン：この層でモーラ長を変え `speedScale=1`；オフ：`speedScale` に任せる |
| pauseContext ポーズ文脈 | オン：疑問文 1.3 倍、初文 0.9 倍；オフ：一律基準 |
| timingWarp 時間軸弯曲 | オン：元のリズムに比例；オフ：全モーラ等長（機械的だが制御しやすい） |
| microProsody 微細韻律 | 番号ハッシュで各モーラに ±3% の音高ゆらぎ、同一文では安定 |

`TtsService` もこの経路を通るよう変更：声の優先順位は「システム Voice > 設定ページで選んだ音源 > エンジン最初のスタイル」、
話速はモーラとポーズに乗算（UtauTTS の `scaledSettings` に対応）、音高は引き続き `pitchScale` 経由です。

### UI

`TtsSettingsActivity` を追加（設定ページ →「システム読み上げ」）。カード順は本家と同じ：システム読み上げ（音源ドロップダウン +
システム TTS 設定を開く + **試聴**）→ 長さ（3 つのスライダー）→ 抑揚（スライダー + 2 つのスイッチ）→ 波形（3 つのスイッチ）
→ 既定に戻す。試聴は現在のパラメータで 1 文を合成してそのまま再生するので、変更後の違いがすぐ分かります。

### デスクトップ検証（推測ではなく実際に実行）

`.work/dl/ttsmap/TtsMapTest.java` が JVM 上で同じ書き換えロジックを 0.vvm に対して実行：

```
[base]   bytes=241196 phrases=7
[mapped] bytes=276524 mora120=5.76s base=5.024s
[slow]   23.381s        # mora 600ms
[flat]   6.571s         # timingWarp オフ、等長
```

結論：これらのフィールドは実際に書き込み可能で、書き換え後も synthesis は検証エラーを出さず、長さも本当に変化します
（同じ文が 5.0 秒 → 23.4 秒）。

## 7j. 音節ごとの編集 + 一括編集（0.12.0、UtauTTS のエディタから移植）

### 入口

会話カードの**音源アバターを長押し**するとエディタに入ります（UtauTTS `ChatActivity` の
`avatar.setOnLongClickListener → openEditor` に対応）。⋮ メニューにも「音節ごとの編集…」「一括編集…」があり、長押しと
メニューは同じページに入ります。

### なぜピアノロールを移植しないのか

UtauTTS のエディタは自前描画のピアノロールで、Go エンジン内の音節ごとの cents 配列とミリ秒長を編集します。VOICEVOX の
編集単位もモーラですが、データ源は `AudioQuery` で、直接書けるフィールドは次のとおりです：

| フィールド | 意味 | 本プロジェクトでの変更方法 |
| --- | --- | --- |
| `Mora.pitch` | **対数音高**（ln Hz；実測 300 Hz ≈ 5.70、0 = 無声化） | n 半音上げ = `pitch + n·ln2/12` |
| `Mora.vowelLength` | 母音区間の長さ（秒） | 長さ倍率を乗算 |
| `Mora.consonantLength` | 子音区間の長さ（秒、null 可） | 同様に乗算 |

そこで UI は「音節ストリップ + 選択音節の 2 スライダー（音高セント / 長さ倍率）+ 文全体の 2 スライダー（移調半音 / 時間軸）」
とし、意味はピアノロールと 1 対 1 に対応させつつ、自前描画の曲線は導入していません。

### 必ず覚えておく罠：対数領域では足し算、掛け算ではない

最初の版は「n 半音上げ」を `pitch * 2^(n/12)` と書きました（「比率を掛ければ上がる」と考えて）。デスクトップで走らせると
すぐ露見し、354 Hz の音節を 6 半音上げると **4039 Hz** になりました。`pitch` は Hz ではなく ln(Hz) を保持しているため、
比率を掛けると対数まで掛かり指数関数的に飛びます。正しくは `n·ln2/12` を足す形で、同じ音節は 501.9 Hz（= 354 × 1.414）に
なり期待どおりです。

同時に、`pitch == 0.0` の音節は**無声化**音節なので必ずスキップし、有声音に持ち上げてはいけません。編集後は `[2.0, 9.0]`
（約 7 Hz〜8 kHz）に clamp し、スライダーを 2 回動かして不正な範囲に届かないようにしています。

### 編集したカードは文全体で合成する必要がある

音節ごとの添字は**文全体**の `AudioQuery` を基準に振られるため、そのカードが自動文分割のままだと添字が分割後の query と
ずれます。したがって `VoiceEdit.isEdited` が真のとき、`beginCard` の `sentences` は `[card.text]` に退化させます
（UtauTTS 側も同じ規則）。音声の書き出し、`.vvproj` の書き出しも文全体・編集後の曲線で行います。

### 一括編集（UtauTTS には無い機能）

複数カードを選択したうえで：短押し「適用」= 各カードの現在値に**加算**（0 半音 / ×1.00 は変化なし）、長押し「適用」=
スライダー値で**上書き**、任意で音源を一括置換、「編集を消去」で選択カードをエンジン自動の韻律に戻せます。音節ごとの
オフセットは元のカードにのみ従い、「全カードに適用」は文レベルの 2 値だけをブロードキャストします。

### 下書きと互換性

`chat_draft.json` の各項目に `pitch` / `scale` / `mora_pitch` / `mora_length` を追加保存します。古い下書きでこれらのキーが
無い場合は `0 / 1.0 / 空` にフォールバックするので、フィールド欠落で読めなくなることはありません。

### デスクトップ検証

`.work/dl/ttsmap/EditTest.java`（`applyEdit` と同構成）を JVM 上で 0.vvm に対して実行：

```
[base]   5.024s
[edited] 5.067s      # 2 番目の音節 +6 半音、×1.6 長；その音節 354 → 501.9 Hz、0.100 → 0.114 秒
[whole]  7.115s      # 文全体 +5 半音、×1.5
```

## 7k. GitHub 公式リポジトリから音源をインストール（0.13.0）

### なぜ「リポジトリ」層がもう 1 つ要るのか

`VoiceCatalog` は**コンパイル時**に固定された 0.17.1 のカタログ（27 パッケージ）で、オフラインで全件を列挙でき、サイズも
キャラ名も正しいのが利点です。欠点は、公式が版を上げたときや、表に無いパッケージ（将来の新キャラ）が入らないことです。
そこで `VoicebankSource` を追加し、実行時に `github.com/VOICEVOX/voicevox_vvm` を読みます。

### 3 つの取得経路を順に降格

| 経路 | URL | 得られるもの | 制限 |
| --- | --- | --- | --- |
| GitHub REST API | `api.github.com/repos/VOICEVOX/voicevox_vvm/releases`、`/releases/tags/<tag>` | tag、`size`（正確なバイト数）、`digest`（`sha256:`） | 未認証は同一出口 IP で 60 回/時、実測でレート制限に当たる |
| releases.atom | `github.com/.../releases.atom` | tag と時刻のみ | 認証不要、制限なし |
| expanded_assets ページ | `github.com/.../releases/expanded_assets/<tag>` | その tag の資産行：ファイル名、`sha256:`、表示用サイズ（**1024 進**） | HTML 解析が必要、構造が変わるとキャッシュに降格 |

3 つすべて失敗したときは `filesDir/github/` のキャッシュ（`releases.json`、`assets-<tag>.json`）を使うので、オフラインでも
前回の一覧を見られます。

### ダウンロード：レジューム + sha256 + ホットロード

- `.part` ファイルがあればその長さから `Range:` を送ります。サーバが 206 を返せば続きを書き、200 を返せば消して最初から
  取り直します（`VoicebankStore.downloadAsset`）。
- 公式資産に `sha256:` がある場合、ダウンロード後にダイジェストを計算して照合し、不一致ならファイルを削除してエラーにします。
- サイズの保険：宣言長より 1 KB 以上短ければ失敗。進捗率はサーバの `Content-Length` を優先します。ページ上の「56.6 MB」は
  丸めた表示値だからです。
- 検証を通ってから `.part → 正式名`、そして `load()` で実行中のエンジンへホットロードします。再起動は不要です。

実測（ローカルの curl）：`Range: 0-1048575` は `206 / bytes 0-1048575/59308488` を返し、全体を落とした後の `sha256` は
ページ上の `sha256:ecd35374…` と完全に一致しました。公式一覧のダイジェストは実用できます。

### UI

音源ページ右上に「GitHub からインストール…」を追加し、`GithubVoicebankActivity` へ遷移します：上部でバージョンを選択
（既定は最新、「更新」で強制的に通信）、1 行 1 つの `.vvm`（既知のパッケージはキャラ名、未知はファイル名、歌唱用の
`s*.vvm` は「歌唱用」と表示——`s0.vvm` は 0.14.0 から同梱）、ボタンは「ダウンロード / 再インストール」。インストール後に
音源ページへ戻ると、カタログ表に無いパッケージは「その他のインストール済み」に現れ、削除できます。

## 7l. 歌唱（0.14.0、OpenUtau のピアノロールを参照）

先に言っておくと、**公式にオープンソース化された VOICEVOX には歌唱機能がありません**。VOICEVOX エディタは読み上げ
（`createAudioQuery` / `synthesis`）だけで、VOCALOID 的な歌唱は `voicevox_core` が 0.16 以降に追加したインターフェースで、
UI は追いついていません。本物のピアノロールは OpenUtau（同じく voicevox_core ベース）と VOICEVOX 自身の `voicevox_song`
（非公開）です。そこでこの版の UI は OpenUtau モバイルに学び、エンジンは voicevox_core の singing インターフェースを使います。

### エンジン側の 2 つのキーワード：教師と歌手

歌唱の経路は 2 段階で、2 段階で使うスタイルは**同じではありません**：

```
Score（音符 + かな歌詞） --createSingFrameAudioQuery(teacherStyle)--> FrameAudioQuery
FrameAudioQuery          --frameSynthesis(singerStyle)-------------> WAV
```

- 「教師」は楽譜を書き出します（`sing` または `singing_teacher` 型）。公式 `s0.vvm` で `sing` なのは
  **波音リツ ノーマル（6000）**だけです。
- 「歌手」は声を出します（`frame_decode` 型）。`s0.vvm` では 3002 四国めたん〜3074 琴詠ニア など数十個が歌えます。
- `3002` を教師にすると `StyleNotFoundException` になり、エラーメッセージには `[singing_teacher, sing]` しか受け付けないと
  明記されます。
- `0.vvm` のスタイルはすべて `streaming_talk` で 1 つも歌えません。だから歌唱には `s0.vvm` が必要で、これが同梱され、
  APK が 97 MB から 231 MB に増えた理由です。

### フレームレート（実測、ドキュメントの引用ではない）

`4200` フレームの出力は `44.800` 秒で、`f0` 配列の長さもフレーム数と一致します：

```
1 フレーム = 24kHz で 256 サンプル = 10.6667 ms、93.75 フレーム/秒
```

そこから `SECONDS_PER_FRAME = 256.0 / 24000.0` とし、`SongScore.framesOf(tick)` はこれで丸めます。

### 守るべき制約：先頭と末尾は休符

`Score.validate()` は 3 種類の楽譜を拒否します：休符で始まらない、休符で終わらない、音符の間に隙間がある。そこで
`SongScore.toEngineScore()` が 4 つのことをします：

1. 最初の音の前に最低 `max(隙間, 0.05s)` の無音を挿入；
2. 隣接する音符の隙間はすべて休符で埋める（1 フレーム未満は 1 フレーム扱い、そうしないとエンジンが不連続とみなす）；
3. 末尾に `0.05s` の休符を追加；
4. USTX の `+`（タイ）を直前の同音高の音符に統合。

同じアルゴリズムをデスクトップで再現（`.work/dl/ttsmap/SongDemo.java`）：6 音 `ドレミファソら`、120 BPM、4/4 で、
エンジン音符 8 個（休符 5 フレーム + 6×47 フレーム + 末尾休符 5 フレーム = 292 フレーム）を生成し、
`createSingFrameAudioQuery(6000)` が通り、`frameSynthesis(3002)` が 149548 B / 24 kHz / モノラル / **3.115 秒**を出力、
292 フレーム × 10.667 ms と完全に一致しました。

### UI（OpenUtau モバイルに学ぶ）

`SongActivity`：上部ツールバー + 歌手ドロップダウン + BPM 入力 + 操作ヒント 1 行、中央に `PianoRollView` のピアノロール、
下部にトランスポートバー（再生 / 停止 / 状態 / ズーム）。

ピアノロールの数値：鍵盤幅 46 dp、音域 MIDI 24–108、キー高 34 dp、1 拍は既定 96 px（ズーム 0.25×〜4×）。

ジェスチャは OpenUtau の習慣に合わせています：

| 操作 | 結果 |
| --- | --- |
| 空白をタップ | 最も近い 1/16 拍に音符を追加、歌詞は直前の音符を引き継ぐ（既定は「ら」） |
| 音符本体をドラッグ | 移動（横は 1/16 拍、縦は半音にスナップ） |
| 音符の右端をドラッグ | 長さ変更（最短 1/16 拍） |
| 音符を長押し | ダイアログで歌詞 / 音高 / 削除 |

ドラッグは「押した瞬間の元値 + 総移動量」で計算し、フレームごとに加算しません。指の震えで音符が飛ばないようにするためです。

歌詞は**かな**のみ受け付けます（`Kana.isSingable`）：`SongNote.lyric` はひらがなを保持し、エンジンへ送る前に
`Kana.toKana()` でカタカナへ変換します。voicevox_core の歌唱モデルはカタカナを要求し、漢字や英語は解析に失敗します。

### インポート / エクスポート（`.ustx` / `.ust` / `.vvproj`）

3 つの形式とも公式 schema に沿って手書きで読み書きしており、YAML ライブラリは入れていません（USTX で使うのはごく狭い
範囲の YAML だけです）。

`.ustx`（OpenUtau）：

```
ustx_version / resolution: 480
tempos[{position,bpm}] / time_signatures[{bar_position,beat_per_bar,beat_unit}]
tracks[]{singer, phonemizer, track_name, mute, solo, volume, pan}
voice_parts[]{position, duration, track_no, notes[]{position, duration, tone, lyric, pitch}}
```

キー名は**2 通り**あります：OpenUtau が書き出すのは snake_case（`voice_parts` / `track_name`）で、C# のプロパティ名は
camelCase（`voiceParts` / `TrackName`）です。0.22.1 以降の `UstxFile.parse` は `_` と空白を除いて小文字化してから比較する
ため、どちらでも読めます（0.22.0 は後者しか受け付けず、実在のプロジェクトで `no note found in .ustx` を投げていました）。
リスト項目はインデントで判別します：OpenUtau はパートが 0 桁・音符が 2 桁、旧版の本アプリの書き出しは 2 桁・6 桁で、
両方を読める必要があります。歌詞の `+` は `toEngineScore()` での統合用に保持し、解析できない行は `skipped` に数えて
通知します。`UstxFile.build` は **OpenUtau 本来のキー名**で書き出すので、PC でもそのまま開けます（singer は空にし、
OpenUtau が `USinger.CreateMissing()` で音源を探します）。

`.ust`（UTAU 旧形式、0.23.0）：

```
[#SETTING] Tempo=164.00 ...
[#0001] Length=240 / Lyric=た / NoteNum=70
```

UST には **position フィールドがありません**：n 番目の音符の位置は、それ以前のすべての `Length` の合計です。そのため
`UstFile.parse` はブロック順に積算します。`Lyric=R`（`-` を使うツールもあります）は休符で、位置だけ進めて音符を作らない
ため、読み込み後は無音になります。`を → お / ゐ → い / ゑ → え` を正規化し（VOICEVOX の楽譜は「ヲ」を受け付けません）、
`PBS/PBW/PBY` のピッチベンドはツールごとに縦軸の単位（半音 / セント）が揃っていないため変換しません。文字コードは
BOM → 厳密 UTF-8 → Shift-JIS の順に切り替えるので、古い日本語プロジェクトも変換不要です。1 つの `.ust` は 1 トラック
だけなので、複数声部はファイルを複数選び、ファイル名のトラックとして結合します。

`.vvproj`（VOICEVOX エディタ）：

```
appVersion / talk{audioKeys,audioItems} / song{tpqn, tempos, timeSignatures, tracks{id:track}, trackOrder}
track = name, singer{engineId,styleId}, singingTeacher{styleId}, notes[]{id,position,duration,noteNumber,lyric},
        pitchEditData[], volumeEditData[], phonemeTimingEditData{}, solo, mute, gain, pan
```

音符のフィールドは **`noteNumber`**（`tone` ではない）で、`lyric` は空でも構いません。`pitchEditData` / `volumeEditData` は
空配列で書き、エディタが既定の曲線を補います。インポート時は `singer.styleId` を読み、端末にそのスタイルがあれば歌手を
自動で切り替えます。

WAV 書き出しは別入口です（同じ `frameSynthesis` を使い、SAF の出力ストリームへ直接書き込みます）。

### 入口

- 設定ページ「歌唱…」
- 会話ページのオーバーフローメニュー「歌唱…」

### 同梱モデルの入れ方

`s0.vvm`（124 MB）を `assets/models/` に置き、`AssetInstaller` の `BUNDLE_VERSION` を `0.17.1-1` から `0.17.1-2` へ
上げています。既存ユーザーはアップデート後に再展開して歌唱モデルを取得します。`.vvm` は `build.gradle.kts` で
`noCompress += "vvm"` としているため `assets.openFd().length` でサイズ比較ができ、長さが一致すればスキップするので、
起動のたびに 124 MB をコピーし直すことはありません。

### 既知の制限

- アテンションは O(n²)：36000 フレームでは ORT が約 11 GB を一度に確保しようとして失敗します。1 分程度の曲は問題なく、
  それ以上は分割が必要です（現時点で自動分割はありません）。
- `pitchEditData` の曲線編集（OpenUtau の調音ペン）は未実装で、音符の音高と長さだけ変更できます。
- 再生は「曲全体を合成してから再生」なので、長い曲では最初の音までの待ちが目立ちます。

## 7m. 長い曲の自動分割 + 調音ペン（0.15.0）

### なぜ分割するのか：O(n²) のアテンション

`frameSynthesis` のアテンションはフレーム数の二乗で増えます。0.14.0 で記録した罠：36000 フレームで ORT が約 11 GB を
要求しました。この数から逆算すると、1 フレームあたりの二乗係数は約 8.5 バイトです：

| 1 セグメントのフレーム数 | 長さ（約） | アテンションバッファ |
| --- | --- | --- |
| 2048 | 21.8 秒 | ≈ 35 MB |
| 4096 | 43.7 秒 | ≈ 142 MB |
| 8192 | 87.5 秒 | ≈ 570 MB |
| 12000 | 128 秒 | ≈ 1.2 GB |

そこで `SongRenderer.DEFAULT_MAX_FRAMES = 4096`：43.7 秒で 1 セグメント、バッファ約 142 MB はスマートフォンでも収まり、
分割回数も継ぎ目が目立たない程度に収まります。

### どこで切るか：音符の境界だけ

`SongScore.chunks(maxFrames)` は累積フレーム数でグループ化し、**切れ目は音符の先頭にしか置かず**、音節を真っ二つにしません。
各セグメントでは：

1. 音符位置を 0 へ平行移動；
2. 調音曲線をセグメントに合わせて移動し、区間の先頭と末尾に「切れ目での補間点」を 1 つずつ足して、セグメントを跨ぐ曲線を
   つなげる；
3. 先頭と末尾の無音を、曲全体の 0.05 秒から **0.011 秒（約 1 フレーム）** に短縮——エンジンは前後の休符を必須としますが、
   セグメント間は 1 フレームで十分で、聞こえ方は区切りではなく息継ぎになります。

### 連結：44 バイトの WAV ヘッダを自分で書く

`frameSynthesis` はセグメントごとに完全な WAV を返します。連結時はチャンクごとに `data` セグメントを探し（ヘッダが必ず
44 バイトとは仮定しません）、PCM を順に 1 つのファイルへ書きます。総長は全セグメントを書き終えるまで分からないため、先に
ヘッダを書き、最後に `RandomAccessFile.seek` で `RIFF` と `data` の 2 箇所のリトルエンディアン長を埋め戻します。

### 調音ペン

0.14.0 の `synthesizeSong` はクエリと合成を一度に行っていたため中間結果が取れず、音高を編集できませんでした。0.15.0 は
エンジンインターフェースを 2 つに分けました：

```
createSingFrameQuery(score, teacher) -> FrameAudioQuery（f0 は書き込み可能な float[]、単位 Hz）
frameSynthesize(query, singer)       -> WAV
```

- UI：トランスポートバーの「調音」スイッチを入れると指がペンになります。音符の上を横にドラッグし、縦方向で「この音符に対して
  何半音上げ下げするか」を決めます。範囲は ±12、1/16 拍 + 0.1 半音で丸めます。
- 適用：`f0[i] *= 2^(semitone/12)`（対数領域では比率を**掛ける**——0.12.0 の音節編集の罠と同じ由来）。`f0[i] <= 0`
  （休符 / 無声化）はスキップします。
- フレームと tick の対応：i 番目のフレーム = `(i - 先頭休符フレーム数) * 256/24000` 秒で、エンジンのフレーム数は音符
  フレーム数の合計です（実測 292 フレーム = 292×256 サンプル）。したがってこの対応は正確です。
- 消去：メニュー「調音をクリア」。

### エクスポート互換

- `.vvproj` の `pitchEditData` は公式に `z.array(z.number())`、**フレームごとの絶対 Hz** で、データ無しはセンチネル
  （ここでは `-1`）。書き出し時は「相対半音」を `440 * 2^((n-69)/12) * 2^(off/12)` に換算し、読み込み時は半音に戻して
  1/16 拍で統合します（そうしないと 5 分の曲で十数万点が生成されます）。
- `.ustx` の調音点は `pitch.data: [{x: 音符先頭からのミリ秒, y: 0.1 半音}]` + `snapFirst` で、書き出し時は各音符の先頭と
  末尾に補間点を 1 つずつ足します。読み込み側は USTX の pitch セクションをまだ読みません（書き出せば OpenUtau は認識し、
  読み込むと調音は無視されます）。

### デスクトップ検証（今回は本当に 50 秒の曲を実行）

`.work/dl/ttsmap/SongLong.java`、100 音 × 0.5 秒 = 50 秒、4096 フレームで分割：

```
chunks=2  frames=4091/613
chunk 0 f0=4091  pcm=2094592
chunk 1 f0=613   pcm=313856  tunedFrames=613   （セグメント全体を +3 半音）
totalFrames=4704  pcmBytes=2408448  seconds=50.176  renderMs=16761
```

- 総フレーム数はセグメントのフレーム数の合計と一致（4091+613=4704）し、分割で音が欠けても増えてもいません；
- 50.176 秒 ≈ 50 秒 + 2 セグメントの前後無音（4 × 約 11 ms + 音符間の隙間埋め）で整合します；
- レンダリング 16.8 秒 / 50 秒 ≈ **実時間の 3 倍速**、5 分の曲なら約 100 秒；
- 調音した 613 フレームはすべて `2^(3/12)` で f0 を変更し、休符フレームには触れていません。

## 7n. マルチトラック + 音声トラック（0.16.0、OpenUtau を目標）

### データ構造

```
SongProject(title, tempo, tpq, tracks[], activeIndex)
  └ SongTrack(name, score{SongScore}, singerStyleId,
              mute, solo, gainDb, pan,
              audioPath?, audioSeconds, peaks)
```

- 歌唱トラック：`audioPath == null`、中身は `SongScore`（音符 + 調音曲線）で、エンジンが声を出します；
- 音声トラック：`audioPath` はインポート時にデコードした「24 kHz モノラル WAV」キャッシュを指し、`peaks` は 512 点の波形で、
  レンダリング時は 1 本のミックス元として扱い、エンジンを通しません。

`SongProject.syncTempo()` はテンポ / 解像度を各トラックの `SongScore` へ同期します（エンジンのクエリに必要）。これが無いと、
BPM を変えた後に一度もアクティブにしていないトラックが古いテンポのままになります。

### 音声トラックの取り込み

`AudioImporter`：`MediaExtractor` で最初の audio トラックを探す → `MediaCodec` でデコード → フレームごとに多チャンネルを
平均してモノラル化 → **ストリーミング線形補間**で 24 kHz へリサンプル → WAV を書く（先に 44 バイトのヘッダを確保し、最後に
長さを埋め戻す）。ストリーミングにするのは「全部 FloatArray に読む」と 10 分の 48 kHz ステレオが 1 億 1500 万サンプル、
float で 460 MB になるためです。

インポート後に 512 バケットのピーク（各バケットの絶対値最大）を計算し、ピアノロール上に「音声ブロック + 波形」として描きます。

### ミックス（OpenUtau のトラックごとの音量 / パンに目標を置く）

`SongRenderer.renderProject()`：

1. まず `audibleTracks()` で絞る：ミュートを外す。1 本でも solo があれば solo トラックだけ残す；
2. 各歌唱トラックは従来どおり 4096 フレームで分割して 24k モノラルの一時ファイルへ、音声トラックはキャッシュをそのまま使用；
3. 各トラックをブロック（4096 サンプル）ごとに読み、`v = s * 10^(gainDb/20)`、次に `pan ∈ [-100,100]` から左右ゲインを計算：
   左 = `pan<=0 ? 1 : 1-pan`、右 = `pan>=0 ? 1 : 1+pan`（中央では両方 1.0、片側へ振ったときだけ反対側が減衰）；
4. 加算、クリップ、**ステレオ** WAV（24 kHz / 16bit / 2 チャンネル）として書き出し。

タイムライン長は全トラックの最大長で、短いトラックは自然に無音になります。

### UI

- 上部にトラック帯が 1 行増える：`1 Track1 M S` のようなボタン。タップ = トラック切替、長押し = そのトラックの設定；
- トラック設定：名前、音量 dB（-60..12）、パン -100..100、ミュート、ソロ、歌手（歌唱トラック）、削除；
- 「＋トラック」で歌唱トラック追加、「＋音声」で SAF から音声をインポート；
- 音声トラックに切り替えるとピアノロールは音声ブロック（波形 + ファイル名）になり、調音ペンは自動で無効になります。

### 形式の対応

| 形式 | マルチトラック | 音声トラック | ミックスパラメータ |
| --- | --- | --- | --- |
| `.vvproj` | `song.tracks{}` + `trackOrder[]`、トラックごとに notes/pitchEditData | 書かない（VOICEVOX エディタに音声トラックが無い） | `gain` / `pan` / `mute` / `solo` |
| `.ustx` | `tracks[]` + 歌唱トラックごとに `voiceParts[]`（`trackNo` が対応） | 書かない（`waveParts` はプロジェクト隣に音声ファイルが必要で、SAF では提供できない） | `Volume` / `Pan` / `Mute` / `Solo` |

### 検証状況（正直な説明）

- コンパイルは通り、`versionCode 16 / 0.16.0`、`SongActivity` と新しいコントロールは APK 内にあります；
- ミックス式と 0.15.0 の分割レンダリングは静的な導出と、以前のデスクトップエンジンテストのみ；
- **音声デコード（MediaCodec）とミックス経路全体は実機未検証**——この環境には Android 端末が無く、MediaCodec は JVM 上で
  動きません。最初の音声インポートが失敗した場合、`LogStore` に `song` タグの例外が残ります。

## 7o. レンダリングしながら再生（0.17.0）

以前は「再生」を押すと曲全体を `renderProject()` でレンダリングしてから音が出ました：50 秒の曲で 16 秒待ち、5 分の曲では
1 分半待ちでした。0.17.0 は**時間窓**単位でレンダリングしながら再生します。

**窓の切り方**：「全トラックの無音点」だけを窓の境界にします——全歌唱トラックの音符区間の和集合を取り、その隙間の両端が安全な
点です。これにより音節を真っ二つにすることが決してなく（そうなると同じ音節が 2 回歌われます）。各窓はフレーム予算 `4096` まで
詰められ、`SongProject.windows(maxFrames)` が担当します。

**1 窓のレンダリング**：各歌唱トラックで `Score.windowSlice(start, end)` が窓内の音符を取り（0 へ平行移動、調音曲線も窓に
合わせてスライス）、トラックごとに 24k モノラルの一時ファイルへレンダリングします。音声トラックは時間をサンプルオフセットに
換算して元ファイルの一部を読みます。その後 `gain/pan` で 24k ステレオの `seg-N.wav` にミックスします。1 窓書き終えるたびに
`SongRenderer.Segment(index, total, startTick, endTick, file, samples)` をコールバックします。

**再生キュー**：Activity は窓 0 を受け取るとすぐ `MediaPlayer` を起動し、以降の窓を順にキューへ入れます。現在の窓が終わった
ときに次の窓が用意できていれば継ぎ目なく繋ぎ、できていなければ「次のセグメントを合成中…」と表示して待ちます。再生ヘッドは
`startTick + 再生済みミリ秒 / 1 tick あたりのミリ秒` で進みます。「停止」を押すと `renderToken` が増え、レンダリングスレッドは
次の窓の開始時に token が変わったのを見て終了し、同時にプレイヤーを解放します。

**代償**：曲全体は依然として窓ごとの逐次合成なので総時間は変わりません（約 3 倍速のまま）が、最初の音は「曲全体を待つ」から
「1 窓を待つ」へ短縮されます（43.7 秒以下の曲は窓が 1 つなのでほぼ即座に鳴ります）。セグメント間にファイル切替が 1 回あり、
測定前には数ミリ秒の隙間が出るかは確認できません。もし隙間が聞こえたら、`setNextMediaPlayer` で次セグメントを先に掛ける
方式に変更できます。

## 7p. `.ustx` インポートの修正（0.17.1）

0.14.0 で書いた `.ustx` パーサは最初から壊れていて、実際に使われていませんでした：
`when (key) { "notes:" -> inNotes = true }` の `key` は最初のコロンで既に分割済みなので常に `notes` と等しく、
`inNotes` が真になることはありません。さらに `voiceParts` 配下の `-` で始まる行（各音符を含む）がすべて「新しい part」と
扱われていました。結果として「空の part が大量」→ `no note found in .ustx` が投げられていました。0.17.1 でこの部分を
書き直しました：

- `notes:` を単独で判定；
- part 行（インデント 2）と音符行（インデント 6 以上）をインデントで区別し、`noteIndent` が最初の音符のインデントを覚える；
- 音符内の `pitch.data` も読み込むように変更（`{x: ミリ秒, y: 0.1 半音}` → `PitchPoint(絶対 tick, 半音)`）。以前は書き出しのみ；
- `.ustx` のインポート後に `fillSingers()` を 1 回実行：`.ustx` は歌手を含まないため、補わないと全トラックが
  `singerStyleId = 0` になり、レンダリングで歌手が見つからず曲全体が無音になります。`playSong()` にも同じフォールバックを
  追加しました。

回帰テスト `app/src/test/java/.../UstxParseTest.kt`：実サンプル 4 件（`ミク` 472 音 / `雨衣` 359 音 / `AI` 50 音 /
3 トラック統合 881 音）+ `build → parse` の往復 1 回、すべて成功（`./gradlew :app:testDebugUnitTest`）。

## 7q. 0.18.0：合成キャッシュ / ピアノロールの縦ズーム / 公式 ENGINE API

### 1. セグメント合成キャッシュ（`RenderCache.kt`）

歌唱の 1 セグメントは約 40 秒・約 2 MB で、以前は再生のたびにモデルをゼロから走らせていました：音符を 1 つ変えると曲全体を
再計算し、繰り返し再生でも同じでした。0.18.0 でディスクキャッシュを追加し、粒度は `SongRenderer` のチャンクそのものです：

- キー = SHA-256(バージョン + テンポ + tpq + 歌手 styleId + 教師 styleId + そのセグメントの全音符（位置/長さ/音高/歌詞）+
  そのセグメントの調音曲線)、先頭 128 bit をファイル名に使用；
- 値 = 完全な WAV（44 バイトヘッダ + PCM）。書き出しへの連結にも `MediaPlayer` への供給にもそのまま使えます；
- ディレクトリ `filesDir/rendercache/`（`cacheDir` ではないので、システムのキャッシュ削除で直前に合成した曲が消えません）、
  上限 512 MB、超えたら「最も長く未使用」から 80% まで削除；
- `SongActivity` は `playSong()` のたびに `resetStats()` を呼び、レンダリング後にヒットがあれば状態バーに
  「うち N セグメントは合成キャッシュから」と表示します。メニュー「合成キャッシュを削除」で一括消去。

入力が変わればキーも変わるので、「音符を変えたのに古い音声が流れる」ことは起きません。WAV 書き出しも同じ
`renderProject(..., cache = renderCache)` を通るため、試聴済みのセグメントは書き出し時に再計算されません。

### 2. ピアノロールの縦方向の幅

以前は `keyHeight` が 34dp 固定、音域も 24..108 に固定で、1 画面に 16 半音しか見えませんでした。現在は：

- 既定の行高 22dp（1 画面で約 25 半音）、音域は MIDI 0..127 まで開放；
- `offsetTone` を `Int` から `Float` に変更し、ドラッグが連続スクロールになり、1 マスずつ飛ばなくなりました；
- `zoomVertical(factor)`：ビューポート中心の音を基準に行高をズーム、範囲は 9dp（全音域）〜64dp（ピッチベンドの微調整）；
- `fitNotesVertically()`：現在の楽譜の音域から行高を自動選択して中央寄せ；
- ピンチ：横は拍幅、縦は行高、2 軸を独立に判定（3% のしきい値でブレ防止）；
- メニューに「行高を拡大 / もっと音を表示 / 全音符を画面に収める」を追加。

### 3. 公式 VOICEVOX ENGINE API（`EngineApi.kt`）

同じポート（既定 8765）で、`/v1/*`（UtauTTS 外部音源プロトコル）に加えて、ルートパスが公式 ENGINE プロトコルとして
応答するようになりました：

| メソッド | パス | 説明 |
| --- | --- | --- |
| GET | `/version` | `"0.17.1"`（core のバージョン） |
| GET | `/speakers` | キャラ + スタイル（`type` は talk / sing / singing_teacher / frame_decode） |
| GET | `/speaker_info?speaker_uuid=` | 構造は正しく、アイコン / 立ち絵 / 試聴は空（公式素材は同梱しない） |
| GET | `/engine_manifest` `/supported_devices` `/models` `/setting` | クライアントの互換性判断用 |
| POST | `/audio_query?text=&speaker=&is_kana=` | テキスト → AudioQuery |
| POST | `/accent_phrases?text=&speaker=&is_kana=` | 韻律のみ解析 |
| POST | `/validate_kana?text=&speaker=` | 正当なら `true`、不正なら 422 |
| POST | `/synthesis?speaker=` | AudioQuery(JSON) → WAV |
| POST | `/multi_synthesis?speaker=` | AudioQuery 配列 → zip(000.wav…) |
| POST | `/cancellable_synthesis` `/connect_waves` | 公式と同じ意味 |
| POST | `/sing_frame_audio_query?speaker=` | 楽譜 → FrameAudioQuery |
| POST | `/frame_synthesis?speaker=` | FrameAudioQuery → WAV |
| POST | `/sing_frame_f0` `/sing_frame_volume` | 音高 / 音量カーブ |

実装上の 2 点：

- `serve()` は以前 query string を捨てていましたが、現在は map に解析して `dispatch` へ渡します。公式エンドポイントは
  `text` / `speaker` をこれで受け取ります；
- 公式エンドポイントは**トークン認証を行いません**：公式プロトコルで書かれたクライアントは `X-UtauTTS-Token` を知らず、
  サーバは `127.0.0.1` にのみバインドするためローカル信頼は妥当です。`/v1/*` は従来どおり検証します。

`MAX_BODY` を 1 MB から 8 MB へ拡大（`sing_frame_*` の f0 配列が長くなるため）。

デスクトップ検証（実 core + 実モデル、`ApiTest.java`）：`createAudioQuery` が 2 文 5 モーラを取得、`fromAccentPhrases` で
再構築後に `validate()` が通り 87 KB の WAV を合成；`createAudioQueryFromKana("コン'ニチワ")` も正常；
`createSingFrameF0/Volume` が 141 フレーム、`frameSynthesis` が 72 KB の WAV を出力。

### 4. 0.18.1：書き出しで前奏の無音が消える

症状：マルチトラックのプロジェクトを WAV に書き出すと、全トラックの先頭の無音が消え、いきなり歌声から始まる。

原因は `SongScore.chunks()`：各セグメントの開始を「そのセグメントの最初の音」(`start = group.first().position`) とし、
音符から `start` を引いて 0 へ平行移動し、`render()` が各セグメントを順に先頭から詰めて書いていました。そのため先頭の無音は
データレベルで存在しませんでした。しかも冒頭だけではなく、セグメント間の長い休符も圧縮されていたので、長い曲ほど後半が
急ぎ足に聞こえていました。

修正は音声バイトに触れず、分割の約束だけを変えました：

- セグメント 0 は tick 0 から、以降のセグメントは**前セグメントの終点**から（`previousEnd`）；
- 音符のローカル座標 = 元の位置 − セグメント開始。これにより先頭の空拍が楽譜の最初の音の `position` になります；
- `toEngineScore()` は元々、最初の音の前の `gap` を休符に補う（最初の音の前は `max(gap, leadRest)`）ので、無音がそのまま
  エンジンの楽譜に入ります。

レンダリングしながら再生側の同種の問題も併せて修正：`renderSegments` のセグメント長は以前「全ソースの中で最長のもの」で、
歌唱トラックが短いとセグメント全体が短くなり、後続が全体として前倒しになっていました。現在は
`project.framesBetween(start, end) * 256` に固定し、マルチトラックでも窓に厳密に整列します。

検証：

- 単体テスト `ChunkTimelineTest` を追加（4 例）：セグメント 0 の `startTick=0` と最初の音の位置保持、以降のセグメントの開始 =
  前セグメントの終点、隣接セグメントの連続性と最終セグメントの終点 = 曲の終点、`windowSlice` が窓内の無音を保持すること。
  `framesOf` は 1920 tick = 188 フレーム、7200 tick = 703 フレームを検証。
- デスクトップで実エンジンを使って `LeadingRestTest` を実行：楽譜 = 188 フレーム休符 + 47 フレーム「ラ」+ 1 フレーム休符、
  合成結果 60416 サンプル（= 236 フレーム × 256、誤差 0）、最初の音は 1.997 秒で発音（期待値 2.005 秒）。休符が本当に
  同じ長さの無音になったことを示します（無音区間に約 −50 dB のノイズフロアがあるのはエンジンの特性で、デジタルゼロでは
  ありません）。

## 7r. 0.22.0：GPU / CPU の二重バックエンド + 文単位の合成キャッシュ

**加速バックエンドの切り替え。** `Synthesizer.Builder.accelerationMode` は CPU / GPU の 2 択だけで、実際にどの実行
プロバイダ（CUDA / DirectML など）が動くかはネイティブの ONNX Runtime が決めます。Android の多くの端末はこれらの EP を
同梱していないため、GPU セッションの構築は `GpuSupportException` を投げます。したがって**ベストエフォート**です：

- 設定に「合成の高速化」カードを追加：CPU / GPU のラジオと現在のバックエンド表示。設定は `engine_prefs`
  （文字列 `cpu` / `gpu`、既定は CPU）に保存；
- `VoicevoxEngine.switchAcceleration()` は `Synthesizer` をその場で再構築：旧ハンドルを解放（`System.gc()` で
  ネイティブメモリを早めに回収）、目標モードで構築し、読み込み済みの `.vvm` をすべて再登録して metas を再取得。
  エンジンのオブジェクト同一性は変わらないため、`ChatActivity` / `MainActivity` / `TtsService` の参照は更新不要で、
  切り替え後すぐに有効になります；
- GPU 構築に失敗したら `catch (Throwable)` で CPU へ戻し、例外文言を `gpuFallbackReason` に記録。設定には
  「現在のバックエンド：CPU（GPU 利用不可：…）」と表示し、設定値とラジオも CPU へ戻します（そうしないと起動のたびに
  必ず失敗するセッションを待ち続けます）；
- 非対応が判明済みなら `switchAcceleration()` は即座に戻り、再構築しません。

**文単位のキャッシュ。** 歌唱セグメント用の `RenderCache`（LRU、超過時 80% まで削除）を再利用し、別ディレクトリ
`filesDir/sentencecache`、上限 256 MB：

- テキスト→WAV の 3 入口（`synthesizeWav` / `synthesizeEdited` / `synthesizeForTts`）がまずキャッシュを参照し、ヒット時は
  ネイティブに入らずバイトを返します。`synthesizeQuery`（AudioQuery 入力）はキャッシュしません — 同じテキストでも query の
  形は無数にあり、安定したキーを作る価値がありません；
- キー = 入口種別 + **実際のバックエンド** + スタイル + 全パラメータ + テキスト。編集は `VoiceEdit` 全体（map をキー順に
  シリアライズ）を、TTS は `TtsPrefs.Conf` の全フィールドと速度・音高の倍率を含むため、どれか 1 つ変わればキーが変わり
  ます；
- バックエンドもキーに含めます：GPU と CPU の浮動小数点結果は微妙に異なり得るため、切り替え後に古いファイルを
  ヒットさせるべきではありません；
- 設定に「合成キャッシュ」行を追加：使用量とクリアボタン、クリア後は解放量をトースト表示。

検証と制限：

- `./gradlew assembleRelease` は成功。手元に Android 実機がないため、**実際の GPU セッション構築は未検証**です。
  「失敗 → フォールバック」の経路はコード上で閉じています；
- キャッシュの効果はテキストの重複度に依存します：連続再生、全音声の書き出し、同じ文を繰り返すシステム読み上げで
  最も効果が出ます。

## 7s-24. 0.42.0：普通話の四声をピッチに書き込む

ZH→JA は「字→仮名」だけで、声調は変換時に失われていました。日本語音源は独自の型で文全体を
持ち上げ、「妈麻马骂」の自動韻律は 0 / +4.1 / +5.5 / +5.3 半音——四つの音节がほぼ同じに聞こえます。

### フレーズを切る理由

同じアクセント句の中ではピッチが補間され、書き込んだ目標が平坦化します。文全体で 1 フレーズだと
0 / −5.3 / −8.1 / −2.4、音节ごとに切ると 0 / −3.5 / −5.9 / +4.3 と四つの点が残りました。
そこで読み上げ計画は音节の間に `、` を入れ、挿入した間を 60 ms に縮めています。

### 単位

`mora.pitch` は ln(Hz)（`analyzeMoras` が `exp(pitch)` で Hz を出している）なので、
半音は `ln2/12 ≈ 0.0578` で換算します。デスクトップ実測で pitch 差 0.48 が f0 約 0.68 倍、
およそ 5.6 半音で桁が合っています。

### 四声テンプレート

T1 高平 +2.5、T2 低始 −1.6、T3 更低 −2.6、T4 高始 +2.6 半音。mora が 1 つの音节は**始点**を使い、
中点だと T2 と T4 が同じ値に潰れます。語流の下降（1 音节 −0.35、−3 で頭打ち）、文末下降、疑問文上昇。

### 範囲

読み上げのみ（会話・単文・システム TTS）。歌唱は従来の仮名変換で歌詞は分割しません。
日本語の音素体系の制約により四声の区別の改善であって標準普通話ではありません。既定は無効、強度 0–2。

## 7s-23. 0.41.1：システム読み上げの握手を埋める

システム設定で優先エンジンに選ぶと戻ってしまう、選べたとしても「既定の言語状態：中国語（中国）は非対応」。
どちらもエンジン本体ではなく**握手**の問題でした。

### 旧式の探り：`CHECK_TTS_DATA`

华为 EMUI / HarmonyOS は優先エンジンを保存する前に `android.speech.tts.engine.CHECK_TTS_DATA` を送ります。
無応答だと「音声データが不完全」と判断し、`tts_default_synth` を書かない。モデルと辞書は APK に同梱で
ダウンロード不要ですが、プロトコル上は応答が必要です。`TtsCheckDataActivity`（`Theme.NoDisplay`、
`exported=true`）が `CHECK_VOICE_DATA_PASS` と `jpn-JPN` / `zho-CHN` / `eng-USA` を返します。

### 「中国語は非対応」の理由

AOSP の `getDefaultVoiceNameFor()` は `LANG_AVAILABLE(1)` と `LANG_COUNTRY_VAR_AVAILABLE(3)` だけを見て、
`LANG_COUNTRY_AVAILABLE(2)` を飛ばします。日本語に 2 を返していたため既定 voice が null になり、
設定画面が「非対応」と表示して試聴を灰色にしていました。言語+国が一致なら 3、言語のみ／国違いは 1、
未知は 0 に変更。voice も ja / zh / en の三通り（`-zh` / `-en` 接尾辞、旧 `voicevox-<id>` も有効）で
報告し、「システム言語優先」で並べます。

### 歌唱画面の名前

`s0.vvm` の歌唱スタイル id は `VoiceCatalog.packs` に無いため `labelOfStyleId()` が null を返し、
日本語の「キャラ / スタイル」に戻っていました。`localizedSingingStyles()` を `character()` / `style()`
から組み立てる形に変え、話し声と歌声で同じ訳名を共有します。

### 利用規約

初期設定の規約本文を書き直しました。九ページの流れ、設定の取り込み／書き出し（API トークン除外）、
システム読み上げと中国語読み、三つの通信場面、画面の中国語名は表示専用であることを明記しています。

## 7s-22. 0.41.0：名前を揃え、色は一本道に

新機能はありません。今回は片付けです。**全キャラに中国語名**、**色はすべてテーマ属性から**、
**実画面ガイドに置き換わった旧テキストガイドを全削除**。

### 名前は萌娘百科の記事名に合わせる

話声と歌声は `VoiceCatalog.charZh` 一枚を共有するので、一か所直せば両方の選択肢に反映されます。
`Template:VOICEVOX` と突き合わせ：ずんだもん = 俊达萌、四国めたん = 四国玫碳、
春日部つむぎ = 春日部䌷、東北ずん子／イタコ／きりたん = 东北俊子／东北伊达子／东北切蒲英、
九州そら = 九州宇宙、中国うさぎ = 中国兔、もち子さん = 模型娘饼子、中部つるぎ = 中部剑、
ぞん子 = Zone子、ユーレイちゃん = 幽灵酱、冥鳴ひまり = 冥鸣阳葵、波音リツ = 波音Ritsu、
櫻歌ミコ = 櫻歌Miko、麒ヶ島宗麟 = 麒ヶ岛宗麟。記事のない二人はここで訳しました：
ちび式じい = 迷你式爷爷、ナースロボ＿タイプＴ = 护士机器人T型。

前版で日本語のまま残っていた五つを埋め、コミュニティの呼びとずれていた三つも直しました
（玄野武宏が「玄武」、波音リツが「波音律」、冥鳴ひまりが「冥鸣Himari」になっていた）。

`VoiceCatalogNamesTest` がこれを固定します。53 人と全スタイル名を走査し、中国語名・英語名が
本当に変わっていることを要求（ラテン名、漢字のままの日本語名、「女声1」のような元から中国語のものを除く）。

### 色は動的配色と緑ベースで同じ経路

Material3 の動的配色は Activity 生成時に**テーマ属性へ**システム色を書き込むもので、
`@color/md_*` リソース自体は変わりません。そこを直読みしている箇所は動的配色でも緑のまま残ります。
残っていた三つを片付けました：

- `bg_oobe_terms` → `?attr/colorSurfaceVariant` と `?attr/colorOutline`
- `bg_chat_gradient` → `?attr/colorPrimaryContainer` → `?attr/colorSurface`
- `bg_avatar_circle` → `?attr/colorSecondaryContainer`

コード内の固定色も同様です。会話画面のアイコンは固定の淡色六色から
`colorPrimaryContainer` / `colorSecondaryContainer` / `colorTertiaryContainer` の三組＋各 `on*Container` に。
カードの枠線は `colorPrimary`、ピアノロールの選択音符は `colorOnPrimary`、鍵盤は
`colorOutline` / `colorSurfaceVariant`（白黒は音級の意味だけに）、ガイドの覆いのフォールバックは
MD3 既定の紫からこのアプリの緑へ。

三つ目のコンテナ色を使えるよう、`md_tertiary_container` / `md_on_tertiary_container` を明暗それぞれ追加し、
テーマにも宣言しました。

### 置き換え済みの旧 UI を削除

- **テキスト版ガイド**：`GuideActivity` / `GuideCatalog` / `GuideSteps`、4 レイアウト、`bg_guide_hint`、
  3 言語 62 件の `guide_*`、9 組の章配列。実画面ガイドは残します。
- **初回起動の「ガイドを見ますか」**：`UiPrefs.guideAsked` と `resetOobe` の消去ごと削除。
  同じ機能に入口が四つあり、一度飛ばすと見つからない状態でした。常設の入口は設定画面のカード一つに。
- **会話画面右上のガイドアイコン**：メニュー項目ごと削除し、ギア常駐に戻しました。

### 文言

ようこそ画面の「八つ」を九つに、3 ページ目を「前の端末から設定を移す」に、完了画面の
「右上のアイコン／文章版の目次」の二行を設定画面のカードの説明に、「Android 読み上げ」を
「システム読み上げ」に統一、会話画面の入力ヒント二つから性別の仮定を外しました。

## 7s-21. 0.40.1：初回セットアップは取り込みだけ、書き出しは設定画面に

三ページ目から「ファイルへ書き出す」「クリップボードへコピー」を外しました。このページは
「新しい端末で設定を復元する」ための場所で、まだ何も選んでいない段階で書き出すのは
行き先のない分岐でしかありません。書き出しは設定画面の「設定の取り込み / 書き出し」カードに
そのまま残っています（四つのボタンすべて）。あわせて書き出し専用のランチャーと書き込み経路も
削除し、使われないコードを残さないようにしました。

## 7s-20. 0.40.0：設定を持ち運べるように、初回セットアップは短く

この版は二つ：**設定を端末間で移せるものにしたこと**、そして**設定画面に隠れていた三項目を
初回セットアップに出したこと**です。

- **取り込み / 書き出し**：小さな `voicevox-settings.json` を書き出します（テキストとしてコピーも可）。
  中身は外観（テーマ、動的カラー）、三つの既定の声（話す / 歌う / 読み上げ）、読み上げのパラメータ
  （モーラ、ポーズ、前置無音、イントネーションと五つの波形スイッチ）、高速化、中国語の読み、自動更新、
  ローカル API のスイッチとポート。**ローカル API のトークンは書き出しません**——端末ごとの鍵であり、
  写すことは自分の家の鍵を渡すことだからです。
- **二つの媒体、二つの方向**：ファイルはシステムの選択画面（開く / 名前を付けて保存）、
  クリップボードはコピーと貼り付け。初回セットアップと設定画面の両方で、同じコーデックを使います。
- **取り込みは三ページ目**、規約の直後・すべての選択より前。成功すると九ページ目（完了）へ直行し、
  外観・声・読み上げ・高速化はすべて飛ばします——もう設定済みの人にもう一度聞く必要はありません。
  取り込まないときは「次へ」でこれまで通り進みます。
- **七ページ目「高速化と更新」**：合成の高速化（CPU / GPU）、中国語の読み（ZH→JA）、更新の自動確認。
  高速化を切り替えるとその場でエンジンを作り直し、状態行には実際のバックエンドを表示。
  GPU を求めたが非対応なら、理由を明記して CPU に戻します。
- **受け取る側の検査**：ファイルには `app` と `schema` が入り、他アプリの JSON や新しい schema は拒否。
  数値は範囲にクランプ、言語は白名单のみ、`NaN` のイントネーションはデコード時に弾きます
  （エンジンが空の音声を返してしまうため）。

検証：単体テスト 150 件 0 失敗（`SettingsTransferTest` 9 例、`OobeTest` に三ページ目と最終ページ直行の 2 例を追加）。

## 7s-19. 0.39.1：設定画面の二番目でガイドが固まらない

報告は具体的でした：「ガイドが設定画面の二番目のステップで固まる」。調べると ANR ではなく、
**見えないし押せない**状態でした。オーバーレイが画面全体を暗くしてすべての操作を飲み、
そのステップの対象「ローカル API サーバー」のスイッチは長い画面のはるか下にあります。

- **旧い配置は穴の上下しか試さない**：対象が表示範囲の外だと、どちらも画面外の座標になり、
  吹き出しとその上の「次へ」も一緒に画面外へ出ます。スクロールはできず（オーバーレイが飲む）、
  押すこともできません（ボタンが画面外）。これが「固まる」の正体でした。
- **対象が自分で表示範囲へ入る**：各ステップで `requestRectangleOnScreen` に渡し、いちばん近い
  スクロール容器が上下 96 dp の余白を残して持ってきます。すでに見えているステップは動かしません。
- **吹き出しは常に容器内**：「下 → 上 → 下端」の順に選び、最後に `0..容器の高さ - 吹き出しの高さ` へ収めます。
- **測れる形に切り出し**：配置と「スクロールが要るか」を `TourGeometry` に移し、
  今回の現場（対象 3200 dp、画面 2000 dp）と高さ 0 の初回フレームを含む 8 件の単体テストを付けました。

検証：単体テスト 139 件・失敗 0。両 ABI の release パッケージがビルド成功。実機では
初回セットアップ →「今すぐ案内して」→「次へ」を押し続けて設定画面へ進み、
二番目のステップが「ローカル API サーバー」までスクロールして吹き出しを出すか確認してください。

## 7s-18. 0.39.0：使い始める前に「読み上げの声」を整える

これまでの初回セットアップは「読み上げは誰の声か」しか聞いていませんでした。聞こえ方を決める三つは、
設定画面の一段下に隠れていました。今版はそれを独立したページにします。五ページ目「読み上げ」で、
声を選び、速さと休止を決め、抑揚を決めて、その場で一文を聴けます。

- **一ページに一つのこと**：声の選択、モーラ長（速さ）、句間の休止（息継ぎ）、韻律の強さ（抑揚）、
  そして「一文を試聴」。スライダーを動かしてもう一度押すと、ほかのアプリへ移らずに違いが分かります。
- **既定値はそのまま**：モーラ 120 ms、休止 180 ms、韻律 4.00（中立）。読み上げ設定ページと同じ
  `synth_settings` を共有するので、ここで変えた値はすぐほかの読み上げにも効き、逆も同じです。
- **迷ったらまず聴く**：声を選ばずに試聴すると先に選ぶよう伝えます。合成に失敗した場合は理由をこのページに出します。
- **システムエンジンのカードも移設**：いま選ばれているエンジンを示す行と、システム設定への入口を
  声のページからこちらへ移しました。今どのエンジンかは今も分かり、切り替えにも行けます。
- **細部は設定画面に残す**：先頭の無音と波形の切り替え五つは調整向けなので、初回には出さず、
  いちばん下の「さらに細かい音声パラメータ」から一段で開きます。
- **ページ数が変わりました**：六から七へ、上部バーは「1 / 7」。主ボタンは頁の表に従って進みます。

検証：単体テスト 131 件・失敗 0（「読み上げは声のページの直後」「全七ページ」の二つを追加）。
両 ABI の release パッケージがビルド成功、署名は従来と同じです。実機での確認は手元に端末がないため未実施です。

## 7s-17. 0.38.2：言語を上部バーへ

0.38.1 は言語のドロップダウンを歓迎ページ本文の末尾に置きましたが、そのページ自体が一画面を超えるため、
下へスクロールしないと存在しないのと同じでした。今版は初回セットアップの右上、「1 / 6」と同じ行に移します。

- **どのページでも使える**：言語は各ページの文言を決めるので、上部バーにあれば一ページ目まで戻らずに変えられます。
  切り替えるとその場でページ全体が入れ替わります。
- **四択メニュー**：システムに従う／簡体字中国語／日本語／English。文言は設定画面と同じで、
  現在の言語には印が付き、ボタンにも表示されます。
- **作り直しでも位置を保つ**：切り替えで Activity は作り直されますが、`oobeStep` と Intent extra で
  現在のページに戻ります。

## 7s-16. 0.38.1：言語を一ページ目へ

0.38.0 は言語を三ページ目に置きました。歓迎の文言の前で画面を作り直したくない、という理由です。
ただしそれは「望まない言語で三ページ読んでから、やっと選ぶ」ことでもありました。
今版は歓迎ページの下部へ移します。そこにある文言は歓迎の一文だけなので、切り替えた瞬間に反映されるのが正解です。

- **変えたのは位置だけ、既定値はそのまま**：ライト／ダークは今も「システムに従う」（`AppearancePrefs.MODE_AUTO`）、
  保存キーも触っていません。すでにダークを選んだ人が更新で自動に戻ることはありません。
- **作り直しで歓迎ページに戻らない**：言語の切り替えは AppCompat が Activity 全体を作り直しますが、
  `oobeStep` と Intent extra で一ページ目に戻ります。extra の書き戻しは 0.38.0 で入れたもので、
  無いと設定の「もう一度」から来た人が切り替えのたびに一ページ目へ弾かれます。
- **三ページ目は「外観」に改名**：ライト／ダークの三択とダイナミックカラーのスイッチだけ。

## 7s-15. 0.38.0：初回起動で言語・明暗・配色まで決められる

初回セットアップは五ページでしたが、三ページ目「言語と外観」を足しました。表示言語、ライト／ダーク、
ダイナミックカラーの三つで、選んだ瞬間に反映されます。設定画面にも同じスイッチを用意し、
言語の入口は「声と画面」のカードから新しい「外観と言語」のカードへ移しました。

- **言語を三ページ目に置いた理由**：言語を変えると画面全体が作り直されます（AppCompat の per-app locale）。
  規約のあと、声を選ぶ前なら、まだ入力も選択も残っていないので作り直しで失うものがありません。
  現在のページは `oobeStep` と Intent extra で覚えます。extra が無いと、設定の「もう一度」から
  入った人（extra = 0）は作り直しのたびに歓迎ページへ戻されてしまいます。
- **ダークは既定でシステムに従う**：`values-night/colors.xml` に `md_` の別セットを置きます。
  テーマもカードも drawable もこの名前を参照しているので、レイアウトを触らずに暗くなります。
  ステータスバーとナビゲーションバーの色は `?attr/colorSurface`、アイコンの明暗は
  `@bool/light_system_bars` に任せ、夜間は自動で反転します。
- **ダイナミックカラーは既定でオフ**：Material You は壁紙から一整套の配色を作るので、同梱の緑とは印象が変わります。
  望む方が自分で入れます。実装は `DynamicColors.applyToActivitiesIfAvailable` と、
  好みをその場で読む前提条件。切り替え後に `recreate()` 一回で反映され、プロセスの再起動は要りません。
  Android 12 未満ではスイッチを灰色にし、理由を書いています。
- **ピアノロールも配色に追従**：以前は `@color/md_*` を直接読み、同梱の緑しか取れませんでした。
  ダイナミックカラーは実行時にテーマを上書きするだけでリソースを変えないため、鍵盤と音符が緑のまま
  別の色系のカードと並ぶことになります。テーマ属性から取るようにして両方の経路が揃いました。

## 7s-14. 0.37.0：更新もアプリの中で、ダウンロード元は自分で選ぶ

これまで新しい版は GitHub と HiWear を人が見張るしかありませんでした。今回はそれをアプリの中へ移します。
設定に「アプリの更新」カードがあり、起動時には1日1回まで静かに確認します（オフにできます）。
新しい版が出ると、どこから取るかをアプリが決めません。ダイアログは二つのボタンを出し、
GitHub が「推奨」付きの主ボタン、HiWear が副ボタンです。

- **GitHub を先に勧める理由**：GitHub Releases はリリース元で、説明が完全で、両 ABI の資産名も固定です
  （`VoicevoxAndroid-<版>-<abi>-release.apk`）。そのため資産 URL を直接組み立てられます。HiWear は中国本土では
  速いもののサーバーの余力が限られており、負荷を分けることに意味があります。
- **GitHub は REST ではなく atom**：REST は未認証の IP ごとに制限され（1時間60回）、家庭の回線や共有出口では
  すぐに使い切ります。`releases.atom` には制限がなく、更新説明も含まれます。HiWear は公開の `getResourceDetail`
  を使い、ゲストでも読めます。
- **高い方の版を採用**：二つの出所の版はずれることがあります（GitHub が先に出し、HiWear が審査中など）。
  統合時は版の高い方を採り、同じ版のダウンロード先だけを結びます。もう片方に同じ版が無ければボタンは一つだけです。
- **ダウンロードとインストール**：アプリ内で `Android/data/<パッケージ>/files/updates` へ落とし、進捗率と
  「あとで」（中止）を出します。終わったら `FileProvider` でシステムのインストーラーへ渡します。
  「不明なアプリのインストール」が未許可なら先にシステム設定を開き、許可後に再試行すれば通ります。
- **自動確認は1日1回だけ**：`UiPrefs.lastUpdateCheck` に前回の時刻を記録し、成功も失敗も書きます。
  すぐ再試行すると、遮断や制限のかかった相手をさらに悪くするだけです。

## 7s-13. 0.36.0：日本語音源で中国語を読む

中国語はこのアプリで最も扱いにくい部分でした。テキストは Open JTalk（日本語の規則）へ渡り、漢字は日本語の漢字音で
読まれるため、「中国」は「ちゅうごく」になって普通話はまったく聞き出せません。今回の版は中国語を先に片仮名へ変換し、
日本語音源が普通話の音声区間をそのまま発音できるようにしました。

```
今天天气不错 → ヂンティェンティェンチブツォ
月亮代表我的心 → ユエリャンダイビャオウォドシン
银行行长很重要 → インハンハンヂャンヘンヂョンヤオ
```

- **音節表であり、一文字ずつのローマ字ではありません。** 普通話の音節は有限の集合（四百余り）で、各音節が
  片仮名の文字列に対応します：`zhong` → `ヂョン`、`xue` → `シュエ`、`ci` → `ツィ`。この表は cn2kana 0.1.1 からの移植で、
  短母音のみ、`-n/-ng` はともに `ン`、`e` は `オ` 段という方針です。日本語の借用語らしさより、聞き取れることを優先しています。
- **読みは同梱の辞書から。** pypinyin 0.55.0 の単字表（2.6 万字）と絞り込んだ熟語表（3.3 千語の多音字を含む語）を
  `assets/zh/*.tsv` に置き、最初の合成時にバックグラウンドで一度だけ解析します。
- **最長一致を優先**：最大四字の熟語を先に試し、一致しなければ単字へ戻ります。そのため「銀行」は `インハン` と読みます。
- **三経路を一つの入口に**：会話カード、単文合成、Android TTS は合成直前に `ZhJa.engine()` を通します。歌唱は
  `SongScore.toEngineScore()` で歌詞を変換し、歌詞入力欄も漢字だけの歌詞を受け付けます。
- **仮名があれば日本語。** 仮名を含む文はそのまま通すので、日本語の歌に影響はありません。英字と数字はそのまま、
  中国語の句読点は日本語の句読点になります。
- **設定のスイッチ**：「中国語の読み（ZH→JA）」の新しいカードは既定でオン、切り替えは即時反映です。

## 7s-12. 0.35.0：初回起動の五ページ

以前は新規インストールでも会話ページに着地し、空の入力欄と声のドロップダウンだけが置かれていました。
今回は**初回セットアップ**を足し、しかも初回だけ出します。

```
ようこそ → 規約（最後までスクロールで同意可）→ 既定の声 → ガイドの確認 → 完了 → ホーム
```

- **規約のゲートは「最後まで」で、「どれだけ動かしたか」ではありません**。`canScrollVertically(1)` は
  ウィンドウ自身が「下へまだ動くか」を答えたもので、まさに必要な判定です。割合で見ると小さい画面や
  大きい文字で早く通ってしまいます。同意しない場合は終了のみ。
- **三つの既定は独立**: 話す `UiPrefs.styleId`、歌う 新規 `UiPrefs.singStyleId`、Android 読み上げ
  `TtsPrefs.styleId`。歌唱は以前「教師以外の最初の一人」で、声庫を複数入れると事実上ランダムでした。
  同じページにシステム読み上げの現在値も出し、設定への入口も用意します——優先エンジンにする操作は
  ユーザーがそこで行うしかありません。
- **ガイドの確認は、あの一本道の入口のひとつ**: 「いま見せてほしい」で 18 ステップを歩き、終わると 5 ページ目へ。
  途中でスキップしても 5 ページ目へ戻り、設定画面に取り残されません。選ばない場合は `guide_asked` を書き、
  あとでホームのボタンから開けます。
- **既存ユーザーは邪魔しない**: `oobe_done` が無いとき `style_id` があれば、アップデートしてきた端末は
  すでに使っているので通します。新規だけがどちらも無く、五ページを見ます。
- **設定からやり直せる**: 消えるのは「初回セットアップ完了」の印だけ。言語、加速、API ポート、声庫、
  プロジェクトはそのままです。

## ## 7s-11. 0.34.0：6 つの画面を 1 本の道で、入口はホームに 1 つ

0.33.x で歩けるのは会話と歌唱だけでした。画面が増えるほど、各画面にボタンを置くと「入口だらけ」に戻ります。
今回は固定の道にします。

```
会話 → 声庫 → 歌唱 → 単文合成 → システム読み出し → 設定と API
```

- **各段が自分で締める**：最後のステップは「次は：...」で、押すと移動し、次のページが `onCreate` の
  最後で幕をかけ直します。6 段を終えると会話ページへ戻り、ガイド用の Activity をスタックから片付けます
  (`CLEAR_TOP | SINGLE_TOP`)。空のページが連なることはありません。
- **入口は絞るが、必要なものは残す**：会話ページのツールバーに常駐アイコン(オーバーフロー項目ではない)。
  初回の確認は残り、始めると全ルート。設定ページのカードも残り、文字版の目次へ。3 つとも同じ内容へ、
  深さだけが違います。
- **吹き出しは Material 3**：`MaterialCardView`(Elevated)とテキスト/フィルドボタン、文字は
  `colorOnSurface` / `colorOnSurfaceVariant`、リングはテーマの `colorPrimary`、幕は 70% の黒。
  固定の暗いカードは明るいテーマで別 UI に見えましたが、今はテーマに従います。初回の確認は
  `MaterialAlertDialogBuilder` に。
- **スキップはこの道だけ止める**：右上の「ガイドをやめる」は次へ連れて行かず、幕を外してその場に留まります。

## 7s-10. 0.33.0：実画面に幕をかけて、その場で押させる

前の版はガイドをステップに分けましたが、まだガイド画面のカードでした。どこを押すか読んで、戻って自分で探す。
今回はページを開きません。**ガイド層が実際の画面の上に乗り**、全体を暗くして、押す場所だけを残します。

- **穴とコントロールは同じ座標系**。どちらも `android.R.id.content` の中で
  `offsetDescendantRectToMyCoords` で測り、画面座標は使いません。ステータスバーやノッチ、キーボードの
  有無でずれません。穴は 400 ms ごとに測り直し、キーボードでレイアウトが上がると追従します。
- **タップは実コントロールへ転送**します。`performClick()` ではありません。DOWN/UP を送ると、
  ドロップダウンは本当に開き、ボタンは自分のアニメーションを再生します。試用と実演の違いです。
  実演はいつも実際より上手く見えます。
- **別の場所を押しても進みません**。ハイライトの外のタップは飲み込み、途中で別の操作をして
  画面状態を壊さないようにします。外したら同じ穴のまま、急かしません。
- **最後のステップは説明だけでもよい**。右上のメニューは PopupMenu を開き、幕を押し出してしまうので
  `SHOW` ステップです。ハイライトは「ここにある」だけを示し、吹き出しのボタンで進みます。
- 会話 4 ステップ、歌唱 4 ステップで最小の一巡ができます。他のページは文字版の早見表があり、
  各章のボタンは「その画面を開いて実画面ガイドを開始」に変わりました。

## 7s-9. 0.32.1：「読む」から「一緒にやる」へ

0.32.0 のガイドは 9 本の短文でした。機能の説明はありますが、読んだあと自分でボタンを探す必要がありました。
今回は動作の連続に変えます。各章をステップに分け、画面には常に今の 1 ステップだけ、指示 1 つと
「できたらこうなる」1 つを出します。

- **1 ステップ 1 カード**: まず「今これを押す」(二人称の命令形)、次に「できたらこれが見える」。
  後半は確認できる判定です。ドロップダウンが開く、進捗バーが終わる、最初の音が聞こえる。
  押しただけで合っているか分からない状態をなくします。
- **完了ステップはチェック行に**: 現在のカードの上に残るので、下へスクロールしても何番目かを見失いません。
  「次へ」を押したことが状態そのもので、他に記録は不要。回転時は章ではなくステップが復元されます。
- **最後のステップは締め**: ボタンが「この章は完了」になり、「おつかれさま」+ 実画面への移動ボタン +
  「この章をもう一度見る」。出て入り直す必要はありません。
- **1 項目を二分割**: 三言語の `string-array`、各項目を `§` で動作とヒントに分けます。配列 2 本にすると
  長さがずれた瞬間に第 2 ステップのヒントが第 3 ステップの動作に付き、翻訳レビューでも気づけません。
  1 項目なら欠けた半分はそのステップだけに影響します。解析は `GuideSteps`(純 JVM、9 テスト)。
- **空の章で落ちない**: `clamp(step, total)` は `total = 0` で 0、`percent` も 0、Activity は
  「まだステップがない」に落ちます。配列を入れ忘れた章は中身の欠落であって、クラッシュではありません。

## 7s-8. 0.32.0：初回起動で「どこを押すか」が分かる

0.31.0 の時点でこのアプリには 9 つの領域があります。トーク、1 文合成、歌唱、音声モデル、システム読み上げ、
ローカル API、3 つのプロジェクト形式、言語、ログ。毎日使う人にはメニューは指の記憶ですが、初めて入れた人には
8 つのオーバーフロー項目が壁です。「どれを先に」は「どう押すか」より難しい。そこでアプリ内ガイドを入れました。

- **目次と本文を同じ画面に**:ガイドは触りながら読むものです。本文を別 Activity にすると、第 5 章で戻ったとき
  目次ではなくランチャーに落ちてしまいます。`GuideActivity` は 1 つの `ScrollView` で両モードを回し、
  戻るキーはガイド全体を抜けます。
- **どの章からでも始められる**:目次の 9 行はすべてタップできます。「前へ/次へ」は章の並びの中だけを動き、
  最後は「完了」。第 3 章だけ見たい人が 9 章まで付き合わされる必要はありません。
- **各章の最後に移動ボタン**:音声モデルの章は「音声モデル管理を開く」、システム読み上げはその設定画面へ。
  読めないことは少なく、読んだあと目的の画面に辿り着けないことが多いからです。
- **初回だけ聞く**:`ChatActivity` はエンジン起動後に一度だけ聞きます。即座ではなく `post` で遅らせるのは、
  最初のフレームに半画面のダイアログを重ねると、ただ重く感じるだけだからです。スキップもフラグを書きます。
  一度聞いたなら一度だけ、チュートリアルを飛ばすのは文書を要らないという意味ではありません。
- **「聞いた」と「読んだ」は別**:`UiPrefs.guideAsked` はダイアログが出たかだけを記録します。ガイドに
  「既読」は無く、トークのメニューと設定のカードからいつでも開けます。
- **文言は `string-array`**:章ごとに 1 配列、`# ` で始まる項目は小見出し。章を足すときはリソースと
  `GuideCatalog.chapters` の 2 か所だけで、三言語も揃います(欠けるとビルドが止まります)。
- **番号は必ずクランプ**:`GuideCatalog.clamp` が外部の番号を `0..8` に収めるので、回転時に復元された古い番号や、
  後から通知・ショートカットで渡される値でも範囲外になりません。

## 7s-7. 0.31.0：自分の音声モデルを取り込む

0.30.x までは音声モデルの入り口が2つしかありませんでした：同梱の `0.vvm` と、GitHub 公式リポジトリからの
ダウンロードです。自分で学習した `.vvm` は逆に入りませんでした——`filesDir/voicevox/models/` は
アプリ専用領域で、root のないスマホからは誰も書き込めません。今回その穴を塞ぎます：
ファイルを選ぶ → コピーする → すぐ使える。

- **メニュー項目ひとつ**：音声モデル画面の右上「音声モデルを取り込む…」でシステムのファイル選択が開きます。
  `.vvm` に公認 MIME は無いので `*/*` で開放し、本当の関門はコピー後の検証です——MIME 判定より確実で、
  「ファイルが灰色で選べない」ことも起きません。
- **ダウンロードと同じ安全境界**：`.part` に書いてから改名（コピー途中で殺されても半端なファイルが
  音声モデルとして残らない）、確定前に CORE の `VoiceModelFile` で本当に解析（適当な zip や画像は
  ここで失敗し、次回起動でキャラクター表を壊さない）、model id で重複排除（`loadedModels` は
  ファイル名しか見ないので、同じモデルを別名で入れるのを止められません）。
- **名前は先に正規化**：provider の `DISPLAY_NAME` は何でもあり得ます——パス全体
  （`primary:Download/x.vvm`）、拡張子なし（`document`）、不正な文字。末尾セグメントを取り、
  文字を整え、`.vvm` を補い、本体は64文字まで、拡張子は必ず残します。
- **同梱パックと同名は拒否**：`0.vvm` を上書きすると読み込み済みの model id が同梱の `s0.vvm` と
  衝突し、カタログもあなたのファイルを「公式パック導入済み」と表示してしまいます。
- **ファイルマネージャからも開ける**：`.vvm` 用に VIEW フィルタを別に一組（MIME あり/なし）。
  ファイルをタップ → 本アプリで開く → 音声モデル画面に落ちてそのまま取り込み。ルータは拡張子と
  zip マジック（`PK\x03\x04`）だけを見て、プロジェクトのテキスト判定には混ざりません。
- **「マイ音声モデル」セクション**：公式カタログ外の `.vvm`（ここで取り込んだもの、GitHub 画面から
  入れたもの）を件数付きの別グループにまとめ、個別削除でき、容量も合計に入ります。
- **ホットスワップ不可**：CORE は `loadVoiceModel` だけで、単体モデルを外す手段がありません。
  同じキャラクターの新版に替えるには古い方を消して再起動——この制限は失敗メッセージに明記し、
  同じファイルを延々と再試行させません。

## 7s-6. 0.30.0：Android にファイル関連付けを渡す(ファイルマネージャで開ける)

0.29.0 で「どの形式か」は解決しましたが、入口はアプリ自身の選択器だけでした。ファイルマネージャで
`.vvproj` をタップしても、システムはこのアプリが開けることを知らない——「他のアプリで開く」に出ません。
この版でその能力をシステムに登録します。

- **透明なルーター 1 枚**：`OpenWithActivity`(`Theme.VoicevoxPort.OpenWith`、レイアウトなし、`noHistory`、
  `excludeFromRecents`)。`.vvproj` / `.vvmproj` / `.ustx` / `.ust` を登録。ランチャーのアイコンは 1 つのまま、
  共有パネルにも項目は増えません。
- **フィルターが 2 つある理由**：`content://` と `file://` の各スキーム、さらに **mimeType あり／なしを 1 つずつ**。
  provider が型を報告しないことがあり、Intent の `type` が null のときは mimeType を宣言しないフィルターしか
  一致しません。`*/*` のほうは、拡張子から `application/octet-stream` を渡してくるファイルマネージャを拾います。
- **`<data android:host="*"/>` は飾りではない**：`pathPattern` は authority と一緒にしか照合に参加しません。
  host が無いと scheme だけが効いて、パス規則は書いただけの文字列になります。`host="*"` は「任意のホスト」に
  解析され、`file://`(host 空)も `content://media/...` も一致します。
- **拡張子ではなく中身**：`.vvproj` は 1 つの拡張子にトークと歌唱の 2 種類が入るので、拡張子では「歌唱」と
  しか推測できず、トーク工程を開いた人は空のロールを見ることになります。ルーターは先頭(上限 16 MB)を読んで
  `ProjectBinder.detect` に渡し、トークはトーク画面、歌唱(`.ustx` / `.ust` / `.vvmproj` を含む)は歌唱画面へ。
  中身が読めないときだけ拡張子に戻します。
- **先走らない**：ルーターは種類を決めるだけで解析しません。解析は行き先の画面がエンジン／シンガー一覧の
  準備後に実施します(0.29.0 の `EXTRA_IMPORT_URI`)。1 秒早いと styleId が既定音声に落ち、歌唱トラックは
  シンガー不在で書き出しが無音になります。
- **`ACTION_SEND` は登録しない**：SEND の data は空(URI は `EXTRA_STREAM`)で、`pathPattern` は scheme が
  無いと効かないため、書いても共有パネルの全項目に並ぶだけです。ルーターは SEND も処理できます。
- **あわせて**：サフィックス表を `ProjectBinder.EXTENSIONS` / `isSupportedName()` / `guessByName()` として公開し、
  マニフェストの `pathPattern` と同じ一覧を共有(片方だけ直して食い違わないように)。

## 7s-5. 0.29.0：三つの形式を結びつける（入口は一つ、`.vvproj` はトーク／歌唱を自分で判定）

0.28.0 の後、プロジェクト形式は三つあるのに入口は三つのメニューと三つのインポート関数で、自分がどれを持って
いるかを先に知る必要がありました。`.vvproj` はさらに面倒で、VOICEVOX エディタは**同じ拡張子で二種類の
プロジェクト**を入れ、違いは最上位の `talk` か `song` だけ。画面を間違えれば必ず失敗します。今回その判断を
コードに移しました。

- **判断は中身だけ**：`ProjectBinder.detect` は BOM と空白を落としてから JSON かを見ます。
  `format == voicevox-mobile-project` は自前形式、`ustxVersion:` で始まれば USTX（**YAML であって JSON
  ではありません**）、`[#VERSION]` があれば UST、残りは `talk` / `song` の中身の量で判定。
  拡張子は判別できない時の保険だけです（拡張子は自由に変えられるので）。
- **トークか歌唱かは中身の量で**：`talk.audioItems` の読めるテキスト（空白は数えない、`VvProj.parse` の
  スキップ規則と同じ）と `song.tracks` の音符数を比べ、中身がある側を採用。両方にあれば多い側を採り、
  「両方あり（talk N 件 / song M 音）」と結果に明記します。隠しません。
- **間違えても壊れない**：歌唱画面がトーク工程を受け取ったら URI を `ChatActivity` へ、トーク画面が歌唱工程を
  受け取ったら `SongActivity` へ、どちらも `EXTRA_IMPORT_URI` で渡します。受け取った側は
  **歌手／声庫リストが揃ってから読み込みます**——一秒早いと全トラックに歌手がおらず、書き出すと無音になります。
- **`.vvmproj` が外側のファイルを覚える**：`links` に `.ustx` / `.vvproj` の書き出し先（名前と URI）を記録し、
  書き出し成功時に永続的な書き込み権限を取得。メニューに「xxx.ustx に同期」が出て、そのまま書き戻せます。
  書けない場合（削除・権限切れ）はバインドを消して選び直しを促し、成功したふりはしません。
- **旧形式はバイト単位で不変**：バインドは `.vvmproj` の中だけ。`.ustx` / `.vvproj` へ書き出す内容は
  0.28.0 と完全に同じです。

## 7s-4. 0.28.0：独自形式 `.vvmproj`（ビブラートと音量の置き場所）

`.ustx` と `.vvproj` は他者の形式で、このアプリが編集できる表情を入れられません。USTX の vibrato は
OpenUtau の意味論、VVPROJ には音量カーブすら無く、どちらにも「点ごとの音量倍率」はありません。
だからビブラートと強弱を詰めて書き出すと平板な直音になり、残る写しは自動保存の下書きだけ——
マシンを変えれば消えます。今回、三つ目の形式を追加し、**既存の二形式は今まで通り読み書きできます**。

- **中身**：git に入り手で直せる JSON テキスト（`format: "voicevox-mobile-project"`, `version: 1`）。
  音符はオブジェクトで、`vibrato` は実際に揺れる時だけ書きます。カーブ点は
  `{"position":0,"semitone":-0.5}` / `{"position":0,"gain":1.35}`、音声トラックはファイル名・長さ・
  ピーク・パスのみで**音声本体は埋め込みません**（数百 KB が数十 MB になり diff も効かなくなります）。
- **どこで**：歌唱画面のメニュー「プロジェクトを開く／保存」。読み込み後のステータス行に
  「N トラック・N 音符・ビブラート N・音量 N 点」を出すので、表情が付いてきたか分かります。
  延音 `+` はファイルにそのまま保存し、保存時に予め併合はしません（併合は描画時）。
- **互換**：読み込みは常に「未知のフィールドは無視、欠けたフィールドは既定値」。音声キャッシュが消えた
  ／別マシン由来なら、その音声トラックだけ飛ばして数え、歌唱トラックは開きます。長さ 0 の音符は
  読み込み時に捨てます（エンジンが歌わず、残すと描画が壊れます）。
- **書き出し時の警告**：`.ustx` / `.vvproj` に保存するとき、ビブラートや音量があれば
  「この二形式には保存できないので `.vvmproj` も保存してください」と先に伝えます。
- **シリアライザは一つ**：下書きとプロジェクトファイルは `ProjectFile` を共有します。0.26 では
  下書きだけビブラートを保存し、フィールドが静かにずれていきました。

## 7s-3. 0.27.0：「＋」延音（OpenUtau と同じ）

UST/USTX では、伸ばしたい音を「歌詞 `+` の音符」として書きます。歌い直さず、直前の音を伸ばすだけで、
OpenUtau のピアノロールでも薄いブロックに `+` として表示されます。

- `SongScore.effectiveNotes()` が延音を前音へマージし、区間分割・ウィンドウ分割・書き出し・エンジン譜面は
  すべてそのビューを読みます。マージは**ウィンドウを切る前**でなければいけません（延音と前音は一つの音で、
  間に境界が入ると音節を歌い直してしまう）。
- 延音自身の音高は無視（合成に参加しない）、複数の `+` は同じ音へ順に接続、長さは足し算ではなく終点の差で計算。
- 前に音がない `+` は歌える「ー」に退避。マージ後の 1 音は 30 秒でクランプ（`frameSynthesis` は O(n²) で、
  誤って数分に伸ばすとネイティブ層が abort）。
- メニュー「延音（＋）」で選択音符を延音に（前音の末尾へ吸着、音高追従、自身のビブラート解除）。延音が選択に
  含まれるときは同じ項目が「延音を解除」になり「ー」へ書き戻します。
- 延音は**伸ばしている音の行**に、灰色＋破線＋`＋` で描きます（別の音高へ動かしても行が戻るので誤解しない）。

## 7s-2. 0.27.0：書き出しの作り直し（途中で落ちる問題の修正と MP3 対応）

「書き出しが途中で落ちる」はメモリ不足ではなく、区間分割の計算違いでした。

- `SongScore.chunks()` は 1 区間のフレームを**音符の長さの合計だけ**で見積もり、休符を数えていませんでした。
  前奏・間奏・ブレスのある曲では「音符は少ないのに譜面は数分」の区間が生まれ、休符を埋めると数万フレームを
  要求します。`frameSynthesis` の attention は O(n²) で、ネイティブ層が確保できず abort。Java に例外は届かず
  クラッシュログも残りません。再生が無事なのは `SongProject.windows()` が実時間で切り、2048 フレームを
  超えないからです。
- 予算は区間の**実スパン**に変更。長い休符は純無音の区間に分かれ、`render()` はエンジンを呼ばず 16bit の
  ゼロを書きます。無音区間は絶対 tick で揃えるので、区間ごとの丸めで曲が短くなることもありません。
- 新しい `SongExporter`：512 フレーム（約 5.5 秒）ごとに レンダリング → `mixTo` → sink。ピークメモリは
  4096 サンプル、トラックごとの一時 WAV は廃止。失敗した区間は無音で埋めて数え、書き出し自体は中止可能。
- MP3 は jump3r（LAME 3.98.4 の純 Java 移植）上の `Mp3Writer`。24 kHz / ステレオ / 128 kbps CBR。
  jump3r の `lowlevel.LameEncoder` は `javax.sound.sampled` を要求し Android にはないため、低レベルな
  `mp3.Lame` API を使い、全モジュールを `setModules` で接続しています。
- `diag/export.log` に 1 区間 1 行を記録し、共有されるクラッシュレポートに添付します。ネイティブ abort では
  プロセス内ログも消えるためです。

## 7s. 0.26.0：編集の手触りを埋める（取り消し / 複数選択 / スナップ / 強弱 / ビブラート / ループ）

新しい合成機能ではなく、スマホで一曲を調声するときに実際に詰まる部分を埋めた版です。

- **取り消し / やり直し**：`SongActivity` に 2 本のスナップショットスタック（`TrackSnapshot` = 音符 + ピッチカーブ + 音量カーブ）、上限 60。要点は「1 ジェスチャ = 1 ステップ」で、`PianoRollView` がドラッグやカーブ描画の開始時に `onEditBegin()` を呼び、指を離した `onScoreChanged` で初めて積みます。ダイアログ経由の変更（歌詞・分割・移調・ビブラート）は `pushUndo()` を直接呼びます。
- **複数選択**：`selected` を `LinkedHashSet` に変更。選択済みの音符をタップするとグループ維持、矩形選択は tick 区間の重なり × 音高行で判定、グループドラッグは増分を共有しつつグループの min/max で制限するので、音域の端に当たっても相対リズムが崩れません。
- **スナップ**：`snapDiv`（8/16/4/0）を `UiPrefs` に保存。新規音符・ドラッグ（主音符の頭で吸着）・長さ変更がすべて量子化され、0 で tick 単位の自由編集になります。
- **音量カーブ**：`SongScore.volumeEdit` を `SongRenderer.applyVolume()` で `FrameAudioQuery.volume` にそのまま乗算。エンジン側の変更は不要です。
- **ビブラート**：音符ごとの深さ・速さ・遅延を、正弦 × 頭のフェードイン × 末尾 12% の戻しとして f0 の半音オフセットに加算。ユーザーが描いたカーブを汚しません。
- **フレーム単位のサンプリング**：以前の `applyPitch` は毎フレーム `semitoneAt()` を呼び、そのたびにカーブ全体をソートしていました。現在は 1 回だけソートしてポインタを進める `sampleCurve()` 方式で O(フレーム数 + 点数) です。
- **ループ再生**：`windows(maxFrames, from, until)` と `renderSegments(endTick=...)` を追加。最後のセグメントが終わったら `readySegments[0]` を `MediaPlayer` に戻すため、再合成せずにループできます。
- **描画波形**：`SongRenderer.peaks()` が 16bit PCM をバケットごとのピークに落とし、描画スレッドで計算して巻物の下に半透明の帯として表示します（＝どこまで合成済みか）。

既知の割り切り：ビブラートと音量はまだ `.ustx` / `.vvproj` には書き出しません（両形式での表現が異なるため）。下書き `SongDraft` には保存され、古い下書きは「ビブラートなし / 1.0 倍」として読み込みます。

## 8. 検証状況（正直な説明）

実施済み：

1. **呼び出し経路は JVM 上で実際に動作**——`tools/SmokeTest.java` がアプリとまったく同じ順序
   (ORT→OpenJtalk→Synthesizer→loadVoiceModel→createAudioQuery→speed/pitch/intonation→synthesis) で x86_64 Linux 上で
   3.68 秒 / 24 kHz モノラルの WAV を合成。RMS 1930、ピーク 14071 で無音ではありません。所要 2.7 秒（モデル読み込み込み）。
2. **話速 / 音高マッピングの実測**：`speedScale` 1.0/1.5/0.6 → 1.81s/1.21s/3.02s；`pitchScale` ±0.5 → 基本周波数で約
   1.37 倍 / 0.71 倍。
3. **APK のビルドが通る**。`aapt2 badging` で minSdk 26 / targetSdk 34 / パッケージ `com.styisme.voicevoxport` を確認、
   4 つの `.so` が ABI ごとに正しく配置。
4. **多言語設定が実際にパッケージ内にある**：`aapt2 dump xmltree --file res/xml/locales_config.xml` が `en`/`zh-CN`/`ja`
   を列挙；`<application>` に `android:localeConfig`；`AppLocalesMetadataHolderService` がマニフェストにあり
   `enabled=false`、`autoStoreLocales` meta-data も存在；`badging` が `application-label-ja` / `-zh-CN` を読める。
5. **（0.4.0 の履歴）外部 API プロトコルを UtauTTS の実サーバで確認**：その `LocalApiServer.java` をそのままデスクトップ
   JVM へ移し（`AppLog` のみスタブ化）+ エコー Backend を 8765 で起動：
   - `X-UtauTTS-Token` 付きの `GET /v1/health` → `{"ok":true,...}`；トークン無し → 401
   - `GET /v1/info` が `plans` / `voicebanks` / `defaults.mora_duration_ms` を返す
   - `POST /v1/synthesize` にこのクライアントが実際に組み立てる JSON（`text`/`language`/`phonemizer`/`voicebank_id`/
     `mora_duration_ms`/`pitch_offset_cent`/`intonation_strength`）→ 200 `audio/wav`、さらに `X-UtauTTS-Duration-Ms`、
     `-Units`、`-Reading`、`-Elapsed-Ms` の 4 つの統計ヘッダ付き。サーバが返したリクエストボディはクライアントの送信内容と
     一字一句一致。
6. **0.5.0 のアイコンとフォアグラウンドサービスがパッケージ内にある**：`badging` の `application-icon-*` はすべて
   `mipmap-anydpi-v26/ic_launcher.xml` を指し、`dump xmltree` で `EngineApiService` が `foregroundServiceType=dataSync` で
   存在、`INTERNET` / `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_DATA_SYNC` / `POST_NOTIFICATIONS` の 4 権限がすべてあり、
   `dexdump` に `LocalApiServer` / `EngineApiService` / `SentenceSplitter` / `WavMux` / `ApiPrefs` が見える。
7. **TTS サービスが実際にパッケージ内にある**：`aapt2 dump xmltree` で `.TtsService` が `BIND_TTS_SERVICE` +
   `TTS_SERVICE` action + `DEFAULT` category + `tts_engine` meta-data を持つことを確認；`dexdump` で `TtsService` /
   `VoicevoxRuntime` / `LogStore` が dex 内にあることを確認。

### 0.6.0 で直した実際の問題：「1 エンジン登録済み、音源 0 個」

スクリーンショットの UtauTTS の「外部音源エンジン」は `Voicevox · 127.0.0.1:8765 · 音源 0 個` でした。これは接続失敗
（その場合は `エンジンに接続できません：...` と出ます）ではなく、**接続はできて空のリストを受け取った**状態です。

原因：`/v1/voicebanks` がエンジン取得に `VoicevoxRuntime.peek()` しか使っていませんでした。`peek()` は singleton を読むだけで
ロードを起こさず、`EngineApiService` のウォームアップは別スレッドで行われます（160 MB のモデルを書き出し + ONNX セッション構築で
十数秒はかかります）。その間 `peek()` は必ず `null` なので、コードは素直に `{"voicebanks":[],"count":0}` を返し、相手には
音源 0 個に見えていました。

修正（`LocalApiServer.kt`）：

- `readyEngine(app)` を追加：`peek()` が空なら**その場で** `VoicevoxRuntime.get(app)` を呼びます。`get()` はロックを持つので、
  ウォームアップスレッドが読み込み中ならそれが終わるのを待って同じインスタンスを受け取り、モデルを二重に読み込みません。読み込みに
  失敗した場合はログを残して空を返し、相手には偽の成功ではなく 503 を返します。
- `/v1/voicebanks`、`/v1/info`、`/v1/synthesize` の 3 箇所をすべて `readyEngine` 経由に変更。
- 各リクエストで `GET /v1/voicebanks -> 200 1234B` のような 1 行をログに残すので、アプリ内のログ領域で「相手が本当に
  リクエストしたか、どのステータスを受け取ったか」が直接分かります。

0.6.0 をインストールしたら、UtauTTS で「音源を更新」を 1 回押せば済みます（旧版で登録した項目が一覧を取り直します）。

8. **0.7.0 のカード会話ページと vvproj がパッケージ内にある**：`aapt2 dump badging` の `launchable-activity` は
   `ChatActivity` のまま、versionName 0.7.0；`dexdump` に `ChatActivity` / `VvProj` / `UiPrefs` の 3 クラスが見える；
   3 言語の `strings.xml` に `card_*` / `vvproj_*` の項目がすべて存在（1 つ欠けると `MissingTranslation` 以外の
   リソースエラーでビルドが落ちますが、実際のビルドは通っています）。
9. **`.vvproj` の構造を公式ドキュメントと照合**：`appVersion` / `talk.audioKeys` / `talk.audioItems` / `voice.styleId` /
   `query.accentPhrases[].moras[].{text,consonant,consonantLength,vowel,vowelLength,pitch}` / `pauseMora` /
   `isInterrogative` はすべて VOICEVOX エディタが書き出す形式と一致（.vvproj 形式の解説記事と VOICEVOX ソース内の
   AudioQuery 定義を参照）。**実際の VOICEVOX デスクトップ版で書き出しファイルを開いたことはありません**——この工程は
   そちらで確認してください。

未実施：**実機 / エミュレータでの実行はしていません**（この環境に Android 端末も KVM もありません）。したがって「JNI が ART 上で
nativeLibraryDir の .so を dlopen する」工程は推論であり実測ではありません。0.5.0 のループバック HTTP サーバも
**コードレベルで相手の解析規則に照らしてフィールドを確認しただけで、プロセスとして起動していません**（Kotlin のサービスは
Android Context に依存し、デスクトップ JVM では動きません）。アプリと実機 UtauTTS の結合テストも未実施です。実際に結合する
なら、まず UtauTTS 側の平文 HTTP 制限（第 7 章）を解消してください。そうしないと `http://127.0.0.1` のどのエンジンにも
繋がりません。多言語の**言語切替自体も端末で押していません**——per-app locale は純粋な AppCompat の挙動でリスクは低いものの、
`PopupMenu` で Activity が再生成された後にドロップダウンの状態がリセットされる点は実機でしか確認できません。起動が
「エンジンを読み込み中…」で止まる場合は、まずログの `dlopen by path:` 行のパスが正しいか見てください。アプリ側は絶対パス優先、
soname フォールバックの 2 段構えを実装済みです。

### 0.8.0 の切り分け手段（「音源 0 個」の回）

サーバはもう空のリストを返しません（3 エンドポイントすべて `readyEngine()` 経由）。残る可能性は相手側です。そこで 2 つ追加しました：

- **接続カウント**：`LocalApiServer.connectionCount`、`accept` ごとに +1 し、ログに `conn #n from <ip>`；
  設定ページの状態行の 4 番目のパラメータが累積接続数を表示します。
- **自己診断ボタン**：「自己診断を実行」が HTTP クライアントで自分自身の `/v1/health` と `/v1/voicebanks` を叩き、
  HTTP コード / 音源数 / 所要時間を表示して、「サーバが壊れている」と「相手が接続していない」を完全に分離します。
  （そのため `network_security_config` を再度有効化しました：`127.0.0.1` / `localhost` の平文のみ許可、他は禁止のまま。）

判定表——相手側で「音源を更新」を 1 回押したとき：

| 接続数 | 意味 | 次の一手 |
| --- | --- | --- |
| +1 だが一覧は空 | 相手は問い合わせたが解析できていない | フィールド（`id` が純粋な数値文字列か）、両側のログを確認 |
| 変化なし | 相手がリクエストを送っていない（多くは以前の空結果をキャッシュ） | 相手側の仕様に従って修正：空リストをキャッシュしない |

相手側（UtauTTS）の問題は、あちらのリポジトリの記録に別途まとめています。

## 9. 別の音源を追加する

`.vvm` は自己完結しています（1 ファイルに複数キャラを含むことがあります）。[voicevox_vvm releases](https://github.com/VOICEVOX/voicevox_vvm/releases)
から `N.vvm` を取得してください：

- `app/src/main/assets/models/` に入れて再ビルド；または
- `adb push 3.vvm /sdcard/Android/data/com.styisme.voicevoxport/files/voicevox/models/` の後でアプリを再起動。

コードは `models/` 配下のすべての `.vvm` を読み込み、ドロップダウンに全スタイルを展開します。ロジックの変更は不要です。

0.8.0 からはもっと簡単です：アプリの「音源」ページ（サイド ⋮ メニュー → 音源を管理）でダウンロードを押すだけで、27 パッケージ
（53 キャラ / 138 スタイル）が一覧に並び、落とせばすぐ使えます。

## 10. ライセンスとクレジット（必ず残してください）

本プロジェクトの**コード**は MIT です（[LICENSE](LICENSE) 参照）。ただし APK にはコードだけが入っているわけではなく、項目ごとの
境界は [LICENSE-SCOPE.ja.md](LICENSE-SCOPE.ja.md)、規約原文は [`licenses/`](licenses/) にあります：

| コンポーネント | 規約 | 要点 |
| --- | --- | --- |
| 本プロジェクトのソース | MIT | 自由に使える。著作権とライセンス表示を残す |
| `voicevox_core`（AAR） | MIT（© 2021 Hiroshiba Kazuyuki） | 0.16 から MIT、0.15 以前は LGPL。混同しないこと |
| `voicevox_onnxruntime` | VOICEVOX ONNX Runtime 利用規約 | **MIT ではない**。MIT の ONNX Runtime がベースだが、独自ビルドには別途規約が付く |
| Open JTalk 辞書 | 修正 BSD（© 2009 奈良先端大） | `assets/dict/COPYING` を残す |
| 音声モデル `.vvm` | VOICEVOX 音声モデル利用規約 | 「組み込んで再配布」は可能。ただし音声にはクレジット表記が必要 |

音声モデルの必須事項：合成音声を公開するときは `VOICEVOX:キャラ名` を書くこと（例：`VOICEVOX:四国めたん`、
`VOICEVOX:ずんだもん`、`VOICEVOX:波音リツ`）。リバースエンジニアリングして手法を公開すること、作者や第三者を害すること、
公序良俗に反することは禁止。一部キャラは政治・宗教利用も禁止で、詳細は規約原文
（`assets/licenses/voicevox_vvm_TERMS.txt` と [`licenses/VOICEVOX-VOICE-MODEL-TERMS.txt`](licenses/VOICEVOX-VOICE-MODEL-TERMS.txt)）
にあります。

0.19.0 からアプリ内に「設定 → ライセンスとクレジット」ページがあり、MIT、ライセンス範囲の説明、サードパーティ一覧、
VOICEVOX 規約 2 種、辞書の `COPYING` をすべて原文のまま表示し、「クレジットをコピー」ボタン（既定は
`VOICEVOX:ずんだもん`、実際に使ったキャラに変更）も用意しています。これらのテキストは `app/build.gradle.kts` の
`copyLegalDocs` がビルド時にリポジトリ直下から `assets/legal/` へコピーするので、リポジトリと APK で同一の 1 部が表示されます。

CI では `tools/check-legal.sh` が、パッケージ後に 3 つの規約、`assets/legal/` の 3 文書、辞書 `COPYING`、音声モデル、
ネイティブライブラリがすべて入っているかを確認し、1 つでも欠ければアップロードを拒否します——合法性は記憶ではなく
スクリプトで担保します。

## 11. 次にできること

- 歌唱セグメント間に `setNextMediaPlayer` で次を先掛けし、ファイル切替の数ミリ秒を消す（現在もセグメント境界で 1 回
  `prepare()` が走ります）。
- ユーザー辞書（`UserDict`）のインポート。`TMPDIR` は準備済み。公式 API の `/user_dict*` は現在 501 を返します。
- 公式 API の `/speaker_info` はアイコン / 立ち絵 / 試聴が空（公式素材を同梱しない）。表示するには素材を自前で用意し、
  権利を確認する必要があります。
- `.vvproj` / `.ustx` の書き出しで音声トラックが破棄され、UI に何も出ません。「音声トラックはプロジェクトに書き出されません」
  という注意が必要です。
- 実機検証の不足：`MediaPlayer` のセグメント再生、ピンチジェスチャ、`MediaCodec` の音声トラックデコードは、いずれも
  デスクトップでロジックを確認しただけで、実機で一連の流れを走らせていません。
