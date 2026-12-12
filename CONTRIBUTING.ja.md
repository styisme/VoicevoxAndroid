# Contributing

[简体中文](CONTRIBUTING.md) · [繁體中文](CONTRIBUTING.zh-TW.md) · [English](CONTRIBUTING.en.md) · **日本語** · [한국어](CONTRIBUTING.ko.md)

投稿前に本約束事を読んでください。本プロジェクトの難所は UI 層ではなく、JNI 境界、モデルのライフサイクル、
音声タイムラインにあります。先にこれらの制約を揃えておけば、手戻りの大半を避けられます。

## 開発環境

| コンポーネント | バージョン |
| --- | --- |
| JDK | 17（`jvmTarget = 17`、AGP 8.5.2 の要件） |
| Gradle | 8.7+（wrapper 同梱、`./gradlew` をそのまま使う） |
| Android SDK | 34（Build-Tools 34.0.0、android-35 が**無くても**ビルド可能） |
| Kotlin | 1.9.24 |
| NDK | 不要——ネイティブ部分は公式 AAR / プリビルド `.so` の中にあります |

`local.properties` に `sdk.dir` を書いてください（gitignore 済み）。CI では `ANDROID_HOME` を使います。

## ビルド

最短経路（詳細は [README「ビルド」](README.ja.md#ビルド)）：

```bash
tools/fetch-assets.sh                       # 辞書 + 音声モデル + onnxruntime（約 440 MB）
./gradlew --no-daemon :app:assembleDebug    # 出力 app/build/outputs/apk/debug/app-<abi>-debug.apk
./gradlew --no-daemon :app:testDebugUnitTest
```

リポジトリには `app/src/main/assets/models/`、`app/src/main/assets/dict/`、`dist/`、APK は**含まれません**。PR でこれらを
コミットしないでください（`.gitignore` で除外済み）。

## 法務テキストは 1 部だけ

`LICENSE`、`LICENSE-SCOPE.md`、`THIRD-PARTY-NOTICES.md` はリポジトリ直下の 1 部だけを維持します。ビルド時に `copyLegalDocs` が
`assets/legal/` へコピーし、アプリ内の「ライセンスとクレジット」ページがそれを表示します。
`app/src/main/assets/` の下に別のコピーを**作らないで**ください。規約を変えるときは直下だけを編集し、
`tools/check-legal.sh <apk>` を実行して実際にパッケージへ入ったことを確認します。

## ドキュメントの五言語運用

公開ドキュメントは必ず 5 つ揃えます。中国語版が既定のファイル名です：

| ドキュメント | 簡体中文 | 繁體中文 | English | 日本語 | 한국어 |
| --- | --- | --- | --- | --- | --- |
| README | `README.md` | `README.zh-TW.md` | `README.en.md` | `README.ja.md` | `README.ko.md` |
| CHANGELOG | `CHANGELOG.md` | `CHANGELOG.zh-TW.md` | `CHANGELOG.en.md` | `CHANGELOG.ja.md` | `CHANGELOG.ko.md` |
| CONTRIBUTING | `CONTRIBUTING.md` | `CONTRIBUTING.zh-TW.md` | `CONTRIBUTING.en.md` | `CONTRIBUTING.ja.md` | `CONTRIBUTING.ko.md` |
| ライセンス範囲 | `LICENSE-SCOPE.md` | `.zh-TW.md` | `.en.md` | `.ja.md` | `.ko.md` |
| サードパーティ | `THIRD-PARTY-NOTICES.md` | `.zh-TW.md` | `.en.md` | `.ja.md` | `.ko.md` |
| ローカル API | `docs/API.md` | `docs/API.zh-TW.md` | `docs/API.en.md` | `docs/API.ja.md` | `docs/API.ko.md` |
| AI 関与の開示 | `AI_DISCLOSURE.md` | `.zh-TW.md` | `.en.md` | `.ja.md` | `.ko.md` |
| AI 開発ガイドライン（採用コピー） | `docs/AI-DEVELOPMENT-GUIDELINES.md` | `.zh-TW.md` | `.en.md` | `.ja.md` | `.ko.md` |
| 開発環境の制約 | `docs/DEVELOPMENT-CONSTRAINTS.md` | `.zh-TW.md` | `.en.md` | `.ja.md` | `.ko.md` |

3 つの必須ルール：

1. **1 つ直したら 5 つ直す**：1 言語だけの変更は未完成の PR とみなします。CI の `Check docs in five languages` が構造上の問題で
   失敗します；
2. **切り替え行**：H1 の直下に、他の 4 言語への相互リンクを 1 行で置き、相対パスで書く（書式は本ファイル冒頭を参照）；
3. **`LICENSE` は例外**：法的に有効なのは英語の MIT 原文のみで、`LICENSE.zh-CN.md` / `LICENSE.ja.md` は参考訳です。冒頭に
   「非公式の参考訳であり英語原文が優先する」旨を明記してください。

push 前に `bash tools/check-docs.sh` を実行してください（5 ファイルの存在、切り替え行の相互リンク、日本語版に中国語の用語が
残っていないか、五言語の版バッジ・`versionCode`・テスト件数が `app/build.gradle.kts` と実測値に揃っているかを検査します）。ドキュメントを追加したら `tools/check-docs.sh` の `DOC_BASES` 配列にファイル名を登録して
ください。登録しないと検査対象になりません。

## コードの約束

- 1 Activity に 1 つの役割：会話・設定・音源・歌唱はそれぞれ独立し、共有ロジックは `VoicevoxEngine` / `SongRenderer` に置く；
- **エンジン呼び出しはすべて直列**：`VoicevoxEngine` のメソッドはすべて `@Synchronized` です。新しいメソッドも同様にしてください。
  下層の `Synthesizer` はスレッドセーフではありません；
- 長い処理は `worker`（単一スレッド Executor）でのみ実行し、UI は `ui.post`。`renderToken` の増加でキャンセルする；
- ユーザー可視の文字列はすべて `strings.xml` に入れ、**5 言語を同期**（`values/` 英語、`values-zh-rCN/` 簡体字、
  `values-zh-rTW/` 繁体字、`values-ja/` 日本語、`values-ko/` 韓国語）。ハードコード禁止。未訳の項目は英語へ静かにフォールバックする；
- 色・余白はテーマ属性（`?attr/colorSurface`、`?attr/colorPrimary`）を介して指定し、色値を直書きしない；
- コメントは「何をしたか」ではなく「なぜ」を書く。音声タイムラインに関わる箇所は単位（tick / フレーム / サンプル）を明記する；
- 純粋なロジック（分割、インポート/エクスポート、キャッシュキー）は単体テスト可能なクラスに寄せ、`app/src/test` にケースを追加する。

## 音声タイムラインの 3 つの鉄則

既に踏んだ罠です。新しいコードは従ってください：

1. **tick が唯一の時間基準**（1 拍 = `tpq` tick）。秒を中間量に使わない；
2. `SongScore.chunks()` のセグメント 0 は tick 0 から、以降は前セグメントの終点から——そうしないと前奏とセグメント間の休符が
   消えます（0.18.1 で修正済み）；
3. エンジンは楽譜の前後が休符であることを要求し、`toEngineScore()` が補います。これを迂回して `Score` を手組みしないこと。

## コミットメッセージ

Conventional Commits。本文に動機と検証方法を書いてください：

```
feat(api): /sing_frame_f0 と /sing_frame_volume を追加
fix(export): 書き出しで前奏の無音を保持
docs: LICENSE-SCOPE と licenses/ を追加
```

1 コミット 1 作業。整形・並べ替えを機能コミットに混ぜないでください。

## Pull Request

次を添えてください：

1. **動機**：何を解決するのか、なぜこの案なのか；
2. **影響範囲**：キャッシュキー、楽譜構造、API プロトコルを変えるか（既存ユーザーに影響します）；
3. **検証**：実行したコマンド、通した単体テスト。実機検証が無い場合は「未検証」と明記してください；
4. **5 言語チェック**：新しい文言が en / zh-rCN / zh-rTW / ja / ko に揃っているか；
5. **ライセンス**：第三者のコード／モデル／フォントを追加する場合、`THIRD-PARTY-NOTICES.md` と `licenses/` にも規約を追加する。

## AI 生成コードについて

本プロジェクトは AI 支援を多用しています。禁止はしませんが、**開示と責任**を求めます：

- PR の説明に、どの部分が AI 生成か、行単位でレビューしたかを書く；
- AI 生成コードは `:app:testDebugUnitTest` と `:app:assembleDebug` を通すこと；
- 「動きそうに見える」だけで検証していない JNI／並行処理／音声タイムラインのコードを投稿しない；
- [AI 開発ガイドライン](https://github.com/styisme/ai-development-guidelines) に従う。

## 問題の報告

Issue には次を含めてください：端末型番 / Android バージョン / ABI、APK バージョン（「ライセンスとクレジット」ページで確認可）、
再現手順、そして `adb logcat` の `voicevox`、`SongRenderer`、`AndroidRuntime` 関連の抜粋（あれば）。合成の問題は、
どの `.vvm`、どの styleId、マルチトラックか、WAV 書き出しかを明記してください。
