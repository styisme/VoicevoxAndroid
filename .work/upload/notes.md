0.25.1：应用名统一为 **VOICEVOX Mobile**

- 桌面图标下的名字原来是 `VOICEVOX mobile`（小写 m），和站点/仓库写法不一致，现在三种语言都是 **VOICEVOX Mobile**
- README 三语标题从 `VOICEVOX for Android` 改为 `VOICEVOX Mobile`，版本号更新到 0.25.1
- 功能与 0.25.0 完全相同（自动拆音 / 从钢琴帘左侧起播 / .ust 导入 / 钢琴帘跟随），只是名字对齐；已经装了 0.25.0 的话，可以按需要决定是否更新

| 包 | 说明 |
|---|---|
| arm64-v8a | 真机（绝大多数手机） |
| x86_64 | 模拟器 |

首次启动会解包 `assets/models/s0.vvm`（124 MB 歌唱模型），需要一点时间。
