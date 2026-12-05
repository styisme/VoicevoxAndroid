[简体中文](AI_DISCLOSURE.md) · [English](AI_DISCLOSURE.en.md) · **日本語**

> 最終更新：2026-12-06（バージョン 0.20.0）。AI の関与範囲やリスクが実質的に変わったときに更新します。
> 規範：[AI 開発ガイドライン](docs/AI-DEVELOPMENT-GUIDELINES.ja.md)（v1.0.0）｜環境：[開発環境の制約](docs/DEVELOPMENT-CONSTRAINTS.ja.md)

# AI 関与の開示

本プロジェクト（VoicevoxAndroid、VOICEVOX CORE 0.17.1 の Android 移植）は、開発中に大規模言語モデルを使用しました。

**核心的な記述：コードの約 95% は AI が直接生成し、人間が製品定義・受け入れ判断・ビルドのデバッグ・ドキュメントの
表現・リリース判断を担当しました。**

比率は行数からの保守的な見積もりで、厳密な統計ではありません。「100% AI 生成」と書かないのは意図的です。v1.0.0 の
バージョン番号、実測値、「この方法は駄目だから別の方法」という判断は、すべて人間が担っています。

## AI が関与した範囲

- `app/src/main/java/com/styisme/voicevoxport/**`：Kotlin コードのほぼ全部（エンジンラッパー、システム TTS サービス、
  会話ページ、ピアノロール、マルチトラック、レンダリングとミックス、ローカル HTTP の 2 プロトコル、音源ダウンロード、
  ライセンスページ）
- `app/src/main/res/**`：レイアウト、テーマ、3 言語の文言の初稿
- `tools/**`：アセット取得、UST→USTX 変換、ライセンス自己検査、ドキュメント三言語チェック
- `docs/**`、`README*`、`CHANGELOG*`、`licenses/*` の**参考訳**：初稿と構造化
- `.github/workflows/android.yml`：CI の初稿

## 人間が担当した範囲

- 要件と境界：何を作り、何を作らないか（「本アプリを UtauTTS のクライアントにする」「0.6.0 の吹き出し UI」を却下した等）
- ビルドのデバッグ：JNI/ABI、ORT のウィンドウ、`TMPDIR`、`assets.srcDir(Provider)` がパッケージに入らない問題など、
  実際のビルドで人が踏んだもの
- 実測：`frame_length` = 256 サンプル @24kHz、4096 フレームのメモリ量、`Score` の前後が休符必須であること、
  `.ustx` のフィールドの実構造
- 受け入れ：リリース可否、ライセンスの適合、ドキュメントが能力を誇張していないか
- リリース：バージョン番号、タグ、リリースノート、「実機未検証」といった記述の書き方

## 既知の制限

1. **実機で一度も動かしていません**：Android 端末がなく、KVM もありません（[開発環境の制約](docs/DEVELOPMENT-CONSTRAINTS.ja.md)）。
   `MediaPlayer` のレンダリングしながら再生、`MediaCodec` のデコード、システム TTS の呼び出し、SAF の書き出し、
   ジェスチャはコンパイル保証のみです。
2. **歌唱 WAV 書き出しの断続的クラッシュは未特定**：0.19.1 でクラッシュログを保存し「診断ログを共有」を追加しました。
3. **`samples/ustx/` の原曲の権利は未確認**：ユーザー提供の UST から変換したもので、公開前に各自で確認が必要です。
4. **リリース署名なし**：CI に keystore の secret がない場合、成果物は debug ビルドで、正式版への上書きインストールは
   できません。
5. **AI 生成ドキュメントには誤りが残り得ます**：バージョン番号、リンク、ブランチ名は人手で確認しましたが、漏れは
   あり得ます。コードが正であり、issue を歓迎します。

## ライセンス

コードは [MIT](LICENSE)、境界は [LICENSE-SCOPE.md](LICENSE-SCOPE.ja.md)。APK 内の VOICEVOX 音声モデル、VOICEVOX ONNX
Runtime、Open JTalk 辞書は **MIT の対象外**で、それぞれの規約に従います（参考訳：[licenses/README.md](licenses/README.md)）。
本開示自体は CC BY 4.0 で提供します。
