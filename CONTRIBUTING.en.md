# Contributing

[简体中文](CONTRIBUTING.md) · [繁體中文](CONTRIBUTING.zh-TW.md) · **English** · [日本語](CONTRIBUTING.ja.md) · [한국어](CONTRIBUTING.ko.md)

Please read these conventions before submitting. The hard parts of this project are the JNI boundary, model lifecycle
and the audio timeline rather than the UI layer; aligning on these constraints first avoids most rework.

## Development environment

| Component | Version |
| --- | --- |
| JDK | 17 (`jvmTarget = 17`, required by AGP 8.5.2) |
| Gradle | 8.7+ (wrapper included, just use `./gradlew`) |
| Android SDK | 34 (Build-Tools 34.0.0; it builds **without** android-35) |
| Kotlin | 1.9.24 |
| NDK | not needed — all native code is inside the official AAR / prebuilt `.so` |

Put `sdk.dir` in `local.properties` (gitignored); CI uses `ANDROID_HOME`.

## Build

The shortest path (details in [README "Building"](README.en.md#building)):

```bash
tools/fetch-assets.sh                       # dictionary + voice models + onnxruntime (~440 MB)
./gradlew --no-daemon :app:assembleDebug    # output app/build/outputs/apk/debug/app-<abi>-debug.apk
./gradlew --no-daemon :app:testDebugUnitTest
```

The repository does **not** contain `app/src/main/assets/models/`, `app/src/main/assets/dict/`, `dist/` or any APK — please do
not submit them in a PR (`.gitignore` already blocks them).

## Only one copy of the legal texts

`LICENSE`, `LICENSE-SCOPE.md` and `THIRD-PARTY-NOTICES.md` are maintained only in the repository root; at build time
`copyLegalDocs` copies them into `assets/legal/` for the in-app "Licenses & credits" page.
**Do not** create another copy under `app/src/main/assets/`; change the terms only in the root, then run
`tools/check-legal.sh <apk>` to confirm they really landed in the package.

## Documentation in five languages

Every public document exists five times, with Chinese as the default filename:

| Document | 简体中文 | 繁體中文 | English | 日本語 | 한국어 |
| --- | --- | --- | --- | --- | --- |
| README | `README.md` | `README.zh-TW.md` | `README.en.md` | `README.ja.md` | `README.ko.md` |
| CHANGELOG | `CHANGELOG.md` | `CHANGELOG.zh-TW.md` | `CHANGELOG.en.md` | `CHANGELOG.ja.md` | `CHANGELOG.ko.md` |
| CONTRIBUTING | `CONTRIBUTING.md` | `CONTRIBUTING.zh-TW.md` | `CONTRIBUTING.en.md` | `CONTRIBUTING.ja.md` | `CONTRIBUTING.ko.md` |
| License scope | `LICENSE-SCOPE.md` | `.zh-TW.md` | `.en.md` | `.ja.md` | `.ko.md` |
| Third-party | `THIRD-PARTY-NOTICES.md` | `.zh-TW.md` | `.en.md` | `.ja.md` | `.ko.md` |
| Local API | `docs/API.md` | `docs/API.zh-TW.md` | `docs/API.en.md` | `docs/API.ja.md` | `docs/API.ko.md` |
| AI disclosure | `AI_DISCLOSURE.md` | `.zh-TW.md` | `.en.md` | `.ja.md` | `.ko.md` |
| AI guidelines (adopted copy) | `docs/AI-DEVELOPMENT-GUIDELINES.md` | `.zh-TW.md` | `.en.md` | `.ja.md` | `.ko.md` |
| Development constraints | `docs/DEVELOPMENT-CONSTRAINTS.md` | `.zh-TW.md` | `.en.md` | `.ja.md` | `.ko.md` |

Three hard rules:

1. **Change one, change five**: touching a single language counts as a half-finished PR; the CI step
   `Check docs in five languages` fails on structural problems;
2. **Switcher line**: directly below the H1, one line with links to the other four versions, using relative paths
   (see the top of this file for the shape);
3. **`LICENSE` is the exception**: only the English MIT text is legally effective; `LICENSE.zh-CN.md` / `LICENSE.ja.md` are
   reference translations and must state at the top that the English original prevails.

Run `bash tools/check-docs.sh` locally before pushing (it checks the five files exist, that the switcher lines link the other
four siblings, that the Japanese files contain no Simplified Chinese wording, and that all five languages agree on the
version badge, `versionCode` and unit-test count with `app/build.gradle.kts` and the actual test run). When you add a document, register its
basename in the `DOC_BASES` array of `tools/check-docs.sh`, otherwise the check will not cover it.

## Code conventions

- One Activity, one job: conversation, settings, voicebanks and singing are independent; shared logic lives in
  `VoicevoxEngine` / `SongRenderer`;
- **All engine calls must be serialized**: every `VoicevoxEngine` method is `@Synchronized`; new methods must follow suit, the
  underlying `Synthesizer` is not thread-safe;
- Long tasks run only on `worker` (single-threaded Executor), UI updates via `ui.post`; `renderToken` increments cancel work;
- Every user-visible string goes into `strings.xml` in **all five locales** (`values/` English, `values-zh-rCN/` Simplified,
  `values-zh-rTW/` Traditional, `values-ja/` Japanese, `values-ko/` Korean); no hard-coding; a missing entry falls back to English silently;
- Colors and spacing come from theme attributes (`?attr/colorSurface`, `?attr/colorPrimary`), never hard-coded values;
- Comments explain "why", not "what"; anything touching the audio timeline must state its unit (tick / frame / sample);
- Pure logic (chunking, import/export, cache keys) should live in unit-testable classes with cases in `app/src/test`.

## Three iron rules of the audio timeline

Pitfalls already paid for; new code must respect them:

1. **Tick is the only time base** (1 beat = `tpq` ticks); never use seconds as an intermediate quantity;
2. Chunk 0 of `SongScore.chunks()` starts at tick 0 and every later chunk starts at the previous chunk's end — otherwise the
   intro and inter-chunk rests get eaten (fixed in 0.18.1);
3. The engine requires rests at both ends of a score; `toEngineScore()` fills them in. Do not bypass it and hand-build a
   `Score`.

## Commit messages

Conventional Commits, with the motivation and how it was verified in the body:

```
feat(api): add /sing_frame_f0 and /sing_frame_volume
fix(export): keep the intro silence on export
docs: add LICENSE-SCOPE and licenses/
```

One commit does one thing; formatting/reordering must not be mixed into a feature commit.

## Pull Request

Please include:

1. **Motivation**: what problem, and why this approach;
2. **Blast radius**: does it change cache keys, score structures or the API protocol (which affects installed users);
3. **Verification**: which commands and unit tests you ran; if not verified on a device, say "not verified" explicitly;
4. **Five-locale check**: are new strings present in en / zh-rCN / zh-rTW / ja / ko;
5. **Licensing**: when adding third-party code/models/fonts, also add terms to `THIRD-PARTY-NOTICES.md` and `licenses/`.

## About AI-generated code

This project uses a lot of AI assistance. That is not forbidden, but it requires **disclosure and accountability**:

- state in the PR description which parts were AI-generated and whether you reviewed them line by line;
- AI-generated code must pass `:app:testDebugUnitTest` and `:app:assembleDebug`;
- do not submit JNI/concurrency/audio-timeline code that "looks like it runs" but was never verified;
- follow the [AI development guidelines](https://github.com/styisme/ai-development-guidelines).

## Reporting issues

Include: device model / Android version / ABI, APK version (visible in the "Licenses & credits" page), reproduction steps, and
the relevant `adb logcat` excerpts for `voicevox`, `SongRenderer` and `AndroidRuntime` (if any). For synthesis issues, state
which `.vvm`, which styleId, whether multi-track, and whether WAV export was involved.
