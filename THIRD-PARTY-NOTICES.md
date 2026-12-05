# 第三方组件与许可

本仓库只包含**源码**。运行时需要的二进制资产要么由 `tools/fetch-assets.sh` 从上游官方 release 拉取，
要么在装机时随 APK 打包；它们都不进 git（单个文件超过 GitHub 100 MB 上限，同时也便于跟随上游版本）。

## 随 APK 分发的组件

| 组件 | 版本 | 许可 | 来源 |
| --- | --- | --- | --- |
| VOICEVOX CORE (`voicevoxcore-android`) | 0.17.1 | MIT（© 2021 Hiroshiba Kazuyuki） | `app/libs/voicevoxcore-android-0.17.1.aar`，来自 [VOICEVOX/voicevox_core](https://github.com/VOICEVOX/voicevox_core) |
| voicevox_onnxruntime | 1.17.3 | MIT（© 2021 VOICEVOX，基于 Microsoft ONNX Runtime，MIT） | `app/src/main/jniLibs/*/libvoicevox_onnxruntime.so`，来自 [VOICEVOX/onnxruntime-builder](https://github.com/VOICEVOX/onnxruntime-builder) |
| Open JTalk 词典 | 1.11.1 | 修改 BSD（© 名古屋工业大学） | `app/src/main/assets/dict/`，包内自带 `COPYING` |
| VOICEVOX 音源（`0.vvm` / `s0.vvm`） | 0.17.1 | VOICEVOX 利用規約 | [VOICEVOX/voicevox_vvm](https://github.com/VOICEVOX/voicevox_vvm) releases；条款全文见 `app/src/main/assets/licenses/voicevox_vvm_TERMS.txt` |
| Gson | 2.10.1 | Apache-2.0 | Maven Central |
| AndroidX / Material Components | — | Apache-2.0 | Google Maven |

> `0.vvm` / `s0.vvm` 是**音源**，其使用受 VOICEVOX 利用規約约束：个人使用、二次创作、商用条件各不相同，
> 分发带音源的 APK 前请自行确认条款。本仓库不包含这两个文件，就是为了把「代码」和「音源」分开。

## 只在开发时使用的组件

| 组件 | 许可 | 用途 |
| --- | --- | --- |
| Kotlin / AGP / Gradle | Apache-2.0 | 构建 |
| JUnit 4 | EPL-1.0 | `app/src/test` 单元测试 |

## 样本

`samples/ustx/` 里的 `.ustx` 由用户提供的 `.ust` 转换而来（`tools/ust2ustx.py`），只含音符位置、
音高与假名歌词，不含音频。若要公开发布，请自行确认原曲的版权。

## 本项目的许可

源码暂未声明开源许可证；私有仓库内使用不受影响。要公开发布时，请补一个 `LICENSE`
（例如 MIT / Apache-2.0），并在 README 顶部标注。
