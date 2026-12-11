# Third-party components and licenses

[简体中文](THIRD-PARTY-NOTICES.md) · [繁體中文](THIRD-PARTY-NOTICES.zh-TW.md) · **English** · [日本語](THIRD-PARTY-NOTICES.ja.md) · [한국어](THIRD-PARTY-NOTICES.ko.md)

This repository contains **source code plus Gradle/AAR dependencies only**. The large binary assets needed at runtime (voice
models, dictionary) are fetched by `tools/fetch-assets.sh` from upstream official releases and are not committed — single files
exceed GitHub's 100 MB limit, and it also keeps versions aligned with upstream.

License boundaries (which part is MIT, which is not) are in [LICENSE-SCOPE.en.md](./LICENSE-SCOPE.en.md); full texts are in
[`licenses/`](./licenses/). Each of the four originals comes with a Chinese/English reference translation; start from
[licenses/README.md](./licenses/README.md). Translations are for reading only — the original governs.

## Components distributed inside the APK

| Component | Version | License | Source |
| --- | --- | --- | --- |
| VOICEVOX CORE (`voicevoxcore-android`) | 0.17.1 | MIT (© 2021 Hiroshiba Kazuyuki) | `app/libs/voicevoxcore-android-0.17.1.aar`, [VOICEVOX/voicevox_core](https://github.com/VOICEVOX/voicevox_core) |
| voicevox_onnxruntime | 1.17.3 | **VOICEVOX ONNX Runtime terms of use** (based on MIT ONNX Runtime, but the release adds terms) | `app/src/main/jniLibs/*/libvoicevox_onnxruntime.so`, [VOICEVOX/onnxruntime-builder](https://github.com/VOICEVOX/onnxruntime-builder) |
| Open JTalk dictionary | 1.11.1 | Modified BSD 3-clause (© 2009 NAIST) | `app/src/main/assets/dict/`, ships `COPYING` |
| VOICEVOX voice models (`0.vvm` / `s0.vvm`) | 0.17.1 | VOICEVOX voice model terms of use + per-character terms | [VOICEVOX/voicevox_vvm](https://github.com/VOICEVOX/voicevox_vvm) releases; full text at `app/src/main/assets/licenses/voicevox_vvm_TERMS.txt` |
| Zunko-family voice source terms | retrieved 2026-12-06 | the governing terms for Zundamon and eight more (SSS / Tohoku Zunko Project, Japanese law) | <https://zunko.jp/con_ongen_kiyaku.html>; full text at `app/src/main/assets/licenses/ZUNKO-VOICE-TERMS.txt` |
| Gson | 2.10.1 | Apache-2.0 | Maven Central |
| AndroidX / Material Components | core-ktx 1.13.1 / appcompat 1.7.0 / material 1.12.0 / constraintlayout 2.1.4 | Apache-2.0 | Google Maven |
| Kotlin standard library / kotlinx-coroutines | 1.9.24 / 1.8.1 | Apache-2.0 | Maven Central |
| jump3r (MP3 encoder) | 1.0.5 | **LGPL-2.1** (pure-Java port of LAME 3.98.4) | `app/libs/jump3r-1.0.5.jar`, [Sciss/jump3r](https://github.com/Sciss/jump3r) / [Maven Central](https://repo1.maven.org/maven2/de/sciss/jump3r/1.0.5/jump3r-1.0.5.jar); license text in `licenses/JUMP3R-LGPL-2.1.txt` (in-APK at `assets/legal/licenses/`) |

> `jump3r` is the **only LGPL component**. It is used by putting the official jar into `app/libs/` and compiling it
> into the APK, **without modifying a single byte of bytecode**. Both jar and source are available unchanged from the
> two links above, so anyone can rebuild against the same version, swap it and repackage. The in-app
> "Licenses & credits" page carries the full LGPL-2.1 text. It is only on the "Sing → Export MP3" path;
> exporting WAV never touches it.

> `0.vvm` / `s0.vvm` are **voice models**. The VOICEVOX voice model terms allow "組み込んで再配布" — shipping them inside an APK is
> permitted, but the term text must be kept and published audio must credit `VOICEVOX:character`. Character-specific
> restrictions (politics, religion, defamation, etc.) are in the full text and unrelated to this project's MIT code license.

## Components used only for development/build

| Component | License | Purpose |
| --- | --- | --- |
| Gradle / AGP / Kotlin compiler | Apache-2.0 | Build |
| JUnit 4 | EPL-1.0 | Unit tests in `app/src/test` |
| Python standard library used by `tools/ust2ustx.py` | PSF-2.0 | UST→USTX conversion |

## Samples

The `.ustx` files in `samples/ustx/` were converted from user-supplied `.ust` files (`tools/ust2ustx.py`) and contain only note
positions, pitches and kana lyrics — no audio. If you publish them, verify the original song's copyright yourself; this part is
not covered by this project's MIT license.

## This project's license

The code is **MIT**, see [LICENSE](./LICENSE). When redistributing, keep:

- `LICENSE`, `LICENSE-SCOPE.md`, `THIRD-PARTY-NOTICES.md`
- the four term files under `licenses/`
- `assets/licenses/` and `assets/dict/COPYING` inside the APK

Contributions sent via issues/PRs are merged under MIT by default; say so in the PR if you disagree.
