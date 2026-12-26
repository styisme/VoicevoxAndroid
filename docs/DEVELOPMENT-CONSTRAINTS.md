**简体中文** · [繁體中文](DEVELOPMENT-CONSTRAINTS.zh-TW.md) · [English](DEVELOPMENT-CONSTRAINTS.en.md) · [日本語](DEVELOPMENT-CONSTRAINTS.ja.md) · [한국어](DEVELOPMENT-CONSTRAINTS.ko.md)

> 采纳自 [styisme/ai-development-guidelines](https://github.com/styisme/ai-development-guidelines) **v1.0.0**（CC BY 4.0）的
> 约束模板，结构未改，勾选项与清单按本仓库实际情况填写。

---

# 开发环境约束与验证边界

本文说明 VoicevoxAndroid 的实际开发条件、验证手段与责任边界，目的是让接手的人一眼看出：哪些结论有实测支撑，哪些只是编译与单测通过。

## 一、开发环境

- [x] 本地 JDK 17 与 Android SDK 34，可离线编译（`./gradlew --offline`）
- [x] 本地 diff 工具，可逐行审阅改动
- [x] 可跑单元测试（0.47.12 共 217 例 0 失败）
- [ ] Android Lint 未接入，CI 里也没有这一步
- [ ] 无 PR 流程：单人仓库，直接推 `main`
- [ ] 不依赖云端 CI 编译（本地能编，CI 是第二道门禁）
- [ ] 不只在移动端开发（有桌面 JVM 可做离线验证）

## 二、实际执行的机制

### 披露

- [x] [`AI_DISCLOSURE.md`](../AI_DISCLOSURE.md) 说明 AI 参与范围与大致比例
- [x] `README.md`、`CONTRIBUTING.md` 链接本文件与规范
- [x] commit message 标注 `[ai-assisted]`（0.19.1 起）

### 高危功能

- [x] 本地 HTTP API 默认关闭，需在设置页手动开启并可设 token
- [x] 只绑定回环地址（代码写死 `127.0.0.1`），不对局域网开放
- [ ] 没有独立的 `SECURITY.md`，安全相关内容分散在 README 与 `docs/API.md`
- [x] 高危功能需要显式操作（开关 + 端口 / token 输入）

### 门禁

- [x] CI 通过才发版：`.github/workflows/android.yml` 依次跑单测 → 文档五语自检 → 许可自检 → 两个 ABI 打包 → `zipalign -c`
- [x] 产物带版本号与 tag（`versionCode` / `versionName` + `v*` tag → Release）
- [x] `CHANGELOG.md` 记录每次变更，中 / 英 / 日三版同步

### 验证手段

- [x] 真机验证：维护者在 MIUI / HyperOS 的 Android 手机上安装每一版，覆盖主界面、对话朗读、设置页、系统朗读握手
- [x] 桌面 JVM 验证：合成参数、分段拼接、调音与中文语调的数值结果在 JVM 上用同一套逻辑跑过
- [x] 单元测试覆盖解析、切段、缓存、握手与格式往返
- [ ] 没有系统的听感对比与多设备矩阵，也没有自动化 UI 测试

## 三、验证边界

> CI 通过只代表语法、依赖、打包与许可自检正确；真机通过代表该版本在维护者手上可用。两者都不能覆盖所有 ROM、所有设备与所有使用路径。

具体到仍缺少物理设备验证的部分：

- `MediaCodec` 解码导入的音频：依赖设备解码器，只在个别机型抽测；
- SAF 导出在大文件、第三方文件提供方（网盘、文件管理器）上的行为：抽测，不保证全部实现；
- 多轨混音与 MP3 编码的听感：以参数正确性为准，未做盲听对比；
- 手势边界（极限缩放、长按拖拽、跨轨框选）：抽测，长尾问题仍可能出现；
- 系统 TTS 被各类第三方应用调用：只在少数阅读类应用上验证过；
- 韵律编辑（句界切分 / 合并、声调核、逐音节长度）：模型与 JSON 往返有单测，但切分后重建的 AudioQuery 是否被 core 接受，只由 `runCatching` 中的 `validate()` 兜住，真机听感尚未验收；
- 歌唱逐音素长度：重采样数学有单测，但 core 是否真把 `Score` 的音符 id 回填到 `FramePhoneme.noteId` 未在真机确认；id 缺失时倍率静默不生效。

## 四、敏感模块清单

| 模块 | 验证状态 |
| --- | --- |
| `VoicevoxEngine`（JNI 边界、串行化） | ✅ 真机朗读与合成通过；native 层本身来自官方 AAR |
| `LocalApiServer`（本地 HTTP 协议解析） | ✅ 自检端点与真实 UtauTTS 联调过；对端明文策略仍需自行放行 |
| `SongRenderer` / `SongExporter`（分段、WAV 头、拼接、MP3） | ✅ 单测 + 真机导出；0.27.0 重写后无已知闪退 |
| `TtsService` / `TtsCompat`（系统朗读入口与握手） | ✅ 真机验证：首选引擎可保存、默认语言状态正确、聆听示例可用（0.42.1 起） |
| `ProjectBinder` / `UstxFile` / `UstFile` / `VvProj`（格式往返） | ✅ 单测覆盖，样本为程序生成 |
| `Prosody.kt`（句界切分 / 合并、声调核、JSON 往返、`.vvproj` query 解析） | ⚠️ 仅单测（13 例）；重建 AudioQuery 的真机听感未验收 |
| `SongPhonemes.kt`（逐音素长度、帧重采样） | ⚠️ 仅单测（8 例）；依赖 core 回填 `FramePhoneme.noteId` |
| `.github/workflows/android.yml`（发布脚本、签名注入） | ✅ CI 实际运行；`apksigner verify` 已核对正式证书 |
| `copyLegalDocs` / `LicenseActivity`（条款随包） | ✅ 自检脚本逐项校验 |

> 标注 ✅ 只代表上述范围内的验证通过，不代表在所有设备上等价；⚠️ 表示只有 JVM 单测，真机验收未完成。

## 五、约束下的取舍

单人维护、无代码评审、无静态分析的仓库，形式化的质量流程可能缺位。本项目的做法是用「披露 + 门禁（能做的部分）+ 默认关闭高危功能 + 明确标注未验证项」承担实质责任，而不是宣称已经做到了全部形式责任。

这是约束下的选择，不是对标准的否定。
