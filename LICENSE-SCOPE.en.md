# License scope

[简体中文](LICENSE-SCOPE.md) · [繁體中文](LICENSE-SCOPE.zh-TW.md) · **English** · [日本語](LICENSE-SCOPE.ja.md) · [한국어](LICENSE-SCOPE.ko.md)

An APK bundles four things from different origins: this project's code, the VOICEVOX CORE binaries, VOICEVOX voice models, and the
Open JTalk dictionary. They are **not** under one license. This page draws the boundaries, so that "this project is MIT" is
never misread as "take the audio and use it commercially however you like".

Full texts are in [`licenses/`](./licenses/); per-component details in
[THIRD-PARTY-NOTICES.en.md](./THIRD-PARTY-NOTICES.en.md).
If the Japanese terms are hard to read, every original has a Chinese/English reference translation — see the index at
[licenses/README.md](./licenses/README.md). Translations are for understanding only; the original still governs.

## 1. This repository's own code

MIT, see [LICENSE](./LICENSE) (Chinese reference translation: [LICENSE.zh-CN.md](./LICENSE.zh-CN.md); the English text prevails). Covers:

- `app/src/main/java/com/styisme/voicevoxport/**` (Kotlin sources)
- `app/src/main/res/**` (layouts, strings in five locales, theme)
- `*.gradle.kts`, `gradle/`, `tools/`
- `README.md`, `docs/`, this file and the other documents

You may use, modify, redistribute and sell it, as long as the copyright and license notice are kept.

## 2. Third-party binaries distributed in the APK

| Component | Version | Terms | MIT? | Full text |
| --- | --- | --- | --- | --- |
| `voicevoxcore-android` (`app/libs/*.aar`) | 0.17.1 | MIT, © 2021 Hiroshiba Kazuyuki | Yes | [`licenses/VOICEVOX-CORE-MIT.txt`](./licenses/VOICEVOX-CORE-MIT.txt) |
| `libvoicevox_onnxruntime.so` | 1.17.3 | VOICEVOX ONNX Runtime terms of use | **No** (based on MIT ONNX Runtime, but the VOICEVOX build adds terms) | [`licenses/VOICEVOX-ONNXRUNTIME-TERMS.txt`](./licenses/VOICEVOX-ONNXRUNTIME-TERMS.txt) |
| Open JTalk dictionary (`assets/dict/`) | 1.11.1 | Modified BSD (3-clause), © 2009 NAIST | No | [`licenses/OPEN-JTALK-DIC-COPYING.txt`](./licenses/OPEN-JTALK-DIC-COPYING.txt) |
| Voice models `0.vvm` / `s0.vvm` | 0.17.1 | VOICEVOX voice model terms of use + per-character terms | **No** | [`licenses/VOICEVOX-VOICE-MODEL-TERMS.txt`](./licenses/VOICEVOX-VOICE-MODEL-TERMS.txt) + [`licenses/ZUNKO-VOICE-TERMS.txt`](./licenses/ZUNKO-VOICE-TERMS.txt) |
| Gson | 2.10.1 | Apache-2.0 | No | Inside the Maven Central artifact |
| AndroidX / Material Components | — | Apache-2.0 | No | Inside Google Maven artifacts |
| jump3r (MP3 encoder, `app/libs/jump3r-1.0.5.jar`) | 1.0.5 | **LGPL-2.1** (pure-Java port of LAME 3.98.4) | **No** | [`licenses/JUMP3R-LGPL-2.1.txt`](./licenses/JUMP3R-LGPL-2.1.txt) |

> ONNX Runtime is easy to mislabel: upstream `microsoft/onnxruntime` is MIT, but VOICEVOX's own `voicevox_onnxruntime`
> release page carries its own "terms of use". Both apply, hence "not MIT" here.

## 3. What the voice models (`.vvm`) allow and do not allow

The "permissions" section of the VOICEVOX voice model terms explicitly allows:

1. Commercial and non-commercial use;
2. **組み込んで再配布** — embedding in an application and redistributing it is permitted, so this repository's CI building an
   APK that contains the models is compliant;
3. Using generated audio under each character's terms;
4. When granting audio usage rights to others, they must also follow clauses 3 and 4.

Prohibited: decompiling/reverse-engineering and publishing the methods; harming the authors or third parties; violating public
order and morals.

**Credit is mandatory**: when you publish audio made with a character, write `VOICEVOX:character`, e.g.
`VOICEVOX:四国めたん`, `VOICEVOX:ずんだもん`, `VOICEVOX:波音リツ`. Character-specific restrictions (some forbid political or
religious use) are in the full text, which is both in this app's "Licenses & credits" page and in
`assets/licenses/voicevox_vvm_TERMS.txt`.

## 4. Samples and converted artifacts

`samples/ustx/*.ustx` are **generated** by `tools/make-test-fixtures.py`: a scale, chords, a multi-track file and a pitch-edit
file. They contain only note positions, pitches and kana lyrics — **no audio and no third-party melody or lyrics** — and are
therefore MIT-licensed like the code.

Projects converted from real songs (which may carry third-party melody and lyric rights) are **not** committed; they stay in
`.samples-private/` locally (gitignored). If you convert your own `.ust` with `tools/ust2ustx.py`, do not commit the output.

## 5. Releases and CI artifacts

APKs produced by GitHub Actions are the complete bundle "code + voice models + dictionary + runtime":

- the code part under MIT;
- the voice models under the VOICEVOX voice model terms (redistribution inside the app is allowed; keep the terms and the
  credit);
- the dictionary under modified BSD (keep `COPYING`, shipped as `assets/dict/COPYING`);
- the three term files under `assets/licenses/` are inside the package and viewable in the "Licenses & credits" page after
  installation.

If you turn this project into a commercial product, note item 3 above: **commercial conditions for the audio** follow the
character terms and are unrelated to this project's MIT code license. If the terms conflict, the original text published by
each rights holder prevails.
