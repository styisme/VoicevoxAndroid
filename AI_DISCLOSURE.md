**简体中文** · [繁體中文](AI_DISCLOSURE.zh-TW.md) · [English](AI_DISCLOSURE.en.md) · [日本語](AI_DISCLOSURE.ja.md) · [한국어](AI_DISCLOSURE.ko.md)

> 最后更新：2026-12-11（版本 0.45.1）。参与范围或风险发生实质变化时同步更新本文件。
> 规范依据：[AI 开发规范](docs/AI-DEVELOPMENT-GUIDELINES.md)（v1.0.0）｜环境与验证边界：[开发环境约束](docs/DEVELOPMENT-CONSTRAINTS.md)

# AI 参与声明

本项目（VoicevoxAndroid，VOICEVOX CORE 0.17.1 的 Android 移植）在开发过程中使用了大型语言模型。

**核心表述：约 95% 的代码由 AI 直接生成；人负责产品定义、验收判断、构建排错、文档口径与发布决策。**

比例是按行估算的保守值，不是精确统计。刻意不说「100% AI 生成」：每个版本号、每条实测结论、每次「这样不行换那样」的判断，都由人承担。

## AI 参与的部分

- `app/src/main/java/com/styisme/voicevoxport/**`：几乎全部 Kotlin 代码（引擎封装、系统 TTS 服务与握手、对话页、钢琴卷帘、多轨工程、渲染与混音、本地 HTTP 服务、声库下载、格式读写、许可页、引导流程）
- `app/src/main/res/**`：布局、主题、多语言文案初稿（简体中文 / 繁體中文 / 英 / 日 / 韩）
- `tools/**`：资产拉取、UST→USTX 转换、中文读音表生成、许可自检、文档三语自检脚本
- `docs/**`、`README*`、`CHANGELOG*`、`licenses/*` 的译文：初稿与结构化整理
- `.github/workflows/android.yml`：CI 流程初稿

## 人做的部分

- 需求与边界：哪些功能要、哪些明确不做（例如否决「本 App 做成 UtauTTS 客户端」「聊天气泡式对话页」）
- 构建排错：JNI / ABI、ORT 版本窗口、`TMPDIR`、`assets.srcDir(Provider)` 不进包等坑
- 实测与数据：帧长 256 采样 @ 24 kHz、4096 帧的内存量级、乐谱首尾必须休止、`.ustx` 字段的真实结构、系统把 ISO3 国家码传给引擎
- 验收：每个版本是否可发布、许可是否合规、文档口径是否夸大了能力
- 发布：版本号、tag、Release 说明，以及「实验性」「未验证」这类表述的分寸

## 已知限制

1. **真机覆盖面有限**：维护者在 MIUI / HyperOS 的一台设备上验收，没有多 ROM、多设备矩阵；`MediaCodec` 解码、SAF 导出到第三方提供方、手势边界只做抽测。
2. **听感缺少系统评测**：中文四声语调、调音铅笔、多轨混音以数值与抽样主观判断为准，没有盲听对比与标注语料。
3. **签名密钥只有一份**：发布用 keystore 由维护者单独保管（不进仓库），口令只存在 GitHub secrets 与本机。一旦丢失，后续正式版无法覆盖安装，只能换包名或让用户卸载重装——这是单维护者项目的真实单点风险。
4. **公开样本是程序生成的**：早期用真实歌曲转换的工程已移出仓库（本地 `.samples-private/`），公开仓库不含他人作品的旋律或歌词。
5. **AI 生成的文档可能有偏差**：版本号、链接、分支名已人工核对，但不排除遗漏；发现即以代码为准并提 issue。

## 许可

代码以 [MIT](LICENSE) 发布，边界见 [LICENSE-SCOPE.md](LICENSE-SCOPE.md)；APK 内的 VOICEVOX 音源、VOICEVOX ONNX Runtime、Open JTalk 词典不受 MIT 覆盖，各自遵循原厂条款（参考译本见 [licenses/README.md](licenses/README.md)）。本声明本身以 CC BY 4.0 提供，可自由引用。
