**简体中文** · [English](AI_DISCLOSURE.en.md) · [日本語](AI_DISCLOSURE.ja.md)

> 最后更新：2026-12-06（版本 0.20.0）。参与范围或风险发生实质变化时同步更新本文件。
> 规范依据：[AI 开发规范](docs/AI-DEVELOPMENT-GUIDELINES.md)（v1.0.0）｜环境限制：[开发环境约束](docs/DEVELOPMENT-CONSTRAINTS.md)

# AI 参与声明

本项目（VoicevoxAndroid，VOICEVOX CORE 0.17.1 的安卓移植）在开发过程中使用了大型语言模型。

**核心表述：约 95% 的代码由 AI 直接生成；人负责产品定义、验收判断、构建排错、文档口径与发布决策。**

比例是按行估算的保守值，不是精确统计。刻意不说「100% AI 生成」：v1.0.0 里的每个版本号、每个实测结论、
每次"这样不行换那样"的判断，都是人在承担。

## AI 参与的部分

- `app/src/main/java/com/styisme/voicevoxport/**`：几乎全部 Kotlin 代码（引擎封装、系统 TTS 服务、聊天页、
  钢琴卷、多轨工程、渲染与混音、本地 HTTP 双协议、声库下载、许可页）
- `app/src/main/res/**`：布局、主题、三语文案初稿
- `tools/**`：资产拉取、UST→USTX 转换、许可自检、文档三语自检脚本
- `docs/**`、`README*`、`CHANGELOG*`、`licenses/*` 的**译本**：初稿与结构化整理
- `.github/workflows/android.yml`：CI 流程初稿

## 人做的部分

- 需求与边界：哪些功能要、哪些明确不做（例如否决「本 App 做成 UtauTTS 客户端」「0.6.0 聊天气泡流」）
- 构建排错：JNI/ABI、ORT 窗口、`TMPDIR`、`assets.srcDir(Provider)` 不进包等坑，是人在真机构建里踩出来的
- 实测与数据：`frame_length`=256 采样@24k、4096 帧内存量级、`Score` 首尾必须休止、`.ustx` 字段真实结构
- 验收：每个版本是否可发布、许可是否合规、文档口径是否夸大了能力
- 发布：版本号、tag、Release 说明、「未经真机测试」这类结论的写法

## 已知限制

1. **未经真机测试**：没有可用安卓设备，也没有 KVM（详见 [开发环境约束](docs/DEVELOPMENT-CONSTRAINTS.md)）。
   `MediaPlayer` 边渲染边播、`MediaCodec` 解码、系统 TTS 被调用、SAF 导出、手势均只有编译保证。
2. **导出唱歌 WAV 的偶发闪退未定位**：0.19.1 已落盘崩溃日志并提供「分享诊断日志」，等真实堆栈。
3. **样本已换成程序生成的音阶/和弦**：早期用真实歌曲转换的工程已移出仓库（本地 `.samples-private/`），
   公开仓库不再包含他人作品的旋律或歌词。
4. **签名密钥只有一份**：发布用 keystore 由维护者单独保管（不进仓库），口令只存在 GitHub secrets 与本机。
   一旦丢失，后续正式版无法覆盖安装，只能换包名或让用户卸载重装——这是单维护者项目的真实单点风险。
5. **AI 生成的文档可能仍有偏差**：版本号、链接、分支名已人工核对，但不排除遗漏；发现即以代码为准并提 issue。

## 许可

本项目代码以 [MIT](LICENSE) 发布，边界见 [LICENSE-SCOPE.md](LICENSE-SCOPE.md)；APK 内的 VOICEVOX 音源、
VOICEVOX ONNX Runtime、Open JTalk 词典**不受 MIT 覆盖**，各自遵循原厂条款（参考译本见 [licenses/README.md](licenses/README.md)）。
本声明本身以 CC BY 4.0 提供，可自由引用。
