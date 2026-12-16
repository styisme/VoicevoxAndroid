# VOICEVOX Mobile

[简体中文](README.md) · [繁體中文](README.zh-TW.md) · **English** · [日本語](README.ja.md) · [한국어](README.ko.md)

[![android](https://github.com/styisme/VoicevoxAndroid/actions/workflows/android.yml/badge.svg)](https://github.com/styisme/VoicevoxAndroid/actions/workflows/android.yml)
[![license: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![version](https://img.shields.io/badge/version-0.47.10-green.svg)](CHANGELOG.en.md)

An offline Japanese speech and singing app that loads the [VOICEVOX CORE](https://github.com/VOICEVOX/voicevox_core) JNI layer straight into the Android app process: text-to-speech, sentence-by-sentence dialogue, piano-roll singing, a system-wide TTS engine and a loopback API. Everything is inferred on the device — no Python, no VOICEVOX ENGINE service, no online endpoint.

**Documents**: [User guide (Wiki, zh / en / ja)](https://github.com/styisme/VoicevoxAndroid/wiki) · [Changelog](CHANGELOG.en.md) · [Local API](docs/API.en.md) · [Contributing](CONTRIBUTING.en.md) · [License scope](LICENSE-SCOPE.en.md) · [Third-party components](THIRD-PARTY-NOTICES.en.md) · [Term translations](licenses/README.md) · [AI disclosure](AI_DISCLOSURE.en.md)

> The source code is MIT; the bundled voice models, the VOICEVOX build of onnxruntime and the Open JTalk dictionary are **not**. What each licence allows and how to credit are set out in [LICENSE-SCOPE.en.md](LICENSE-SCOPE.en.md).

## Overview

VOICEVOX ships official builds for the desktop (Windows / macOS / Linux), where an Electron shell drives a locally running ENGINE HTTP service. This project takes a different route: the CORE Java API is loaded into the app process through JNI, so synthesis happens entirely on the phone with no separate background service or port dependency.

One APK therefore serves three roles:

| Role | What it does |
| --- | --- |
| Reading app | Type text, pick a character and style, adjust speed / pitch / intonation, play while synthesizing, export WAV |
| Singing app | Enter notes and kana lyrics on a piano roll, draw pitch and dynamics curves, mix several tracks, read and write OpenUtau / UTAU / VOICEVOX projects |
| System component | Registers as an Android TTS engine for any app, and serves an external voicebank interface (UtauTTS) plus an MCP endpoint on the loopback port |

Good fit for: offline Japanese reading on a phone, singing with Japanese voicebanks, giving other apps an offline Japanese speech engine, running VOICEVOX on hardware without a GPU.

Poor fit for: reading standard Mandarin (see [Chinese reading](#chinese-reading-experimental)), GPU-scale batch synthesis, or a tuning workflow as fine-grained as the desktop editor.

## Features

### Reading

| Capability | Detail |
| --- | --- |
| Dialogue page | One card per message; each card can pick its own voicebank, edit text, play, be reordered or deleted; drafts are saved automatically |
| Single-sentence synthesis | Text box plus speed / pitch / intonation, automatic sentence splitting and line breaking, then play or export WAV |
| Batch editing | Select several cards to add or override whole-sentence parameters, switch every voicebank at once, or clear back to automatic prosody |
| Continuous play / export | Reads all cards in order; exports them as a zip of per-card WAVs |
| Parameter presets | Save speed / pitch / intonation / volume / leading and trailing silence together with the voicebank, apply in one tap, long-press to delete |
| User dictionary | Map a written form to a katakana reading, replaced by longest match before synthesis; import and export the official dictionary JSON |
| Follow-along | Scrolls the current card into view and tints the sentence being read, pausing for 2.5 s after a manual scroll |
| System TTS | Registered TTS engine; speech rate and pitch map to `speedScale` / `pitchScale`; long text streams in 60-character blocks |
| Local API | Loopback HTTP service exposing every "character / style" as a voicebank for UtauTTS and other front ends; the same port also speaks the official ENGINE protocol and serves `/mcp` |

### Prosody editing

Long-press a card avatar to open the editor. The editable object is a serialisable `ProsodyModel` with the same semantics as the official editor: an accent phrase holds several morae, and `accent` is a 1-based position of the accent nucleus.

| Capability | Detail |
| --- | --- |
| Split a phrase | Cut before the selected mora; the left nucleus clamps to the left phrase tail, the right nucleus is offset accordingly; pause and interrogative marker follow the right phrase |
| Merge phrases | Join adjacent phrases; the nucleus becomes `a1 + a2 − 1`, clamped to the merged length; the pause is taken from the right phrase |
| Move the nucleus | Shift the accent nucleus one mora left or right; morae before the nucleus are shown in bold |
| Per-mora lengths | Consonant 0–300 ms, vowel 20–1000 ms, pause 0–2000 ms; morae without a consonant disable the consonant slider |
| Where it lands | The result is stored in `VoiceEdit`, and reading, `.vvproj` export and draft restore all rebuild the AudioQuery from that same data |
| Reset | Returns to the auto-analysed result, and an untouched edit is not written into project files |

### Singing

| Capability | Detail |
| --- | --- |
| Piano roll | MIDI 24–108 range, 96 px per beat by default (zoom 0.25×–4×), tap empty space to add a note, drag to move or resize, snap 1/16 beat horizontally and a semitone vertically |
| Lyrics | Kana only; hiragana is stored and converted to katakana before synthesis. Several syllables in one note are split per mora on save and the duration divided evenly |
| Tuning pencil | Drag across a note to write per-frame f0 offsets within ±12 semitones, quantised to 1/16 beat and 0.1 semitone; one tap clears it |
| Phoneme lengths | Set a consonant and a vowel multiplier (0.2–4.0) per selected note, applied through `FramePhoneme.noteId`, then f0 and volume are rebuilt |
| Dynamics and vibrato | Draw a per-frame dynamics curve; vibrato takes depth, rate and phase |
| Editing feel | Undo / redo, multi-select, copy and paste, loop region, snap toggle, double-tap to position, tie merging with "＋" |
| Multiple tracks | Several singing tracks plus audio tracks, per-track volume / pan / mute / solo; one lane per track above the roll, audio tracks get their own waveform lane (drag to set its start, drag either edge to trim; lanes can be hidden), mixed on output |
| Long songs | Split automatically every 4096 frames (about 43.7 s) on note boundaries only, with roughly one frame of silence at each seam; results are cached, so editing one note re-renders only the affected segment |
| Playback | Renders while playing, can start anywhere on the canvas, and offers "play from the beginning" |

### Voicebanks

| Capability | Detail |
| --- | --- |
| Bundled | `0.vvm`: Shikoku Metan, Zundamon, Kasukabe Tsumugi, Amehare Hau — 10 styles. `s0.vvm`: singing models for about 30 characters |
| Catalogue | The full core 0.17.1 catalogue of 27 packages, 53 characters and 138 styles, downloaded on demand into the app-private directory and hot-loaded without a restart |
| Upstream repository | Extra packages outside the catalogue can be pulled from `VOICEVOX/voicevox_vvm` releases, with resume support and sha256 verification |
| Localised names | Simplified Chinese uses community (Moegirl) translations, Japanese keeps the original names, English uses romanisation or a translated name; anything missing falls back to the engine string |

### Interface

| Capability | Detail |
| --- | --- |
| Languages | Simplified Chinese / Traditional Chinese / English / Japanese / Korean, switched in-app or following the system; technical logs stay in English |
| Appearance | Light / dark plus dynamic colour (Android 12+), or the fixed green baseline theme |
| First-run setup | Nine pages: welcome, terms, settings import, language and appearance, default voicebanks, reading voice, acceleration and updates, walkthrough, done — replayable at any time |
| Guided tour | The overlay dims the real screen and points at individual controls, rather than shipping a separate illustrated manual |
| Settings transfer | Export and import JSON (never including the local API token), so a new device needs no reconfiguration |
| Updates | Checks GitHub and HiWear, with a selectable download source and a once-a-day check at launch |

## Install

APKs are published on [GitHub Releases](https://github.com/styisme/VoicevoxAndroid/releases) and the [HiWear resource page](https://bbs.hiwear.net/resources/3506/):

| Asset | Applies to |
| --- | --- |
| `VoicevoxAndroid-<version>-arm64-v8a-release.apk` | Most real devices (about 226 MB) |
| `VoicevoxAndroid-<version>-x86_64-release.apk` | Emulators and x86 devices (about 227 MB) |
| `SHA256SUMS-<version>.txt` | Verification; run `sha256sum -c` after downloading |

Requirements: Android 8.0 (API 26) or later, arm64-v8a or x86_64. The first launch unpacks the bundled dictionary and models into the app-private directory (about 290 MB), so 1 GB of free space is advisable; downloading every voicebank needs roughly another 1.65 GB.

First launch opens the nine-page setup: choose language and appearance, accept the terms, optionally import settings from another device, confirm the bundled voicebanks, tune the reading voice, then enter the main screen. The setup can be replayed from the settings page.

> Switching signatures (test build to release build, or between build channels) requires uninstalling first: Android cannot overwrite the same package name with a different signature. In-app updates keep one certificate and install over the top.

## Usage

### Reading

The dialogue page is the main screen. Type a message into the input at the bottom and send it to get a card; the card header can assign a voicebank to that one message, the body is editable in place, and "Read" applies the change. Reading advances sentence by sentence, highlighting the sentence being spoken.

The ⋮ menu on a card offers read, play from this card, move up, move down and delete. Selecting several cards allows batch changes to pitch and speed, or a shared voicebank. Long-pressing an avatar opens [prosody editing](#prosody-editing).

"Single-sentence synthesis" is the shorter path: one piece of text, one synthesis, one WAV — useful for a quick listen or a clean audio file.

### System reading (TTS engine)

The app registers a `TextToSpeechService`. After installing, choose `VOICEVOX (offline engine)` under system "Settings → System → Text-to-speech → Preferred engine", and every app with a read-aloud button (readers, browsers, notes) will use local inference.

- Every character / style is registered as a system Voice, so the timbre can be picked in system settings.
- Speech rate `speechRate` maps to `speedScale = rate / 100` (clamped 0.3–2.0); pitch maps to `pitchScale = log₂(pitch / 100)` (clamped ±1.0).
- Long text is split at sentence-ending punctuation (60 characters per block, at most 64 blocks), and each block is streamed to PCM as soon as it is synthesised, so the first word does not wait for the whole passage.
- Some ROMs (Huawei EMUI / HarmonyOS) send `CHECK_TTS_DATA` before saving the preferred engine, asking whether voice data is ready. A headless Activity answers "ready" immediately; without that answer the selection reverts.
- If the system page shows "unsupported language: Chinese (China)" or greys out "Listen to an example": since 0.42.2 the default voice name no longer depends on engine warm-up. After upgrading, switch the preferred engine to another engine and back once; if it still fails, open the log on the settings page and collect the lines starting with `tts`.

### Singing

The entry point is in the dialogue-page menu and the settings page. Tap empty space on the piano roll to add a note (default lyric 「ら」, inheriting the previous note), drag the body to move it, drag the right edge to resize, long-press for a dialog to change lyric / pitch / delete.

Lyrics must be kana; kanji or Latin letters are rejected by the engine. When several syllables are written in one note (space-separated or a run of kana), they are split per mora on save with the duration divided evenly and the remainder given to the last note; total length is unchanged.

The "Tune" switch on the transport bar turns a finger into a pencil: drag horizontally across a note, and the vertical position sets how many semitones above or below that note the pitch moves (±12, quantised to 1/16 beat and 0.1 semitone). Tuning values are stored with the note and converted to absolute per-frame Hz on export.

The "Phoneme length" dialog (0.45.0) sets consonant and vowel multipliers on selected notes: the consonant multiplier stretches the k / s / t portion, the vowel multiplier stretches the sung portion, both within 0.2–4.0, and "Reset to 1.0" restores the engine default. The multipliers are applied to the frame sequence after `createSingFrameQuery` and before tuning is written, so the tuning curve still lands on the right frame numbers.

Playback starts from the left edge of the canvas; scrolling to the chorus and pressing play renders only the latter half, and "Play from the beginning" auditions the whole song.

### Project files

| Format | Origin | Support |
| --- | --- | --- |
| `.vvmproj` | This app's own format | Full round trip: notes, singers, tracks, dynamics, vibrato, tuning, phoneme multipliers |
| `.vvproj` | VOICEVOX editor | Reads and writes both reading and singing tracks; import keeps every mora's detail, export takes priority |
| `.ustx` | OpenUtau | Reads and writes notes, pitch, lyrics, time signature, BPM and tracks; exported files open directly in desktop OpenUtau |
| `.ust` | UTAU | Mostly read-only: positions accumulated per block, `R` / `-` as rests, encoding falling back from BOM to UTF-8 to Shift-JIS |

All of them are registered for `VIEW` intents, so tapping a project file in a file manager opens the app; one entry point dispatches on the extension.

### Voicebanks

The voicebank page lists all 27 official packages: the bundled one is marked "bundled" and cannot be deleted, the rest can be downloaded or removed. A download is written to `.part` first and only renamed once length and sha256 match, after which it is hot-loaded into the running engine. "Install from GitHub" pulls packages missing from the catalogue, falling back through three paths for the manifest (REST API → `releases.atom` → expanded resource page), and uses the last cache when all three fail.

### Local API and MCP

Once enabled, an HTTP server listens on the loopback address (port 8765 by default, token optional) and serves three protocols on the same port:

| Protocol | Prefix | Purpose |
| --- | --- | --- |
| Official VOICEVOX ENGINE API | `/` | Lets VOICEVOX ecosystem clients connect directly |
| UtauTTS external voicebank protocol | `/v1/` | Lets UtauTTS register this app as an external voicebank engine |
| MCP (JSON-RPC 2.0) | `/mcp` | Lets MCP clients list characters, fetch a query, synthesize and manage the user dictionary |

Fields, status codes and examples are in [docs/API.en.md](docs/API.en.md). If UtauTTS reports `Cleartext HTTP traffic to 127.0.0.1 not permitted`, the client is missing a `networkSecurityConfig` allow-list entry; it is unrelated to this app.

### Chinese reading (experimental)

A bundled Chinese-Japanese table (26,704 characters, 3,365 words) lets Japanese voicebanks read Chinese: characters become kana and the kana are then synthesised. This is a character-to-sound mapping close to how a Japanese speaker reads kanji, not standard Mandarin.

Since 0.42.0 an optional "Tone-driven prosody" writes the four Mandarin tones into pitch targets and splits each syllable into its own phrase with a self-inserted 60 ms pause, so the pitch targets are not flattened by interpolation inside one phrase. Off by default, strength 0–2, and it affects reading only (dialogue, single sentence, system reading), never singing.

### Updates and backup

The settings page checks for updates against GitHub Releases and HiWear, once a day at launch by default and on demand at any time; the download source can be GitHub or HiWear, and installation goes through the system installer.

Settings export and import use one JSON file covering reading and singing parameters, appearance, language, default voicebanks and the acceleration and update switches. The local API token is not included and must be re-entered on a new device.

## Implementation

| Layer | Component |
| --- | --- |
| Java API | `jp.hiroshiba.voicevoxcore.blocking.*`: `Onnxruntime` / `OpenJtalk` / `Synthesizer` / `VoiceModelFile` |
| JNI + core | `libvoicevox_core_java_api.so`, shipped in the official AAR (arm64-v8a / x86_64) |
| Inference backend | `libvoicevox_onnxruntime.so` (VOICEVOX build 1.17.3) |
| Data | `open_jtalk_dic_utf_8-1.11` and `*.vvm` in assets, unpacked to the private directory on first launch |

Since 0.16 upstream publishes Java / Kotlin bindings and an Android AAR together, and `Dll.loadLibrary()` explicitly supports ART, so this route is sanctioned upstream. The engineering weight sits in asset installation, lifecycle, synthesis scheduling and the UI rather than in rewriting the native layer.

Three hard constraints had to be worked around:

1. **A 0.17 `.vvm` is in the vv-bin quantised format**, which Microsoft's `onnxruntime-android` cannot load; the VOICEVOX build of `voicevox_onnxruntime` is mandatory.
2. **The ORT version window is fixed**: `LIB_MIN_REQUIRED_MINOR_VERSION = 17`, `MAX_SUPPORTED_MINOR_VERSION = 29`, and the VOICEVOX build ships only up to 1.17.3 — at the lower edge, but usable.
3. **Android accepts real file paths only**: `OpenJtalk(dictDir)` and `VoiceModelFile(path)` reject asset entries, so everything must be unpacked; `OpenJtalk.useUserDict()` additionally requires `TMPDIR`. The 100 MB `sys.dic` is copied with a 1 MB buffer, otherwise the first launch slows noticeably.

Synthesis is serial (one engine instance shared by the UI and the TTS service, so two copies of the models never compete for memory). Singing is split every 4096 frames on note boundaries, with edge silence compressed to roughly one frame; on concatenation the `data` chunk is located per chunk and the RIFF length patched. Rendering runs at about 3× real time: a 50-second song takes around 17 seconds, a five-minute song around 100 seconds.

## Build

```bash
git clone https://github.com/styisme/VoicevoxAndroid.git && cd VoicevoxAndroid
tools/fetch-assets.sh                       # dictionary, 0.vvm, s0.vvm, onnxruntime
./gradlew :app:assembleDebug                # needs JDK 17 and SDK 34
```

Output lands in `app/build/outputs/apk/debug/`, split by ABI:

```bash
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
```

A release build needs `keystore.properties` in the repository root (gitignored; the format is documented at the top of `app/build.gradle.kts`). Without a keystore, build the debug variant: same behaviour, different signature, and the two cannot overwrite each other.

The following assets are not committed (each exceeds GitHub's 100 MB limit) and are fetched by `fetch-assets.sh`: `app/src/main/assets/models/*.vvm`, `app/src/main/assets/dict/`, `jniLibs/*/libvoicevox_onnxruntime.so`.

### Continuous integration

Pushing to `main` or opening a PR runs `.github/workflows/android.yml`: JDK 17 + SDK 34 → unit tests → fetch assets (cached) → build both ABIs → `zipalign` / `aapt2` verification → `tools/check-docs.sh` and `tools/check-legal.sh` → upload artifacts.

Signing credentials come from secrets (`ANDROID_KEYSTORE_BASE64`, `VOICEVOX_STORE_PASSWORD`, `VOICEVOX_KEY_ALIAS`, `VOICEVOX_KEY_PASSWORD`); no keystore is committed. When they are absent the workflow falls back to a debug build marked prerelease. Pushing a `v*` tag creates a release with both APKs and `SHA256SUMS.txt`.

### Self-checks

```bash
./gradlew --offline testReleaseUnitTest    # unit tests (217 cases in 0.47.10)
bash tools/check-docs.sh                   # five-language docs, switch lines, version and test count
bash tools/check-legal.sh <apk>            # bundled licence texts
```

## Repository layout

```
app/src/main/java/com/styisme/voicevoxport/
├─ VoicevoxEngine.kt     engine setup and synthesis (ORT → OpenJtalk → Synthesizer → .vvm)
├─ VoicevoxRuntime.kt    process-wide singleton shared by the UI and the TTS service
├─ Prosody.kt            prosody model: phrase splits, accent nucleus, phoneme lengths, AudioQuery and .vvproj conversion
├─ VoiceEdit.kt          per-sentence edit state (pitch, duration, prosody model)
├─ MoraEditorActivity.kt prosody editor screen
├─ AssetInstaller.kt     unpacks assets into the private directory with a version marker
├─ TtsService.kt         the Android TTS engine implementation
├─ TtsCompat.kt          handshake details with the system (language, country code, placeholder voice)
├─ ChatActivity.kt       dialogue reading screen
├─ SettingsActivity.kt   settings screen
├─ PianoRollView.kt      piano-roll drawing and gestures
├─ SongProject.kt        multi-track project model
├─ SongScore.kt          score → engine Score, including phoneme multipliers
├─ SongPhonemes.kt       per-phoneme singing lengths and frame resampling
├─ SongRenderer.kt       segmented rendering, caching and concatenation
├─ ProjectBinder.kt      format detection and dispatch (.vvmproj / .vvproj / .ustx / .ust)
├─ LocalApiServer.kt     loopback HTTP server
├─ Mcp.kt                MCP (JSON-RPC 2.0) endpoint
├─ PresetStore.kt / UserDict.kt  presets and user dictionary
└─ ZhJa.kt / ZhTone.kt   Chinese reading and four-tone prosody
```

## Known limitations

- Chinese can only be read with Japanese phonology; the four-tone mode is experimental and does not sound like Mandarin.
- Singing depends on the Japanese kana phonology, so kanji or Latin letters in lyrics are rejected.
- Tuning offers per-frame f0 offsets and per-phoneme multipliers, but no phoneme-level envelopes or prosody labels as in OpenUtau.
- Phoneme lengths rely on core copying the `Score` note id into `FramePhoneme.noteId`; where an id is not filled in, the multiplier silently does nothing (unit tests cover the pure computation only).
- If the AudioQuery produced by a split or merge fails validation, the app falls back silently instead of reporting an error.
- Synthesis is serial: a second reading request queues behind the one in flight.
- After segmentation, seams are a very short silence rather than a continuous waveform — one frame of breath to the ear.
- The official catalogue is pinned to core 0.17.1; newer official packages can be pulled with "Install from GitHub", but the catalogue itself does not update automatically.
- `.ust` pitch bend (`PBS/PBW/PBY`) is not converted, and the vertical scale differs between tools; one `.ust` file is one track.
- Traditional Chinese voicebank names come from character conversion of the simplified translations, with no dedicated Japanese-to-Traditional transcription; the Korean UI uses English character names (upstream has no Korean names).
- Engine port / thread count / background start-stop and automatic catalogue updates are not implemented.

## Licence and credit

The code is MIT, but an APK contains more than code:

| Component | Terms | Key point |
| --- | --- | --- |
| This project's code | MIT | Keep the copyright and licence notice |
| `voicevox_core` | MIT (© 2021 Hiroshiba Kazuyuki) | MIT since 0.16; earlier releases were LGPL |
| `voicevox_onnxruntime` | VOICEVOX ONNX Runtime terms | Not MIT; MIT-licensed ONNX Runtime plus additional terms |
| Open JTalk dictionary | Modified BSD (© 2009 NAIST) | Keep `assets/dict/COPYING` |
| Voice models `.vvm` | VOICEVOX voice model terms | Redistribution with the app is allowed; published audio must be credited |

Published audio must carry `VOICEVOX:<character>`, for example `VOICEVOX:四国めたん`, `VOICEVOX:ずんだもん` or `VOICEVOX:波音リツ`. Reverse-engineering and publishing the method is forbidden, as is harming the authors or third parties and violating public order; some characters carry extra restrictions.

"Settings → Licenses & credits" renders the MIT text, the licence scope note, the third-party list, both VOICEVOX terms and the dictionary `COPYING` verbatim, with a "Copy credit line" button. These files are copied from the repository root into `assets/legal/` by the build script, so they are identical to the repository copies.

## Contributing

Issues and pull requests are welcome. Read [CONTRIBUTING.en.md](CONTRIBUTING.en.md) first: it covers the build environment, code style, the five-locale string and five-language documentation requirements, and the disclosure rules for AI-assisted work (see [AI_DISCLOSURE.en.md](AI_DISCLOSURE.en.md)). Regression samples live in `samples/ustx/` and are generated by `tools/make-test-fixtures.py`; they contain no third-party works.

## Version

Currently 0.47.10 (`versionCode 77`). Per-release changes, fixes and verification data are in [CHANGELOG.en.md](CHANGELOG.en.md).
