# licenses/ —— 第三方条款原文与译本

**简体中文** · [English](#english) · [日本語](#日本語)

本目录放的是**随包分发的第三方条款**，不是本项目的许可（本项目许可见 [../LICENSE](../LICENSE) 与
[../LICENSE-SCOPE.md](../LICENSE-SCOPE.md)）。每个文件都有一个「原文」，其余语言是**非正式参考译本**，
只帮助读懂，法律效力一律以原文为准。

| 条款 | 原文（权威） | 简体中文 | 日本語 |
| --- | --- | --- | --- |
| VOICEVOX CORE | `VOICEVOX-CORE-MIT.txt`（MIT，英文） | `VOICEVOX-CORE-MIT.zh-CN.md` | `VOICEVOX-CORE-MIT.ja.md` |
| VOICEVOX ONNX Runtime | `VOICEVOX-ONNXRUNTIME-TERMS.txt`（日文） | `VOICEVOX-ONNXRUNTIME-TERMS.zh-CN.md` | 即原文 |
| VOICEVOX 音源模型 | `VOICEVOX-VOICE-MODEL-TERMS.txt`（日文，44 个角色） | `VOICEVOX-VOICE-MODEL-TERMS.zh-CN.md` | 即原文 |
| ずん子系音源（ずんだもん/東北ずん子等 9 角色） | `ZUNKO-VOICE-TERMS.txt`（日文） | `ZUNKO-VOICE-TERMS.zh-CN.md` | 即原文 |
| Open JTalk 词典 | `OPEN-JTALK-DIC-COPYING.txt`（修改 BSD，英文） | `OPEN-JTALK-DIC-COPYING.zh-CN.md` | `OPEN-JTALK-DIC-COPYING.ja.md` |
| jump3r（MP3 编码，LAME 3.98.4 移植） | `JUMP3R-LGPL-2.1.txt`（LGPL-2.1，英文） | 无（标准 GNU 条款，见下第 5 条） | 无 |

读法上只需记住五条：

1. **署名串不能翻译**：`VOICEVOX:四国めたん` 这类写法必须原样照抄，翻译了就识别不出；
2. **商用/非商用分角色**：多数角色标了署名即可商用；`No.7`、`ユーレイちゃん` 只允许非商用（同人、配信收入算非商用），
   `青山龍星`、`もち子さん`、`後鬼` 在企业参与时需要事先确认，`Voidoll`、`ぞん子` 另有单独咨询要求；
3. **音源条款是两层的**：`VOICEVOX-VOICE-MODEL-TERMS.txt` 只给「可以嵌进 App 再分发」，具体每个角色的使用条件在
   `ZUNKO-VOICE-TERMS.txt`（ずんだもん、東北ずん子、四国めたん等 9 个角色同一份）。前者每个角色节里那句
   「利用規約の詳細は以下をご確認ください」指的就是它，所以两份必须一起随包，离线也读得到；
4. **ONNX Runtime 不是 MIT**：它虽基于 MIT 的 ONNX Runtime，但 VOICEVOX 自建版另有条款，不要与 `VOICEVOX-CORE-MIT.txt` 混读；
5. **jump3r 是 LGPL-2.1**：`JUMP3R-LGPL-2.1.txt` 是 GNU 标准条款，没有译本也不会少义务——它是整个仓库里唯一一个
   要求「保留许可声明 + 可替换同版本库」的组件，只用于「导出 MP3」，WAV 路径不涉及。

---

## English

This directory holds the **third-party terms shipped inside the APK**, not this project's own license (see
[../LICENSE](../LICENSE) and [../LICENSE-SCOPE.md](../LICENSE-SCOPE.md)). Each file has one *original*; the other languages are
**unofficial reference translations** that only help you read them — the original always governs.

| Terms | Original (authoritative) | 简体中文 | 日本語 |
| --- | --- | --- | --- |
| VOICEVOX CORE | `VOICEVOX-CORE-MIT.txt` (MIT, English) | `VOICEVOX-CORE-MIT.zh-CN.md` | `VOICEVOX-CORE-MIT.ja.md` |
| VOICEVOX ONNX Runtime | `VOICEVOX-ONNXRUNTIME-TERMS.txt` (Japanese) | `VOICEVOX-ONNXRUNTIME-TERMS.zh-CN.md` | the original |
| VOICEVOX voice models | `VOICEVOX-VOICE-MODEL-TERMS.txt` (Japanese, 44 characters) | `VOICEVOX-VOICE-MODEL-TERMS.zh-CN.md` | the original |
| Zunko-family voice sources (Zundamon, Tohoku Zunko, 9 characters) | `ZUNKO-VOICE-TERMS.txt` (Japanese) | `ZUNKO-VOICE-TERMS.zh-CN.md` | the original |
| Open JTalk dictionary | `OPEN-JTALK-DIC-COPYING.txt` (modified BSD, English) | `OPEN-JTALK-DIC-COPYING.zh-CN.md` | `OPEN-JTALK-DIC-COPYING.ja.md` |

