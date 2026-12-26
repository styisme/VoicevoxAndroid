[简体中文](DEVELOPMENT-CONSTRAINTS.md) · [繁體中文](DEVELOPMENT-CONSTRAINTS.zh-TW.md) · **English** · [日本語](DEVELOPMENT-CONSTRAINTS.ja.md) · [한국어](DEVELOPMENT-CONSTRAINTS.ko.md)

> Constraint template adopted from [styisme/ai-development-guidelines](https://github.com/styisme/ai-development-guidelines)
> **v1.0.0** (CC BY 4.0). The structure is unchanged; the checkboxes and the module list are filled in for this
> repository.

---

# Development constraints and verification boundaries

This document states the actual development conditions, the verification methods and the responsibility boundaries of VoicevoxAndroid, so that whoever picks the project up can see at a glance which conclusions rest on measurements and which only on a compile or a unit test.

## 1. Environment

- [x] Local JDK 17 and Android SDK 34, offline builds (`./gradlew --offline`)
- [x] Local diff tools for line-by-line review
- [x] Unit tests runnable (217 cases, 0 failures, as of 0.47.12)
- [ ] Android Lint not wired in, not part of CI
- [ ] No pull-request flow: solo repository, direct pushes to `main`
- [ ] Builds do not rely on cloud CI alone (local builds work; CI is a second gate)
- [ ] Not mobile-only development (a desktop JVM is used for offline verification)

## 2. What is actually enforced

### Disclosure

- [x] [`AI_DISCLOSURE.md`](../AI_DISCLOSURE.md) states the scope and rough proportion of AI involvement
- [x] `README.md` and `CONTRIBUTING.md` link to this file and to the guidelines
- [x] Commit messages carry `[ai-assisted]` (since 0.19.1)

### High-risk features

- [x] The local HTTP API is off by default and must be enabled in settings, with an optional token
- [x] It binds the loopback address only (`127.0.0.1` is hardcoded); nothing is exposed to the LAN
- [ ] No standalone `SECURITY.md`; security notes are spread across the README and `docs/API.md`
- [x] Enabling a high-risk feature requires explicit action (toggle plus port / token entry)

### Gates

- [x] Nothing ships without CI: `.github/workflows/android.yml` runs unit tests → five-language docs check → license check → both ABI builds → `zipalign -c`
- [x] Artifacts carry a version and a tag (`versionCode` / `versionName` plus `v*` tag → Release)
- [x] `CHANGELOG.md` records every change, kept in sync across Chinese, English and Japanese

### Verification methods

- [x] Real-device verification: the maintainer installs every build on a MIUI / HyperOS phone, covering the main screen, conversation reading, settings and the system TTS handshake
- [x] Desktop JVM verification: synthesis parameters, segment joining, tuning and Chinese tone numbers are exercised through the same logic on the JVM
- [x] Unit tests cover parsing, chunking, caching, the handshake and format round-trips
- [ ] No systematic listening comparisons, no multi-device matrix, no automated UI tests

## 3. Verification boundaries

> A green CI run means the syntax, dependencies, packaging and license checks pass; passing on a real device means this build works in the maintainer's hands. Neither covers every ROM, every device or every usage path.

Specifically, the following still lack broad physical-device verification:

- Audio imported through `MediaCodec`: depends on the device decoder and has only been spot-checked on individual models;
- SAF export with large files and third-party document providers (cloud drives, file managers): spot-checked, not guaranteed for every implementation;
- Multi-track mixing and MP3 encoding: judged by parameter correctness, not by blind listening;
- Gesture edge cases (extreme zoom, long-press dragging, cross-track selection): spot-checked, long-tail issues may remain;
- System TTS being called by third-party apps: verified on a few reading apps only;
- Prosody editing (phrase split / merge, accent nucleus, per-mora lengths): the model and its JSON round-trip are unit-tested, but whether core accepts the rebuilt AudioQuery after a split is only guarded by a `runCatching` validation — listening checks on device are still pending;
- Per-phoneme singing lengths: the resampling maths is unit-tested, but whether core actually copies the `Score` note id into `FramePhoneme.noteId` has not been confirmed on a device; where the id is missing the multiplier silently does nothing.

## 4. Sensitive modules

| Module | Verification |
| --- | --- |
| `VoicevoxEngine` (JNI boundary, serialization) | ✅ Reading and synthesis work on device; the native layer comes from the official AAR |
| `LocalApiServer` (local HTTP handling) | ✅ Self-check endpoints and a real UtauTTS link were exercised; the peer still has to allow cleartext itself |
| `SongRenderer` / `SongExporter` (segmentation, WAV header, joining, MP3) | ✅ Unit tests plus device export; no known crash since the 0.27.0 rewrite |
| `TtsService` / `TtsCompat` (system TTS entry and handshake) | ✅ Verified on device: the preferred engine persists, the default language state is correct, the sample plays (since 0.42.1) |
| `ProjectBinder` / `UstxFile` / `UstFile` / `VvProj` (format round-trips) | ✅ Covered by unit tests, with program-generated samples |
| `Prosody.kt` (phrase split / merge, accent nucleus, JSON round-trip, `.vvproj` query parsing) | ✅ Unit tests only (13 cases); AudioQuery reconstruction on device not yet listened to |
| `SongPhonemes.kt` (per-phoneme lengths, frame resampling) | ✅ Unit tests only (8 cases); depends on core filling in `FramePhoneme.noteId` |
| `.github/workflows/android.yml` (release script, signing injection) | ✅ Runs in CI; `apksigner verify` confirmed the release certificate |
| `copyLegalDocs` / `LicenseActivity` (bundled terms) | ✅ Checked item by item by the verification script |

> A ✅ only means verification passed within the scope above; it does not mean equivalence on every device.

## 5. Trade-offs under constraints

A solo-maintained repository without code review or static analysis will lack some formal quality processes. This project carries the substantive responsibility with disclosure, the gates it can afford, high-risk features off by default and explicit marking of unverified areas — rather than claiming every formal responsibility has been met.

That is a choice under constraints, not a rejection of the standard.
