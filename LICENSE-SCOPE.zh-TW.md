# 許可適用範圍

[简体中文](LICENSE-SCOPE.md) · **繁體中文** · [English](LICENSE-SCOPE.en.md) · [日本語](LICENSE-SCOPE.ja.md) · [한국어](LICENSE-SCOPE.ko.md)

一個 APK 裡包含四種不同來源的內容：本專案自己的程式碼、VOICEVOX CORE 的二進位制、VOICEVOX 的音源、
Open JTalk 的詞典。它們**不是**同一個許可，這一頁把邊界劃清楚，避免「本專案是 MIT」被誤讀成
「隨便拿音訊去商用」。

各條款原文見 [`licenses/`](./licenses/)，逐元件說明見 [THIRD-PARTY-NOTICES.md](./THIRD-PARTY-NOTICES.zh-TW.md)。
讀不懂日文條款沒關係：每一份原文旁邊都有中文/英文參考譯本，索引在 [licenses/README.md](./licenses/README.md)，
譯本只幫助理解，效力仍以原文為準。

## 一、本倉庫自己的程式碼

MIT，見 [LICENSE](./LICENSE)（中文參考譯本：[LICENSE.zh-CN.md](./LICENSE.zh-CN.md)，以英文原文為準）。覆蓋：

- `app/src/main/java/com/styisme/voicevoxport/**`（Kotlin 原始碼）
- `app/src/main/res/**`（佈局、五種語言文案、主題）
- `*.gradle.kts`、`gradle/`、`tools/`
- `README.md`、`docs/`、本檔案與其它文件

可以自由使用、修改、再分發、商用，保留版權與許可宣告即可。

## 二、隨 APK 分發的第三方二進位制

| 元件 | 版本 | 適用條款 | 是否 MIT | 條款原文 |
| --- | --- | --- | --- | --- |
| `voicevoxcore-android`（`app/libs/*.aar`） | 0.17.1 | MIT，© 2021 Hiroshiba Kazuyuki | 是 | [`licenses/VOICEVOX-CORE-MIT.txt`](./licenses/VOICEVOX-CORE-MIT.txt) |
| `libvoicevox_onnxruntime.so` | 1.17.3 | VOICEVOX ONNX Runtime 利用規約 | **否**（基於 MIT 的 ONNX Runtime，但 VOICEVOX 自建版另有條款） | [`licenses/VOICEVOX-ONNXRUNTIME-TERMS.txt`](./licenses/VOICEVOX-ONNXRUNTIME-TERMS.txt) |
| Open JTalk 詞典（`assets/dict/`） | 1.11.1 | 修改 BSD（3 條款），© 2009 奈良先端科學技術大學院大學 | 否 | [`licenses/OPEN-JTALK-DIC-COPYING.txt`](./licenses/OPEN-JTALK-DIC-COPYING.txt) |
| 音源 `0.vvm` / `s0.vvm` | 0.17.1 | VOICEVOX 音聲モデル利用規約 + 各角色條款 | **否** | [`licenses/VOICEVOX-VOICE-MODEL-TERMS.txt`](./licenses/VOICEVOX-VOICE-MODEL-TERMS.txt) + [`licenses/ZUNKO-VOICE-TERMS.txt`](./licenses/ZUNKO-VOICE-TERMS.txt) |
| Gson | 2.10.1 | Apache-2.0 | 否 | Maven Central 包內 |
| AndroidX / Material Components | — | Apache-2.0 | 否 | Google Maven 包內 |
| jump3r（MP3 編碼器，`app/libs/jump3r-1.0.5.jar`） | 1.0.5 | **LGPL-2.1**（LAME 3.98.4 的純 Java 移植） | **否** | [`licenses/JUMP3R-LGPL-2.1.txt`](./licenses/JUMP3R-LGPL-2.1.txt) |

> ONNX Runtime 這一項容易寫錯：上游 `microsoft/onnxruntime` 是 MIT，但 VOICEVOX 自建的
> `voicevox_onnxruntime` 釋出頁附帶的是自己的「利用規約」，兩個都要遵守，所以本表按「非 MIT」標註。

## 三、音源（`.vvm`）能做什麼、不能做什麼

VOICEVOX 音聲モデル利用規約的「許諾內容」明確允許：

1. 商用、非商用均可使用；
2. **組み込んで再配布**——寫進應用裡再分發是被允許的，所以本倉庫的 CI 打包帶音源的 APK 不違規；
3. 生成的音訊按各角色條款使用；
4. 把音訊使用權轉授他人時，必須讓對方也遵守第 3、4 條。

禁止：反編譯/逆向並公開其方法；損害作者或第三方；違反公序良俗。

**署名是硬要求**：使用了某個角色的音源，公開音訊時要寫 `VOICEVOX:角色名`，
例如 `VOICEVOX:四國めたん`、`VOICEVOX:ずんだもん`、`VOICEVOX:波音リツ`。
各角色的附加限制（如部分角色禁止政治/宗教用途）見條款原文，本 App 的「關於」頁與
`assets/licenses/voicevox_vvm_TERMS.txt` 裡都有全文。

## 四、樣本與轉換產物

`samples/ustx/*.ustx` 由 `tools/make-test-fixtures.py` **生成**：音階、和絃、多軌與調音點各一份，
只有音符位置、音高與假名歌詞，**不含音訊，也不含任何他人作品的旋律或歌詞**，因此與程式碼一樣按 MIT 授權。

真實歌曲轉換出來的工程（含原曲旋律與歌詞，可能涉及第三方著作權）**不進倉庫**，
本地留在 `.samples-private/`（已在 `.gitignore` 裡）；用 `tools/ust2ustx.py` 轉換自己的 `.ust` 時，
產物請不要提交。

## 五、 Releases 與 CI 產物

GitHub Actions 打出來的 APK 是「程式碼 + 音源 + 詞典 + 執行時」的完整包：

- 程式碼部分按 MIT；
- 音源按 VOICEVOX 音聲モデル利用規約（允許隨 App 再分發，需保留條款與署名）；
- 詞典按修改 BSD（需保留 COPYING，已隨包放在 `assets/dict/COPYING`）；
- 包內同時帶上 `assets/licenses/` 下三份條款原文，安裝後可在「關於」頁檢視。

如果你要把本專案改成商用產品，注意上面第 3 項：**音訊**的商用條件按角色條款走，
與本專案程式碼的 MIT 無關。條款之間若有衝突，以各權利者公佈的原文為準。