Four things are worth remembering:

1. **Never translate a credit string**: write `VOICEVOX:四国めたん` exactly as given, or it will not be recognised;
2. **Commercial use differs per character**: most allow commercial use with credit; `No.7` and `ユーレイちゃん` are
   non-commercial only (doujin use and streaming income count as non-commercial); `青山龍星`, `もち子さん` and `後鬼` require
   prior approval in a corporate context; `Voidoll` and `ぞん子` require a separate inquiry;
3. **Voice terms come in two layers**: `VOICEVOX-VOICE-MODEL-TERMS.txt` only grants "bundle it into an app and redistribute";
   the per-character conditions live in `ZUNKO-VOICE-TERMS.txt` (one document covering Zundamon, Tohoku Zunko, Shikoku Metan
   and six more). The "see the terms for details" line in each character section points there, so both files ship together and
   stay readable offline;
4. **ONNX Runtime is not MIT**: it is built on MIT-licensed ONNX Runtime, but the VOICEVOX build adds its own terms — do not read
   it as part of `VOICEVOX-CORE-MIT.txt`.

---

## 日本語

このディレクトリは **APK に同梱される第三者規約** を置く場所で、本プロジェクト自身のライセンスではありません
（[../LICENSE](../LICENSE) と [../LICENSE-SCOPE.md](../LICENSE-SCOPE.md) を参照）。各ファイルに「原文」が 1 つあり、他の言語は
**非公式な参考訳**です。読む助けにはなりますが、法的効力は常に原文が優先します。

| 規約 | 原文（優先） | 简体中文 | 日本語 |
| --- | --- | --- | --- |
| VOICEVOX CORE | `VOICEVOX-CORE-MIT.txt`（MIT、英語） | `VOICEVOX-CORE-MIT.zh-CN.md` | `VOICEVOX-CORE-MIT.ja.md` |
| VOICEVOX ONNX Runtime | `VOICEVOX-ONNXRUNTIME-TERMS.txt`（日本語） | `VOICEVOX-ONNXRUNTIME-TERMS.zh-CN.md` | 原文 |
| VOICEVOX 音声モデル | `VOICEVOX-VOICE-MODEL-TERMS.txt`（日本語、44 キャラ） | `VOICEVOX-VOICE-MODEL-TERMS.zh-CN.md` | 原文 |
| ずん子系音源（ずんだもん・東北ずん子ほか 9 キャラ） | `ZUNKO-VOICE-TERMS.txt`（日本語） | `ZUNKO-VOICE-TERMS.zh-CN.md` | 原文 |
| Open JTalk 辞書 | `OPEN-JTALK-DIC-COPYING.txt`（修正 BSD、英語） | `OPEN-JTALK-DIC-COPYING.zh-CN.md` | `OPEN-JTALK-DIC-COPYING.ja.md` |

押さえるべきは 4 点です：

1. **クレジット文字列は翻訳しない**：`VOICEVOX:四国めたん` はそのまま書かないと認識されません；
2. **商用可否はキャラごとに違う**：多くはクレジット表記で商用可、`No.7` と `ユーレイちゃん` は非商用のみ（同人利用・配信収入は
   非商用扱い）、`青山龍星`・`もち子さん`・`後鬼` は企業が携わる場合に事前確認、`Voidoll`・`ぞん子` は個別問い合わせが必要です；
3. **音源規約は二層構造**：`VOICEVOX-VOICE-MODEL-TERMS.txt` は「アプリに組み込んで再配布してよい」までを定め、キャラごとの条件は
   `ZUNKO-VOICE-TERMS.txt`（ずんだもん・東北ずん子・四国めたんほか計 9 キャラで 1 本）にあります。各キャラ節の
   「利用規約の詳細は以下をご確認ください」がこれを指すため、2 本そろえて同梱し、オフラインでも読めるようにしています；
4. **ONNX Runtime は MIT ではない**：MIT の ONNX Runtime をベースにしていますが、VOICEVOX ビルド版には別途規約があります。
   `VOICEVOX-CORE-MIT.txt` と混ぜて読まないでください。
