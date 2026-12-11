# 第三方组件与许可

**简体中文** · [繁體中文](THIRD-PARTY-NOTICES.zh-TW.md) · [English](THIRD-PARTY-NOTICES.en.md) · [日本語](THIRD-PARTY-NOTICES.ja.md) · [한국어](THIRD-PARTY-NOTICES.ko.md)

本仓库只包含**源码与 Gradle/AAR 依赖**。运行时需要的大块二进制资产（音源、词典）由
`tools/fetch-assets.sh` 从上游官方 release 拉取，不进 git——单文件超过 GitHub 100 MB 上限，
也便于跟随上游版本。

许可边界（哪部分 MIT、哪部分不是）见 [LICENSE-SCOPE.md](./LICENSE-SCOPE.md)，条款原文见 [`licenses/`](./licenses/)。
每份原文都配了中文/英文参考译本，从 [licenses/README.md](./licenses/README.md) 进入；译本是读懂用的，效力以原文为准。

## 随 APK 分发的组件

| 组件 | 版本 | 许可 | 来源 |
| --- | --- | --- | --- |
| VOICEVOX CORE (`voicevoxcore-android`) | 0.17.1 | MIT（© 2021 Hiroshiba Kazuyuki） | `app/libs/voicevoxcore-android-0.17.1.aar`，[VOICEVOX/voicevox_core](https://github.com/VOICEVOX/voicevox_core) |
| voicevox_onnxruntime | 1.17.3 | **VOICEVOX ONNX Runtime 利用規約**（基于 MIT 的 ONNX Runtime，但发布版另附条款） | `app/src/main/jniLibs/*/libvoicevox_onnxruntime.so`，[VOICEVOX/onnxruntime-builder](https://github.com/VOICEVOX/onnxruntime-builder) |
| Open JTalk 词典 | 1.11.1 | 修改 BSD 3 条款（© 2009 奈良先端科学技術大学院大学） | `app/src/main/assets/dict/`，包内自带 `COPYING` |
| VOICEVOX 音源（`0.vvm` / `s0.vvm`） | 0.17.1 | VOICEVOX 音声モデル利用規約 + 各角色条款 | [VOICEVOX/voicevox_vvm](https://github.com/VOICEVOX/voicevox_vvm) releases，全文见 `app/src/main/assets/licenses/voicevox_vvm_TERMS.txt` |
| ずん子系音源の利用規約 | 2026-12-06 取得 | ずんだもん等 9 角色的本体条款（SSS／ずん子企划，日本法） | <https://zunko.jp/con_ongen_kiyaku.html>，全文见 `app/src/main/assets/licenses/ZUNKO-VOICE-TERMS.txt` |
| Gson | 2.10.1 | Apache-2.0 | Maven Central |
| AndroidX / Material Components | core-ktx 1.13.1 / appcompat 1.7.0 / material 1.12.0 / constraintlayout 2.1.4 | Apache-2.0 | Google Maven |
| Kotlin 标准库 / kotlinx-coroutines | 1.9.24 / 1.8.1 | Apache-2.0 | Maven Central |
| jump3r（MP3 编码器） | 1.0.5 | **LGPL-2.1**（LAME 3.98.4 的纯 Java 移植） | `app/libs/jump3r-1.0.5.jar`，[Sciss/jump3r](https://github.com/Sciss/jump3r) / [Maven Central](https://repo1.maven.org/maven2/de/sciss/jump3r/1.0.5/jump3r-1.0.5.jar)，条款原文 `licenses/JUMP3R-LGPL-2.1.txt`（包内 `assets/legal/licenses/`） |

> `jump3r` 是**唯一一个 LGPL 组件**。用法是把官方 jar 原样列进 `app/libs/` 编译进 APK，
> **没有改过一行字节码**；jar 与源码都能从上面两个地址原样取得，任何人都可以用同版本 jar
> 重新构建、替换后重新打包。App 内「许可与署名」页有 LGPL-2.1 全文。
> 它只出现在「唱歌 → 导出 MP3」这条路径上；导出 WAV 不经过它。

> `0.vvm` / `s0.vvm` 是**音源**。VOICEVOX 音声モデル利用規約允许「組み込んで再配布」——
> 把音源打进 APK 分发是被许可的，但必须保留条款原文、并在公开音频时署名 `VOICEVOX:角色名`。
> 各角色的附加限制（政治、宗教、诽谤等）见条款原文，与本项目代码的 MIT 无关。
> `voicevox_vvm_TERMS.txt` 的每个角色节只写「详细请看 zunko.jp」并给出链接，因此本仓库把该页正文
> （`ZUNKO-VOICE-TERMS.txt`）也一并随包，离线也能读到真正的条件——否则等于只给了目录没给条文。

## 只在开发/构建时使用的组件

| 组件 | 许可 | 用途 |
| --- | --- | --- |
| Gradle / AGP / Kotlin 编译器 | Apache-2.0 | 构建 |
| JUnit 4 | EPL-1.0 | `app/src/test` 单元测试 |
| `tools/ust2ustx.py` 所用 Python 标准库 | PSF-2.0 | UST→USTX 转换 |

## 样本

`samples/ustx/` 里的 `.ustx` 由用户提供的 `.ust` 转换而来（`tools/ust2ustx.py`），只含音符位置、
音高与假名歌词，不含音频。若要公开发布，请自行确认原曲的版权；这部分不随本项目 MIT 授权。

## 本项目的许可

代码采用 **MIT**，见 [LICENSE](./LICENSE)。分发时请保留：

- `LICENSE`、`LICENSE-SCOPE.md`、`THIRD-PARTY-NOTICES.md`
- `licenses/` 下四份条款原文
- APK 内 `assets/licenses/` 与 `assets/dict/COPYING`

上游若是通过 issue/PR 贡献的代码，默认按 MIT 合并；如不同意请在 PR 里提前说明。
