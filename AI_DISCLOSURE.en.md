[简体中文](AI_DISCLOSURE.md) · [繁體中文](AI_DISCLOSURE.zh-TW.md) · **English** · [日本語](AI_DISCLOSURE.ja.md) · [한국어](AI_DISCLOSURE.ko.md)

> Last updated: 2026-12-11 (version 0.45.1). This file is updated whenever the scope of AI involvement or the risks change materially.
> Spec: [AI development guidelines](docs/AI-DEVELOPMENT-GUIDELINES.en.md) (v1.0.0) · Environment and verification: [constraints](docs/DEVELOPMENT-CONSTRAINTS.en.md)

# AI involvement disclosure

This project (VoicevoxAndroid, an Android port of VOICEVOX CORE 0.17.1) used large language models during development.

**Summary: roughly 95% of the code is generated directly by AI; a human owns the product definition, acceptance decisions, build troubleshooting, documentation wording and release decisions.**

The proportion is a conservative estimate by line count, not a precise measurement. It deliberately does not say "100% AI-generated": every version number, every measured conclusion and every "this does not work, try another way" decision carries human responsibility.

## What AI produced

- `app/src/main/java/com/styisme/voicevoxport/**`: nearly all Kotlin code — engine wrapper, system TTS service and handshake, conversation page, piano roll, multi-track project, rendering and mixing, local HTTP service, voicebank downloads, format readers and writers, license screen, onboarding flow
- `app/src/main/res/**`: layouts, themes, first drafts of the strings in every locale (Simplified / Traditional Chinese, English, Japanese, Korean)
- `tools/**`: asset fetching, UST→USTX conversion, Chinese reading table generation, license checks, five-language docs checks
- First drafts and structuring of `docs/**`, `README*`, `CHANGELOG*` and the translations in `licenses/*`
- First draft of `.github/workflows/android.yml`

## What a human did

- Requirements and boundaries: which features to build and which to refuse (for example rejecting "make this app a UtauTTS client" and a chat-bubble conversation page)
- Build troubleshooting: JNI / ABI, the ORT version window, `TMPDIR`, `assets.srcDir(Provider)` never landing in the APK
- Measurements and data: frame length of 256 samples at 24 kHz, memory scale at 4096 frames, the engine's requirement that a score starts and ends with a rest, the real field structure of `.ustx`, the framework passing ISO3 country codes to the engine
- Acceptance: whether each version is releasable, whether licensing is compliant, whether the documentation overstates the capability
- Release: version numbers, tags, release notes, and the wording of "experimental" or "unverified"

## Known limitations

1. **Limited device coverage**: the maintainer verifies on one MIUI / HyperOS device, with no multi-ROM or multi-device matrix; `MediaCodec` decoding, SAF export to third-party providers and gesture edge cases are spot-checked only.
2. **No systematic listening evaluation**: the Chinese tone option, the tuning pencil and multi-track mixing are judged by parameter correctness and sampled listening, without blind comparisons or annotated corpora.
3. **A single signing key**: the release keystore is held by the maintainer (never committed) and its passwords live only in GitHub secrets and on the local machine. Losing it means future releases cannot install over the old one — users would have to uninstall, or the package name would have to change. That is a genuine single-point risk for a solo project.
4. **Public samples are program-generated**: earlier projects converted from real songs were moved out of the repository (kept locally under `.samples-private/`); the public repository contains no third-party melodies or lyrics.
5. **AI-written documentation may still be wrong in places**: version numbers, links and branch names have been checked by hand, but omissions are possible; when in doubt the code wins, and an issue is welcome.

## License

The code is released under [MIT](LICENSE); the boundaries are in [LICENSE-SCOPE.en.md](LICENSE-SCOPE.en.md). The bundled VOICEVOX voice models, VOICEVOX ONNX Runtime and Open JTalk dictionary are not covered by MIT and follow their own upstream terms (reference translations in [licenses/README.md](licenses/README.md)). This disclosure itself is offered under CC BY 4.0 and may be quoted freely.
