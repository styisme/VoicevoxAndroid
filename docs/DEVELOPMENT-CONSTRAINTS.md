**简体中文** · [English](DEVELOPMENT-CONSTRAINTS.en.md) · [日本語](DEVELOPMENT-CONSTRAINTS.ja.md)

> 采纳自 [styisme/ai-development-guidelines](https://github.com/styisme/ai-development-guidelines) **v1.0.0**（CC BY 4.0）的
> 约束模板，**结构未改**，勾选项与清单按本仓库实际情况填写。

---

# 开发环境约束与诚实声明

本文档说明 VoicevoxAndroid 的实际开发条件与责任边界。写这份东西不是为了免责，而是让接手的贡献者
**一眼看出哪些结论有验证、哪些只是编译通过**。

## 一、开发环境（按实际勾选）

- [x] 有本地 JDK 17 与 Android SDK 34，可本地离线编译（`./gradlew --offline`）
- [x] 有本地 diff 工具，可逐行审阅改动
- [x] 可跑单元测试（当前 10 例：切段时序 4、`.ustx` 解析 5、引擎前置条件 1）
- [ ] 可跑 Android Lint（未接入，CI 里也没有这一步）
- [ ] 走标准 PR 流程（单人仓库，直接推 `main`）
- [ ] 仅靠云端 CI 编译（本地也能编，CI 是第二道门禁）
- [ ] 仅靠移动端开发
- [x] **走直推 `main`（无 PR、无他人 review）**

> 未勾选的条目代表**本仓库没有条件或没有做**，不是"忽略了"。

## 二、实际执行的机制

### 披露

- [x] 提供 [`AI_DISCLOSURE.md`](../AI_DISCLOSURE.md)，说明 AI 参与范围与大致比例
- [x] `README.md`、`CONTRIBUTING.md` 链接本文件与规范
- [x] commit message 标注 `[ai-assisted]`（0.19.1 起）

### 高危功能

- [x] 本地 HTTP API **默认关闭**，需在设置页手动开启并填 token
- [x] 只绑定回环地址（代码里写死 `127.0.0.1`），不对局域网开放
- [ ] 单独的安全文档章节（未写 `SECURITY.md`，相关内容暂时分散在 README 与 `docs/API.md`）
- [x] 开启高危功能需要显式操作（开关 + 端口/token 输入）

### 门禁

- [x] **CI 编译通过才发版**（`.github/workflows/android.yml`：单测 → 文档三语自检 → 许可自检 → 两 ABI 打包 → `zipalign -c`）
- [x] 发布产物有版本号与 tag（`versionCode`/`versionName` + `v*` tag → Release）
- [x] `CHANGELOG.md` 记录每次变更（中/英/日三版）

### 测试

- [ ] **真机测试**（无可用安卓设备）
- [ ] **模拟器测试**（构建环境无 KVM，模拟器起不来）
- [x] **未测试部分如实标注**（见下）

## 三、诚实声明

> **本仓库的代码未经真机测试。** CI 编译通过只代表语法、依赖、打包与许可自检正确，**不代表功能可用**。
> 使用前请自行评估风险。

具体到还没被物理设备验证的部分：

- `MediaPlayer` 边渲染边播、`MediaCodec` 解码导入的音频：只有编译保证；
- 系统 TTS（`TtsService`）被第三方 App 调用：未验证；
- 系统文件选择器（SAF）导出、大文件写入：未验证；
- 手势（钢琴卷缩放、长按拖拽）：未验证；
- **导出唱歌 WAV 偶发闪退尚未定位**：0.19.1 已把崩溃日志落盘并提供「分享诊断日志」，等真实堆栈。

另有一处需要说明：本地 API 的端口与 token 输入框始终可见，但服务本身默认不启动。

## 四、敏感模块清单

| 模块 | 验证状态 |
|---|---|
| `VoicevoxEngine`（JNI 边界、`@Synchronized` 串行化） | ⚠️ 仅 CI 编译，本机无法执行 native |
| `EngineApi` / `EngineApiService`（本地 HTTP 协议解析） | ⚠️ 仅 CI 编译，未连过真实客户端 |
| `SongRenderer` / 导出写入（路径、WAV 头、分段拼接） | ⚠️ 仅 CI + 单测；**导出闪退未定位** |
| `TtsService`（系统朗读入口） | ❌ 未验证 |
| `.github/workflows/android.yml`（发布脚本、签名注入） | ✅ CI 实际运行通过；`apksigner verify` 已验到正式证书 |
| `copyLegalDocs` / `LicenseActivity`（条款随包） | ✅ CI 自检脚本逐项校验 |

> 标注 ❌/⚠️ **不代表不能发布**，但使用前请评估风险。

## 五、我们承认这不完美

形式化的 PR 流程、逐行代码审阅、本地静态分析，单人 + 无真机的仓库里**可能全部缺位**。

我们用「**披露 + 门禁（能做的部分）+ 默认关**」承担实质责任，而不是假装做到了所有形式责任。

这是约束下的选择，不是对标准的否定。
