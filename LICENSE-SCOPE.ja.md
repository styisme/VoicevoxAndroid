# ライセンスの適用範囲

[简体中文](LICENSE-SCOPE.md) · [繁體中文](LICENSE-SCOPE.zh-TW.md) · [English](LICENSE-SCOPE.en.md) · **日本語** · [한국어](LICENSE-SCOPE.ko.md)

1 つの APK には出所の異なる 4 種類が入っています：本プロジェクトのコード、VOICEVOX CORE のバイナリ、VOICEVOX の音声モデル、
Open JTalk の辞書。これらは**同一のライセンスではありません**。このページで境界を明確にし、「本プロジェクトは MIT」が
「音声を勝手に商用利用してよい」と誤読されないようにします。

各規約の原文は [`licenses/`](./licenses/)、コンポーネントごとの説明は
[THIRD-PARTY-NOTICES.ja.md](./THIRD-PARTY-NOTICES.ja.md) にあります。
原文が読みにくい場合は、各原文の隣に中国語・英語の参考訳があります（索引：[licenses/README.md](./licenses/README.md)）。
訳は理解の助けのためのもので、効力は原文が優先します。

## 1. 本リポジトリ自身のコード

MIT、[LICENSE](./LICENSE) 参照（日本語参考訳：[LICENSE.ja.md](./LICENSE.ja.md)、英語原文が優先）。対象：

- `app/src/main/java/com/styisme/voicevoxport/**`（Kotlin ソース）
- `app/src/main/res/**`（レイアウト、5 言語の文言、テーマ）
- `*.gradle.kts`、`gradle/`、`tools/`
- `README.md`、`docs/`、本ファイルとその他のドキュメント

自由に使用・改変・再配布・商用利用できます。著作権とライセンス表示を残してください。

## 2. APK とともに配布されるサードパーティ製バイナリ

| コンポーネント | バージョン | 適用規約 | MIT か | 原文 |
| --- | --- | --- | --- | --- |
| `voicevoxcore-android`（`app/libs/*.aar`） | 0.17.1 | MIT、© 2021 Hiroshiba Kazuyuki | はい | [`licenses/VOICEVOX-CORE-MIT.txt`](./licenses/VOICEVOX-CORE-MIT.txt) |
| `libvoicevox_onnxruntime.so` | 1.17.3 | VOICEVOX ONNX Runtime 利用規約 | **いいえ**（MIT の ONNX Runtime がベースだが、VOICEVOX ビルド版には別途規約がある） | [`licenses/VOICEVOX-ONNXRUNTIME-TERMS.txt`](./licenses/VOICEVOX-ONNXRUNTIME-TERMS.txt) |
| Open JTalk 辞書（`assets/dict/`） | 1.11.1 | 修正 BSD（3 条項）、© 2009 奈良先端科学技術大学院大学 | いいえ | [`licenses/OPEN-JTALK-DIC-COPYING.txt`](./licenses/OPEN-JTALK-DIC-COPYING.txt) |
| 音声モデル `0.vvm` / `s0.vvm` | 0.17.1 | VOICEVOX 音声モデル利用規約 + 各キャラの規約 | **いいえ** | [`licenses/VOICEVOX-VOICE-MODEL-TERMS.txt`](./licenses/VOICEVOX-VOICE-MODEL-TERMS.txt) ＋ [`licenses/ZUNKO-VOICE-TERMS.txt`](./licenses/ZUNKO-VOICE-TERMS.txt) |
| Gson | 2.10.1 | Apache-2.0 | いいえ | Maven Central のパッケージ内 |
| AndroidX / Material Components | — | Apache-2.0 | いいえ | Google Maven のパッケージ内 |
| jump3r（MP3 エンコーダ、`app/libs/jump3r-1.0.5.jar`） | 1.0.5 | **LGPL-2.1**（LAME 3.98.4 の純 Java 移植） | **いいえ** | [`licenses/JUMP3R-LGPL-2.1.txt`](./licenses/JUMP3R-LGPL-2.1.txt) |

> ONNX Runtime は誤記しやすい項目です：上流の `microsoft/onnxruntime` は MIT ですが、VOICEVOX がビルドした
> `voicevox_onnxruntime` の公開ページには独自の「利用規約」が付いており、両方に従う必要があるため本表では「MIT ではない」と
> しています。

## 3. 音声モデル（`.vvm`）でできること・できないこと

VOICEVOX 音声モデル利用規約の「許諾内容」は次を明確に許可しています：

1. 商用・非商用を問わず利用可能；
2. **組み込んで再配布**——アプリに組み込んで再配布することが認められているため、本リポジトリの CI が音声モデル入りの APK を
   ビルドしても規約違反ではありません；
3. 生成した音声は各キャラの規約に従って利用；
4. 音声の利用権を他人へ再許諾する場合、その相手にも第 3・4 条を守らせること。

禁止：リバースエンジニアリングや逆コンパイルをして手法を公開すること、作者や第三者を害すること、公序良俗に反すること。

**クレジット表記は必須**：あるキャラの音声モデルを使った場合、音声を公開するときは `VOICEVOX:キャラ名` を書きます。例：
`VOICEVOX:四国めたん`、`VOICEVOX:ずんだもん`、`VOICEVOX:波音リツ`。キャラごとの追加制限（一部キャラは政治・宗教利用を禁止）
は規約原文を参照してください。本アプリの「ライセンスとクレジット」ページと `assets/licenses/voicevox_vvm_TERMS.txt` に
全文があります。

## 4. サンプルと変換成果物

`samples/ustx/*.ustx` は `tools/make-test-fixtures.py` による**生成物**です（音階・和音・マルチトラック・調音点の 4 本）。
音符の位置・音高・かな歌詞のみを含み、**音声も第三者の旋律・歌詞も含まない**ため、コードと同じく MIT で提供します。

実曲から変換した工程（第三者の旋律・歌詞の権利が及ぶ可能性があるもの）は**リポジトリに入れません**。
ローカルの `.samples-private/`（`.gitignore` 済み）に置いてください。`tools/ust2ustx.py` で自分の `.ust` を変換した場合も、
成果物はコミットしないでください。

## 5. Releases と CI 成果物

GitHub Actions が出力する APK は「コード + 音声モデル + 辞書 + ランタイム」の完全なパッケージです：

- コード部分は MIT；
- 音声モデルは VOICEVOX 音声モデル利用規約（アプリへの同梱再配布は可能、規約とクレジットの保持が必要）；
- 辞書は修正 BSD（`COPYING` の保持が必要、`assets/dict/COPYING` として同梱済み）；
- パッケージ内に `assets/licenses/` の 3 つの規約原文も含まれ、インストール後の「ライセンスとクレジット」ページで確認できます。

本プロジェクトを商用製品にする場合、上記 3 に注意してください：**音声**の商用条件は各キャラの規約に従い、本プロジェクトの
コードの MIT とは無関係です。規約間に矛盾がある場合は、各権利者が公開している原文を優先してください。
