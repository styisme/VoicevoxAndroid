[简体中文](AI_DISCLOSURE.md) · **English** · [日本語](AI_DISCLOSURE.ja.md)

> Last updated: 2026-12-06 (version 0.20.0). This file is updated whenever the scope of AI involvement or the risks change
> materially.
> Spec: [AI development guidelines](docs/AI-DEVELOPMENT-GUIDELINES.en.md) (v1.0.0) · Environment: [constraints](docs/DEVELOPMENT-CONSTRAINTS.en.md)

# AI disclosure

This project (VoicevoxAndroid, an Android port of VOICEVOX CORE 0.17.1) used large language models during development.

**Core statement: roughly 95% of the code was generated directly by AI; humans handled product definition, acceptance,
build debugging, documentation wording, and release decisions.**

The percentage is a conservative estimate by lines, not an exact measurement. We deliberately avoid claiming "100%
AI-generated": every version number, every measured fact and every "this approach fails, try that one" judgement in v1.0.0
was carried by a human.

## Where AI was involved

- `app/src/main/java/com/styisme/voicevoxport/**`: nearly all Kotlin (engine wrapper, system TTS service, chat page,
  piano roll, multi-track project, rendering and mixing, the two local HTTP protocols, voicebank download, licence page)
- `app/src/main/res/**`: layouts, theme, first drafts of the three-language strings
- `tools/**`: asset fetching, UST→USTX conversion, legal self-check, trilingual docs check
- `docs/**`, `README*`, `CHANGELOG*` and the **translations** under `licenses/*`: drafts and structuring
- `.github/workflows/android.yml`: first draft of the CI pipeline

## What humans did

- Scope: which features to build and which to refuse (e.g. rejecting "make this app a UtauTTS client" and the 0.6.0
  chat-bubble UI)
- Build debugging: JNI/ABI, the ORT window, `TMPDIR`, `assets.srcDir(Provider)` not being packaged — all found by a human on
  a real build
- Measurements: `frame_length` = 256 samples @24 kHz, the memory scale at 4096 frames, `Score` requiring rests at both ends,
  the real shape of `.ustx` fields
- Acceptance: whether a version may ship, whether licensing is compliant, whether the docs overstate the app
- Release: version numbers, tags, release notes, and how statements like "not tested on hardware" are phrased

## Known limitations

1. **Never tested on a physical device**: no Android hardware and no KVM (see [constraints](docs/DEVELOPMENT-CONSTRAINTS.en.md)).
   `MediaPlayer` render-while-playing, `MediaCodec` decoding, system TTS being called, SAF export and gestures have only
   compile-time guarantees.
2. **The intermittent singing-WAV export crash is undiagnosed**: 0.19.1 persists a crash log and ships "Share diagnostics"
   so a real stack trace can be obtained.
3. **The samples are now generated scales and chords**: projects converted from real songs were moved out of the repository
   (they live in a local `.samples-private/`), so the public repo carries no third-party melody or lyrics.
4. **A single signing key**: the release keystore is kept by the maintainer outside the repository, with its password only in
   GitHub secrets and on that machine. If it is lost, no future release can upgrade an installed one — a real single point of
   failure for a one-person project.
5. **AI-written docs may still contain errors**: version numbers, links and branch names were checked by hand, but omissions
   are possible; the code is authoritative and an issue is welcome.

## License

The code is released under [MIT](LICENSE); see [LICENSE-SCOPE.md](LICENSE-SCOPE.en.md). The VOICEVOX voice models, the
VOICEVOX ONNX Runtime and the Open JTalk dictionary inside the APK are **not** covered by MIT and follow their own terms
(reference translations: [licenses/README.md](licenses/README.md)). This disclosure itself is available under CC BY 4.0.
