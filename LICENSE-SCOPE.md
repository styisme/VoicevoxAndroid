# 许可适用范围

**简体中文** · [繁體中文](LICENSE-SCOPE.zh-TW.md) · [English](LICENSE-SCOPE.en.md) · [日本語](LICENSE-SCOPE.ja.md) · [한국어](LICENSE-SCOPE.ko.md)

一个 APK 里包含四种不同来源的内容：本项目自己的代码、VOICEVOX CORE 的二进制、VOICEVOX 的音源、
Open JTalk 的词典。它们**不是**同一个许可，这一页把边界划清楚，避免「本项目是 MIT」被误读成
「随便拿音频去商用」。

各条款原文见 [`licenses/`](./licenses/)，逐组件说明见 [THIRD-PARTY-NOTICES.md](./THIRD-PARTY-NOTICES.md)。
读不懂日文条款没关系：每一份原文旁边都有中文/英文参考译本，索引在 [licenses/README.md](./licenses/README.md)，
译本只帮助理解，效力仍以原文为准。

## 一、本仓库自己的代码

MIT，见 [LICENSE](./LICENSE)（中文参考译本：[LICENSE.zh-CN.md](./LICENSE.zh-CN.md)，以英文原文为准）。覆盖：

- `app/src/main/java/com/styisme/voicevoxport/**`（Kotlin 源码）
- `app/src/main/res/**`（布局、五种语言文案、主题）
- `*.gradle.kts`、`gradle/`、`tools/`
- `README.md`、`docs/`、本文件与其它文档

可以自由使用、修改、再分发、商用，保留版权与许可声明即可。

## 二、随 APK 分发的第三方二进制

| 组件 | 版本 | 适用条款 | 是否 MIT | 条款原文 |
| --- | --- | --- | --- | --- |
| `voicevoxcore-android`（`app/libs/*.aar`） | 0.17.1 | MIT，© 2021 Hiroshiba Kazuyuki | 是 | [`licenses/VOICEVOX-CORE-MIT.txt`](./licenses/VOICEVOX-CORE-MIT.txt) |
| `libvoicevox_onnxruntime.so` | 1.17.3 | VOICEVOX ONNX Runtime 利用規約 | **否**（基于 MIT 的 ONNX Runtime，但 VOICEVOX 自建版另有条款） | [`licenses/VOICEVOX-ONNXRUNTIME-TERMS.txt`](./licenses/VOICEVOX-ONNXRUNTIME-TERMS.txt) |
| Open JTalk 词典（`assets/dict/`） | 1.11.1 | 修改 BSD（3 条款），© 2009 奈良先端科学技術大学院大学 | 否 | [`licenses/OPEN-JTALK-DIC-COPYING.txt`](./licenses/OPEN-JTALK-DIC-COPYING.txt) |
| 音源 `0.vvm` / `s0.vvm` | 0.17.1 | VOICEVOX 音声モデル利用規約 + 各角色条款 | **否** | [`licenses/VOICEVOX-VOICE-MODEL-TERMS.txt`](./licenses/VOICEVOX-VOICE-MODEL-TERMS.txt) + [`licenses/ZUNKO-VOICE-TERMS.txt`](./licenses/ZUNKO-VOICE-TERMS.txt) |
| Gson | 2.10.1 | Apache-2.0 | 否 | Maven Central 包内 |
| AndroidX / Material Components | — | Apache-2.0 | 否 | Google Maven 包内 |
| jump3r（MP3 编码器，`app/libs/jump3r-1.0.5.jar`） | 1.0.5 | **LGPL-2.1**（LAME 3.98.4 的纯 Java 移植） | **否** | [`licenses/JUMP3R-LGPL-2.1.txt`](./licenses/JUMP3R-LGPL-2.1.txt) |

> ONNX Runtime 这一项容易写错：上游 `microsoft/onnxruntime` 是 MIT，但 VOICEVOX 自建的
> `voicevox_onnxruntime` 发布页附带的是自己的「利用規約」，两个都要遵守，所以本表按「非 MIT」标注。

## 三、音源（`.vvm`）能做什么、不能做什么

VOICEVOX 音声モデル利用規約的「許諾内容」明确允许：

1. 商用、非商用均可使用；
2. **組み込んで再配布**——写进应用里再分发是被允许的，所以本仓库的 CI 打包带音源的 APK 不违规；
3. 生成的音频按各角色条款使用；
4. 把音频使用权转授他人时，必须让对方也遵守第 3、4 条。

禁止：反编译/逆向并公开其方法；损害作者或第三方；违反公序良俗。

**署名是硬要求**：使用了某个角色的音源，公开音频时要写 `VOICEVOX:角色名`，
例如 `VOICEVOX:四国めたん`、`VOICEVOX:ずんだもん`、`VOICEVOX:波音リツ`。
各角色的附加限制（如部分角色禁止政治/宗教用途）见条款原文，本 App 的「关于」页与
`assets/licenses/voicevox_vvm_TERMS.txt` 里都有全文。

## 四、样本与转换产物

`samples/ustx/*.ustx` 由 `tools/make-test-fixtures.py` **生成**：音阶、和弦、多轨与调音点各一份，
只有音符位置、音高与假名歌词，**不含音频，也不含任何他人作品的旋律或歌词**，因此与代码一样按 MIT 授权。

真实歌曲转换出来的工程（含原曲旋律与歌词，可能涉及第三方著作权）**不进仓库**，
本地留在 `.samples-private/`（已在 `.gitignore` 里）；用 `tools/ust2ustx.py` 转换自己的 `.ust` 时，
产物请不要提交。

## 五、 Releases 与 CI 产物

GitHub Actions 打出来的 APK 是「代码 + 音源 + 词典 + 运行时」的完整包：

- 代码部分按 MIT；
- 音源按 VOICEVOX 音声モデル利用規約（允许随 App 再分发，需保留条款与署名）；
- 词典按修改 BSD（需保留 COPYING，已随包放在 `assets/dict/COPYING`）；
- 包内同时带上 `assets/licenses/` 下三份条款原文，安装后可在「关于」页查看。

如果你要把本项目改成商用产品，注意上面第 3 项：**音频**的商用条件按角色条款走，
与本项目代码的 MIT 无关。条款之间若有冲突，以各权利者公布的原文为准。
