# MIT 许可（简体中文参考译本）

**简体中文** · [English (authoritative)](LICENSE) · [日本語](LICENSE.ja.md)

> ⚠️ 本文件是 [`LICENSE`](LICENSE) 的**非正式中文译本，仅供参考**。译本与英文原文如有出入，一律以英文原文为准；
> 对外分发、法律纠纷、合规审查请引用英文原文。

MIT License

Copyright (c) 2026 styisme

特此免费授予任何获得本软件及相关文档文件（以下称「本软件」）副本的人不受限制地处理本软件的权利，
包括但不限于使用、复制、修改、合并、发布、分发、再许可和/或销售本软件副本的权利，以及允许获得本软件的人
这样做，但须满足以下条件：

上述版权声明和本许可声明应包含在本软件的所有副本或实质部分中。

本软件按「原样」提供，不附带任何明示或暗示的担保，包括但不限于对适销性、特定用途适用性和不侵权的担保。
在任何情况下，作者或版权持有人均不对任何索赔、损害或其他责任承担责任，无论该责任源于合同、侵权或其他，
亦无论该责任是否与本软件、本软件的使用或其他交易有关。

---

本 MIT 许可只覆盖本仓库**自己写的源代码**（`app/src/main/java/com/styisme/voicevoxport/`、`app/src/main/res/`、
`tools/`、Gradle 脚本与文档）。

以下内容**不在** MIT 覆盖范围内，各自遵循原厂条款，逐项见 [LICENSE-SCOPE.md](LICENSE-SCOPE.md)：

- `app/libs/voicevoxcore-android-0.17.1.aar` —— MIT，© 2021 Hiroshiba Kazuyuki
- `app/src/main/jniLibs/*/libvoicevox_onnxruntime.so` —— VOICEVOX ONNX Runtime 利用規約（非 MIT）
- `app/src/main/assets/dict/` —— Open JTalk 词典，修改 BSD，© 2009 奈良先端科学技術大学院大学
- `app/src/main/assets/models/*.vvm` —— VOICEVOX 音声モデル利用規約（可在 App 内再分发，需署名）
- `samples/ustx/` —— 由 `tools/make-test-fixtures.py` 生成的音阶/和弦样本，随 MIT 授权（不含他人作品）
