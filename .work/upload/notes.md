从 0.22.0 之后的四个版本，一次发齐。

本版重点：`.ustx` 导入修好（真正的 OpenUtau 工程终于能读）、`.ust` 老工程导入与多选合并、钢琴帘跟随播放、从左侧起播、一个音符写多个音节（自动拆音）。

| 包 | 说明 |
|---|---|
| arm64-v8a | 真机（绝大多数手机） |
| x86_64 | 模拟器 |

`minSdk 26`（Android 8.0），首次启动会解包 `assets/models/s0.vvm`（124 MB 歌唱模型），需要一点时间。

---

## [0.25.0] - 2026-12-06

### 新增

- **一个音符可以写多个音节（自动拆音）**：音符编辑框里能直接写 `か え る` 这样的多音节，
  保存时自动按音节拆成三个音符、均分原来的时长，除不尽的余量给最后一个音——拆前拆后总时长
  一模一样，后面的音符不会被挤歪。写了没空格的连串假名（`かえる`）也一样按拍拆，
  `きょ / っ / ー` 这类小假名和长音符跟着前一个走，不会被切成半截。
- **菜单「自动拆音」**：选了音符就只拆它，没选就整轨扫一遍，把每个多音节音符都摊开。
  音符短到「每个音不足 1 tick」时跳过（0 长度音符引擎会拒唱），编辑框里保存则直接提示先拉长音符。

### 实现

- `LyricSplit.kt`：`tokens()`（先按半角/全角空格切，只有一个 token 时按拍切假名）、
  `morae()`、`explode()`（均分时长，余量归尾音）。
- 编辑框校验改成**逐音节** `Kana.isSingable`，整串自然就允许空格了。
- 测试 `LyricSplitTest`（5 例）：空格/全角空格、拗音促音长音、单音节原样、总时长守恒、
  过短不拆。

---

## [0.24.0] - 2026-12-06

### 新增

- **从钢琴帘左侧开始播放**：点「播放」不再总是从第 0 tick 起，而是以**画布当前左侧**（键盘右沿对应的
  tick）为起点。改一个尾音、听一遍副歌，滚过去按下就播，不用把前半首重新合成一遍。
  起点若落在某个音符中间，会先退回该音符的音头——窗口切片只保留完整落在窗内的音符，从音符中间切会把
  第一个字整段丢掉。播放头同步跳到起点，状态栏提示「从 1:12.3 开始播放」。
- **菜单「从头播放」**：保留原来的整曲播放，走同一套渲染；分段合成缓存（`RenderCache`）仍按窗命中，
  中途起播能直接复用已经算过的窗。

### 实现

- `PianoRollView.tickAtLeftEdge()`：把私有 `xToTick` 在键盘右沿取值，即 `offsetX / pxPerTick`。
- `SongProject.playbackStartAt(tick)`：起点吸附到音符音头；滚过整首则回落到 0（否则会渲染出一个
  零长度空窗再报 `empty song`）。
- `SongProject.windows(maxFrames, from)` / `SongRenderer.renderSegments(startTick = ...)`：切窗从
  `from` 开始，安全点只取 `>= from` 的那些，窗口依旧首尾相接。
- 测试 `PlaybackStartTest`（3 例）：音头吸附、滚过整曲回落 0、`windows(from)` 起点与接缝、
  空工程不出空窗。

---

## [0.23.0] - 2026-12-06

### 新增

- **`.ust` 导入（UTAU 老工程）**：唱歌页菜单新增「导入 .ust」。UST 没有 position 字段，位置靠每块
  `Length` 顺序累加；`Lyric=R`（有的工具写 `-`）的休止只推进位置、不产音符，导入后自动变成静音；
  `を → お / ゐ → い / ゑ → え` 归一；编码按 BOM → UTF-8 → Shift-JIS 自动降级
  （日文老工程大量是 Shift-JIS）。`PBS/PBW/PBY` 弯音不转，理由和 `tools/ust2ustx.py` 一致。
- **`.ust` 可多选合并**：文件选择器一次挑几个 `.ust`，就按文件名合成几条轨——把
  ミク／雨衣／AI 三个工程并成一首，现在在手机上直接完成，不必先去电脑上转。
- **钢琴帘跟随播放**：播放头跑出视口时画布自动滚过去。横向是翻页式（播放头落到视口左侧 25%，
  不是每 40ms 微调几像素，否则整首歌画面都在抖），纵向跟着当前音符的音高居中，主歌副歌音域
  差得大也不用手动上下找。菜单新增「跟随播放：开/关」，状态存 `ui_prefs`；用户自己拖动画布后
  2.5 秒内不抢滚动（和朗读页 `auto_follow` 同一套手感）。

### 测试

- 新增 `UstFileTest`：位置累加与休止、Shift-JIS、UTF-8 BOM、空工程四个用例。
- 实测三个真实 UST（ミク／雨衣／AI）：472 / 359 / 50 音符、164 BPM、末 tick 181049 / 181732 / 131125，
  与 `tools/ust2ustx.py` 的 PyYAML 直读结果一致。

---

## [0.22.1] - 2026-12-06

### 修复

- **导入真正的 OpenUtau 工程必报 `no note found in .ustx`**：`UstxFile.parse` 原来只认 C# 属性名
  （`voiceParts` / `TrackName` / `trackNo` / `snapFirst`），而 OpenUtau 写盘用的是 snake_case
  （`voice_parts` / `track_name` / `track_no` / `snap_first`），段名对不上，一个声部都建不出来。
  现在键名先去 `_` / 空格再小写比较，两套写法都能读（`normKey`）。
- **`tracks` / `voice_parts` 的列表项顶格时被当成顶层标量吞掉**：顶层 `xxx: value` 分支加了
  「不以 `-` 开头」的判断。这条不修，即使段名认对了，part 与 track 也一个都建不出来，
  轨名还会全变成「無名トラック」。
- **音符里的嵌套列表被误判成音符/声部/轨道**：`phoneme_expressions` 的
  `- {index: 0, abbr: mod, value: 0}`、轨道里的 `voice_color_names: - ""` 现在按缩进归位后直接跳过；
  音符判定也从「缩进 ≥ 首个音符」收紧成「缩进相等」，part 与 track 各自记一个列表项缩进。
- **调音点判定改用 `data:` 的缩进**：`pitch.data` 只认比 `data:` 更深或同层的 `- {x: …}`，
  不再吞掉音符内部其它嵌套列表。

### 修复（导出）

- **导出的 .ustx 在电脑上打开是空工程**：`UstxFile.build()` 改成写 OpenUtau 原版键名
  （`ustx_version` / `track_name` / `voice_parts` / `track_no` / `snap_first`），调音点补上 `shape: io`。
  以前写的是 `ustxVersion` / `TrackName` / `voiceParts`，OpenUtau 全部忽略：轨名空白、声部整段丢失。

### 测试

- 新增样本 `samples/ustx/openutau-0.7.ustx`，由 `tools/make-test-fixtures.py` 生成：照抄 USTX 0.7 的写盘格式
  （snake_case + 列表项顶格 + 音符内嵌套列表 + 轨道内 `- ""` 列表），把上面三个坑一次覆盖。
- `UstxParseTest` 新增 `openUtauDialect`（2 轨、7 + 2 音符、调音点非空、-6 dB / -30 声像、`skipped == 0`）
  与 `buildUsesOpenUtauKeys`（导出必须是 OpenUtau 键名，且能再读回来）。
- 用一份真实工程实测（3 轨、881 音符、164 BPM）：472 / 359 / 50 与 PyYAML 直读一致；导出再导入音符数不变。
