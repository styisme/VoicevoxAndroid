# サードパーティ製コンポーネントとライセンス

[简体中文](THIRD-PARTY-NOTICES.md) · [繁體中文](THIRD-PARTY-NOTICES.zh-TW.md) · [English](THIRD-PARTY-NOTICES.en.md) · **日本語** · [한국어](THIRD-PARTY-NOTICES.ko.md)

本リポジトリには**ソースコードと Gradle/AAR 依存のみ**が含まれます。実行時に必要な大きなバイナリ資産（音声モデル、辞書）は
`tools/fetch-assets.sh` が上流の公式リリースから取得し、git には入れていません——単一ファイルが GitHub の 100 MB 上限を
超えるためで、上流のバージョンに追従しやすくする意味もあります。

ライセンスの境界（どこが MIT でどこが違うか）は [LICENSE-SCOPE.ja.md](./LICENSE-SCOPE.ja.md)、規約原文は
[`licenses/`](./licenses/) にあります。4 つの原文には中国語・英語の参考訳が付いており、
[licenses/README.md](./licenses/README.md) から辿れます。訳は読むためのもので、効力は原文が優先します。

## APK とともに配布されるコンポーネント

| コンポーネント | バージョン | ライセンス | 由来 |
| --- | --- | --- | --- |
| VOICEVOX CORE（`voicevoxcore-android`） | 0.17.1 | MIT（© 2021 Hiroshiba Kazuyuki） | `app/libs/voicevoxcore-android-0.17.1.aar`、[VOICEVOX/voicevox_core](https://github.com/VOICEVOX/voicevox_core) |
| voicevox_onnxruntime | 1.17.3 | **VOICEVOX ONNX Runtime 利用規約**（MIT の ONNX Runtime がベースだが、リリース版には別途規約） | `app/src/main/jniLibs/*/libvoicevox_onnxruntime.so`、[VOICEVOX/onnxruntime-builder](https://github.com/VOICEVOX/onnxruntime-builder) |
| Open JTalk 辞書 | 1.11.1 | 修正 BSD 3 条項（© 2009 奈良先端科学技術大学院大学） | `app/src/main/assets/dict/`、`COPYING` を同梱 |
| VOICEVOX 音声モデル（`0.vvm` / `s0.vvm`） | 0.17.1 | VOICEVOX 音声モデル利用規約 + 各キャラの規約 | [VOICEVOX/voicevox_vvm](https://github.com/VOICEVOX/voicevox_vvm) の releases、全文は `app/src/main/assets/licenses/voicevox_vvm_TERMS.txt` |
| ずん子系音源の利用規約 | 2026-12-06 取得 | ずんだもんほか 9 キャラの本体規約（SSS／東北ずん子プロジェクト、日本法） | <https://zunko.jp/con_ongen_kiyaku.html>、全文は `app/src/main/assets/licenses/ZUNKO-VOICE-TERMS.txt` |
| Gson | 2.10.1 | Apache-2.0 | Maven Central |
| AndroidX / Material Components | core-ktx 1.13.1 / appcompat 1.7.0 / material 1.12.0 / constraintlayout 2.1.4 | Apache-2.0 | Google Maven |
| Kotlin 標準ライブラリ / kotlinx-coroutines | 1.9.24 / 1.8.1 | Apache-2.0 | Maven Central |
| jump3r（MP3 エンコーダ） | 1.0.5 | **LGPL-2.1**（LAME 3.98.4 の純 Java 移植） | `app/libs/jump3r-1.0.5.jar`、[Sciss/jump3r](https://github.com/Sciss/jump3r) / [Maven Central](https://repo1.maven.org/maven2/de/sciss/jump3r/1.0.5/jump3r-1.0.5.jar)、規約原文は `licenses/JUMP3R-LGPL-2.1.txt`（APK 内 `assets/legal/licenses/`） |

> `jump3r` は**唯一の LGPL コンポーネント**です。公式 jar を `app/libs/` に置いてそのまま APK に
> コンパイルしており、**バイトコードは一行も改変していません**。jar もソースも上記の URL から
> そのまま取得できるため、同じバージョンで再ビルド・差し替え・再パッケージが可能です。
> アプリ内の「ライセンスとクレジット」に LGPL-2.1 全文を収録しています。
> 使われるのは「歌唱 → MP3 書き出し」の経路だけで、WAV 書き出しでは通りません。

> `0.vvm` / `s0.vvm` は**音声モデル**です。VOICEVOX 音声モデル利用規約は「組み込んで再配布」を認めており、APK に同梱して
> 配布することは許されていますが、規約原文の保持と、音声公開時の `VOICEVOX:キャラ名` 表記が必要です。キャラごとの追加制限
> （政治・宗教・誹謗など）は規約原文を参照してください。本プロジェクトのコードの MIT とは無関係です。

## 開発・ビルド時のみ使うコンポーネント

| コンポーネント | ライセンス | 用途 |
| --- | --- | --- |
| Gradle / AGP / Kotlin コンパイラ | Apache-2.0 | ビルド |
| JUnit 4 | EPL-1.0 | `app/src/test` の単体テスト |
| `tools/ust2ustx.py` が使う Python 標準ライブラリ | PSF-2.0 | UST→USTX 変換 |

## サンプル

`samples/ustx/` の `.ustx` はユーザー提供の `.ust` から変換したもの（`tools/ust2ustx.py`）で、音符の位置・音高・かな歌詞のみを
含み、音声は含みません。公開する場合は原曲の著作権をご自身で確認してください。この部分は本プロジェクトの MIT ライセンスの
対象外です。

## 本プロジェクトのライセンス

コードは **MIT**、[LICENSE](./LICENSE) 参照。配布時は次を残してください：

- `LICENSE`、`LICENSE-SCOPE.md`、`THIRD-PARTY-NOTICES.md`
- `licenses/` の 4 つの規約原文
- APK 内の `assets/licenses/` と `assets/dict/COPYING`

上流に issue/PR で貢献されたコードは既定で MIT として取り込みます。同意できない場合は PR で事前に申し出てください。
