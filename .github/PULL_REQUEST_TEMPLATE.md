## 这次改了什么

<!-- 一句话说明问题与做法。-->

## AI 参与（[AI 开发规范](https://github.com/styisme/VoicevoxAndroid/blob/main/docs/AI-DEVELOPMENT-GUIDELINES.md) 第 3、5 条）

- [ ] **已声明 AI 参与范围**：在本段说明哪些文件/函数由 AI 生成、哪些由人改写（"全是 AI 写的"也要写）
- [ ] **已在目标平台编译通过**：贴出 `./gradlew :app:assembleDebug` 或 CI run 链接
- [ ] **安全敏感代码已逐行人工审阅**：涉及 JNI 边界、本地 HTTP 协议解析、路径/文件写入、CI 密钥与发布脚本时必勾；
      未涉及的 PR 写 `N/A`

## 验证

- [ ] 单元测试：`./gradlew :app:testDebugUnitTest`
- [ ] 文档五语自检（含版本、`versionCode` 与用例数一致）：`bash tools/check-docs.sh`
- [ ] 许可自检（改了依赖或资产时）：`bash tools/check-legal.sh <apk>`
- [ ] 真机 / 模拟器验证：**没有条件就写「未验证」**，不要留空（见 [开发环境约束](https://github.com/styisme/VoicevoxAndroid/blob/main/docs/DEVELOPMENT-CONSTRAINTS.md)）

## 影响面

- [ ] 改了缓存键 / 工程文件格式 / API 协议（会影响到已有工程和外部客户端）
- [ ] 新增第三方依赖或资产，并已把条款补进 `licenses/` 与 `THIRD-PARTY-NOTICES.md`
- [ ] 更新了 `AI_DISCLOSURE.md`（AI 参与范围或风险有实质变化时）
