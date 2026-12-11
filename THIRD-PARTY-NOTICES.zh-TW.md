# 第三方元件與許可

[简体中文](THIRD-PARTY-NOTICES.md) · **繁體中文** · [English](THIRD-PARTY-NOTICES.en.md) · [日本語](THIRD-PARTY-NOTICES.ja.md) · [한국어](THIRD-PARTY-NOTICES.ko.md)

本倉庫只包含**原始碼與 Gradle/AAR 依賴**。執行時需要的大塊二進位制資產（音源、詞典）由
`tools/fetch-assets.sh` 從上游官方 release 拉取，不進 git——單檔案超過 GitHub 100 MB 上限，
也便於跟隨上游版本。

許可邊界（哪部分 MIT、哪部分不是）見 [LICENSE-SCOPE.md](./LICENSE-SCOPE.zh-TW.md)，條款原文見 [`licenses/`](./licenses/)。
每份原文都配了中文/英文參考譯本，從 [licenses/README.md](./licenses/README.md) 進入；譯本是讀懂用的，效力以原文為準。

## 隨 APK 分發的元件

| 元件 | 版本 | 許可 | 來源 |
| --- | --- | --- | --- |
| VOICEVOX CORE (`voicevoxcore-android`) | 0.17.1 | MIT（© 2021 Hiroshiba Kazuyuki） | `app/libs/voicevoxcore-android-0.17.1.aar`，[VOICEVOX/voicevox_core](https://github.com/VOICEVOX/voicevox_core) |
| voicevox_onnxruntime | 1.17.3 | **VOICEVOX ONNX Runtime 利用規約**（基於 MIT 的 ONNX Runtime，但釋出版另附條款） | `app/src/main/jniLibs/*/libvoicevox_onnxruntime.so`，[VOICEVOX/onnxruntime-builder](https://github.com/VOICEVOX/onnxruntime-builder) |
| Open JTalk 詞典 | 1.11.1 | 修改 BSD 3 條款（© 2009 奈良先端科學技術大學院大學） | `app/src/main/assets/dict/`，包內自帶 `COPYING` |
| VOICEVOX 音源（`0.vvm` / `s0.vvm`） | 0.17.1 | VOICEVOX 音聲モデル利用規約 + 各角色條款 | [VOICEVOX/voicevox_vvm](https://github.com/VOICEVOX/voicevox_vvm) releases，全文見 `app/src/main/assets/licenses/voicevox_vvm_TERMS.txt` |
| ずん子系音源の利用規約 | 2026-12-06 取得 | ずんだもん等 9 角色的本體條款（SSS／ずん子企劃，日本法） | <https://zunko.jp/con_ongen_kiyaku.html>，全文見 `app/src/main/assets/licenses/ZUNKO-VOICE-TERMS.txt` |
| Gson | 2.10.1 | Apache-2.0 | Maven Central |
| AndroidX / Material Components | core-ktx 1.13.1 / appcompat 1.7.0 / material 1.12.0 / constraintlayout 2.1.4 | Apache-2.0 | Google Maven |
| Kotlin 標準庫 / kotlinx-coroutines | 1.9.24 / 1.8.1 | Apache-2.0 | Maven Central |
| jump3r（MP3 編碼器） | 1.0.5 | **LGPL-2.1**（LAME 3.98.4 的純 Java 移植） | `app/libs/jump3r-1.0.5.jar`，[Sciss/jump3r](https://github.com/Sciss/jump3r) / [Maven Central](https://repo1.maven.org/maven2/de/sciss/jump3r/1.0.5/jump3r-1.0.5.jar)，條款原文 `licenses/JUMP3R-LGPL-2.1.txt`（包內 `assets/legal/licenses/`） |

> `jump3r` 是**唯一一個 LGPL 元件**。用法是把官方 jar 原樣列進 `app/libs/` 編譯進 APK，
> **沒有改過一行位元組碼**；jar 與原始碼都能從上面兩個地址原樣取得，任何人都可以用同版本 jar
> 重新建置、替換後重新打包。App 內「許可與署名」頁有 LGPL-2.1 全文。
> 它只出現在「唱歌 → 匯出 MP3」這條路徑上；匯出 WAV 不經過它。

> `0.vvm` / `s0.vvm` 是**音源**。VOICEVOX 音聲モデル利用規約允許「組み込んで再配布」——
> 把音源打進 APK 分發是被許可的，但必須保留條款原文、並在公開音訊時署名 `VOICEVOX:角色名`。
> 各角色的附加限制（政治、宗教、誹謗等）見條款原文，與本專案程式碼的 MIT 無關。
> `voicevox_vvm_TERMS.txt` 的每個角色節只寫「詳細請看 zunko.jp」並給出連結，因此本倉庫把該頁正文
> （`ZUNKO-VOICE-TERMS.txt`）也一併隨包，離線也能讀到真正的條件——否則等於只給了目錄沒給條文。

## 只在開發/建置時使用的元件

| 元件 | 許可 | 用途 |
| --- | --- | --- |
| Gradle / AGP / Kotlin 編譯器 | Apache-2.0 | 建置 |
| JUnit 4 | EPL-1.0 | `app/src/test` 單元測試 |
| `tools/ust2ustx.py` 所用 Python 標準庫 | PSF-2.0 | UST→USTX 轉換 |

## 樣本

`samples/ustx/` 裡的 `.ustx` 由使用者提供的 `.ust` 轉換而來（`tools/ust2ustx.py`），只含音符位置、
音高與假名歌詞，不含音訊。若要公開發布，請自行確認原曲的版權；這部分不隨本專案 MIT 授權。

## 本專案的許可

程式碼採用 **MIT**，見 [LICENSE](./LICENSE)。分發時請保留：

- `LICENSE`、`LICENSE-SCOPE.md`、`THIRD-PARTY-NOTICES.md`
- `licenses/` 下四份條款原文
- APK 內 `assets/licenses/` 與 `assets/dict/COPYING`

上游若是透過 issue/PR 貢獻的程式碼，預設按 MIT 合併；如不同意請在 PR 裡提前說明。
