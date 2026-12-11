# VOICEVOX Mobile

[简体中文](README.md) · **English** · [日本語](README.ja.md)

[![android](https://github.com/styisme/VoicevoxAndroid/actions/workflows/android.yml/badge.svg)](https://github.com/styisme/VoicevoxAndroid/actions/workflows/android.yml)
[![license: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![version](https://img.shields.io/badge/version-0.44.0-green.svg)](CHANGELOG.en.md)

[VOICEVOX CORE](https://github.com/VOICEVOX/voicevox_core) on Android: an offline text-to-speech and singing app with a piano-roll editor. All inference runs on the device — no Python, no VOICEVOX ENGINE, no network.

**Docs**: [User guide (wiki, zh / en / ja)](https://github.com/styisme/VoicevoxAndroid/wiki) · [Changelog](CHANGELOG.en.md) · [Local API](docs/API.en.md) · [Contributing](CONTRIBUTING.en.md) · [License scope](LICENSE-SCOPE.en.md) · [Third-party components](THIRD-PARTY-NOTICES.en.md) · [Term translations](licenses/README.md) · [AI disclosure](AI_DISCLOSURE.en.md)

> The source code is MIT. The bundled voice models, the VOICEVOX build of onnxruntime and the Open JTalk dictionary are **not**. See [LICENSE-SCOPE.en.md](LICENSE-SCOPE.en.md) for what each use allows and how to credit.

## What it is

The official VOICEVOX distribution is a desktop Electron shell around an ENGINE HTTP server. This project takes a different route: the CORE JNI layer is loaded directly into the Android app process, so synthesis happens entirely on the phone.

That makes it three things at once:

| Role | Description |
| --- | --- |
| Reader | Type text, pick a character and style, adjust speed / pitch / intonation, listen while it synthesizes, export WAV |
| Singing editor | Piano-roll notes, kana lyrics, pitch curves, multi-track synthesis, import and export of OpenUtau / UTAU / VOICEVOX projects |
| System component | Registers as an Android TTS engine (any app can call it) and exposes an "external voicebank engine" service on a loopback port for UtauTTS |

Good for: offline Japanese reading on a phone, singing with Japanese voicebanks, giving other apps a local Japanese TTS engine, or running VOICEVOX without a GPU server.

Not for: standard Mandarin pronunciation (see [Chinese reading](#chinese-reading-and-tone-experiment)), GPU-scale batch synthesis, or a tuning workflow as deep as a desktop DAW.

## Features

| Reading | |
| --- | --- |
| Conversation page | One card per message; each card picks its own voicebank, edits text, speaks, reorders, deletes; drafts are saved automatically |
| Single sentence | Text field, speed / pitch / intonation, auto sentence splitting and line wrapping, play or export WAV |
| Per-mora editing | Long-press a card avatar: adjust pitch (cents) and duration multiplier per syllable; transpose and stretch the whole sentence |
| Batch editing | Select cards and add or overwrite whole-sentence parameters, switch voicebank for all, or reset to automatic prosody |
| Continuous play / export | Read every card in order; export as a zip of per-card WAV files |
| Parameter presets | Save speed / pitch / intonation plus the voicebank as a named preset on the single-sentence page; tap to apply, long-press to delete |
| User dictionary | Register “written form → katakana reading” pairs; text is replaced before synthesis by longest match; import and export the official dictionary JSON |
| Auto follow | Scrolls the active card into view and tints the current sentence; manual scrolling is respected for 2.5 s |
| System TTS | Registered TTS engine; speech rate and pitch map to `speedScale` / `pitchScale`; long text streams in 60-character chunks |
| Local API | Loopback HTTP service exposing every "character / style" as a voicebank for UtauTTS and other front ends; the same port also speaks the official ENGINE protocol and serves `/mcp` for MCP clients |

| Singing | |
| --- | --- |
| Piano roll | MIDI 24–108, 96 px per beat by default (zoom 0.25×–4×); tap empty space to add a note, drag the body to move, drag the edge to resize; snap 1/16 beat horizontally and a semitone vertically |
| Lyrics | Kana only — stored as hiragana, converted to katakana before synthesis. One note may hold several syllables; they are split by mora on save and the duration is divided evenly |
| Tuning pencil | Drag on notes to write per-frame f0 offsets, ±12 semitones, quantized to 1/16 beat and 0.1 semitone; clear in one action |
| Dynamics and vibrato | Per-frame volume curve; vibrato with depth, rate and phase |
| Editing | Undo / redo, multi-select, copy and paste, loop range, snap toggle, double-tap to seek, "＋" to merge notes |
| Multi-track | Several singing tracks plus audio tracks, each with volume / pan / mute / solo, mixed on export |
| Long songs | Automatically split at 4096 frames (≈43.7 s), boundaries only on note starts, with about one frame of silence at each seam; rendered segments are cached, so editing one note re-renders only affected segments |
| Playback | Render while playing, start from anywhere at the left edge of the canvas, or play from the beginning |

| Voicebanks | |
| --- | --- |
| Bundled | `0.vvm`: Shikoku Metan, Zundamon, Kasukabe Tsumugi, Amehare Hau — 10 styles. `s0.vvm`: singing models for about 30 characters |
| Catalog | The full 0.17.1 catalog: 27 packs, 53 characters, 138 styles, downloaded on demand into app-private storage and hot-loaded without a restart |
| Official repository | Installs directly from the `VOICEVOX/voicevox_vvm` releases with resume, sha256 verification and support for packs missing from the built-in catalog |
| Localized names | Chinese uses community (Moegirlpedia) translations, Japanese the original names, English romaji or meaning; unknown names fall back to what the engine reports |

| Integration | |
| --- | --- |
| First-run setup | Nine pages: language, appearance, terms, voicebanks, reading voice, updates, settings import, feature tour, done — rerunnable at any time |
| Guided tour | An overlay on the real UI pointing at each control, instead of a manual in a separate window |
| Appearance | Light / dark plus dynamic color (Android 12+), or a fixed green baseline theme |
| UI language | Chinese, English, Japanese — switchable in-app or following the system; technical logs stay English |
| Settings portability | Export and import a JSON backup (the local API token is excluded) |
| Updates | Checks GitHub and HiWear, download source selectable, daily check on startup |

## Install

Download the APK from [GitHub Releases](https://github.com/styisme/VoicevoxAndroid/releases) or the [HiWear resource page](https://bbs.hiwear.net/resources/3506/):

| Asset | Use |
| --- | --- |
| `VoicevoxAndroid-<version>-arm64-v8a-release.apk` | Most phones (≈226 MB) |
| `VoicevoxAndroid-<version>-x86_64-release.apk` | Emulators and x86 devices (≈227 MB) |
| `SHA256SUMS-<version>.txt` | Verification; run `sha256sum -c` after downloading |

Requires Android 8.0 (API 26) or newer, arm64-v8a or x86_64. First launch extracts the bundled dictionary and models into app-private storage (≈290 MB), so keep at least 1 GB free; downloading every voicebank adds about 1.65 GB.

The first run walks through nine setup pages: language and appearance, terms, bundled voicebank, reading voice, optional settings import, then the main screen. Setup can be replayed from the settings page.

> Moving from a test build to a release build, or between builds signed with different keys, requires uninstalling first — Android refuses to replace an installed app with a different signature. In-app updates use the same key and install over the top.

## Usage

### Reading

The conversation page is the main screen. Type a message, tap send, and a card appears. Each card has its own voicebank selector, an editable body and a speak button. Reading advances sentence by sentence and highlights the current one.

The card's ⋮ menu offers speak, play from this card, move up, move down, delete; long-pressing the avatar opens per-mora editing. With several cards selected you can add or overwrite whole-sentence pitch and speed, switch the voicebank for all of them, or reset them to automatic prosody.

"Single sentence" is the lighter path: one text, one synthesis, one WAV.

### System TTS

The app implements `TextToSpeechService`. After installing, choose `VOICEVOX (Offline)` under Settings → System → Text-to-speech → Preferred engine, and every app's read-aloud button will use on-device inference.

- Every "character / style" is published as a system Voice, so the voice is selectable in system settings.
- `speechRate` maps to `speedScale = rate / 100` (clamped to 0.3–2.0); `pitch` maps to `pitchScale = log₂(pitch / 100)` (clamped to ±1.0).
- Long text is chunked at sentence-final punctuation (60 characters per chunk, up to 64 chunks), and PCM is delivered chunk by chunk so the first word does not wait for the whole text.
- Some ROMs (Huawei EMUI / HarmonyOS) send `CHECK_TTS_DATA` before saving the preferred engine; a no-display activity answers "ready", otherwise the selection reverts.
- If the system page still says the engine does not support Chinese (China), or the sample is greyed out: since 0.42.2 the default voice name no longer changes with engine warm-up. After upgrading, switch the preferred engine away and back once; if that does not help, open the log page in settings and share the lines starting with `tts`.

### Singing

Reachable from the settings page and the conversation menu. On the piano roll, tap empty space to add a note (default lyric「ら」, inheriting the previous note), drag the body to move, drag the right edge to resize, long-press for a dialog to edit the lyric, change pitch or delete.

Lyrics must be kana; kanji or Latin letters are rejected by the engine. When a note holds several syllables (space-separated or a run of kana), they are split by mora on save, the duration is divided evenly and the remainder goes to the last syllable, so the total length never shifts.

The "tune" toggle turns the finger into a pencil: horizontal drag chooses where, vertical drag sets how many semitones above or below the note (±12, quantized to 1/16 beat and 0.1 semitone). Tuning values are stored with the note and exported as per-frame absolute Hz.

Playback starts at the left edge of the canvas, so scrolling to the chorus and pressing play renders only the second half; "play from the beginning" covers full-song previews.

### Project files

| Format | Origin | Support |
| --- | --- | --- |
| `.vvmproj` | This app | Full round-trip: notes, singers, tracks, dynamics, vibrato, tuning |
| `.vvproj` | VOICEVOX editor | Talk and song tracks both read and written; export is complete, import restores text, style and coefficients |
| `.ustx` | OpenUtau | Notes, pitch, lyrics, time signatures, BPM and multiple tracks; exported files open directly in desktop OpenUtau |
| `.ust` | UTAU | Mostly read: positions accumulated per block, `R` / `-` as rests, encoding tried as BOM → UTF-8 → Shift-JIS |

Double-tapping these files in a file manager opens them directly (a `VIEW` intent is registered); all three formats share one entry point and are routed by extension.

### Voicebanks

The voicebank page lists all 27 official packs. The bundled one is marked and cannot be removed; the rest can be downloaded and deleted. Downloads write a `.part` file, verify length and sha256 before renaming, then hot-load into the running engine. "Install from GitHub…" fetches packs missing from the catalog and resolves the listing through three fallbacks (REST API → `releases.atom` → expanded assets page), using the last cache when all three fail.

### Local API

When enabled, a loopback HTTP service (default port 8765, optional token) lets front ends such as UtauTTS register the app as an external voicebank engine:

| Endpoint | Purpose |
| --- | --- |
| `GET /v1/health` | Liveness probe |
| `GET /v1/voicebanks` | Voicebank list, one entry per "character / style" |
| `POST /v1/synthesize` | Synthesis, returns WAV |

Fields and semantics are documented in [docs/API.en.md](docs/API.en.md). If UtauTTS reports `Cleartext HTTP traffic to 127.0.0.1 not permitted`, that is its own missing `networkSecurityConfig` allow-list, not this app.

### Chinese reading and tone experiment

A built-in mapping table (26,704 characters, 3,365 words) lets Japanese voicebanks read Chinese: kanji become kana, and synthesis follows Japanese phonology. The result sounds like a Japanese speaker reading kanji, not standard Mandarin.

From 0.42.0, an experimental "Chinese tone" option writes Mandarin tones into the pitch targets and splits each syllable into its own phrase to keep the contour from being smoothed by intra-phrase interpolation, inserting 60 ms pauses. Off by default, strength 0–2. It affects reading only (conversation, single sentence, system TTS); singing is untouched.

### Updates and backup

The settings page checks for updates against both GitHub Releases and HiWear, once a day on startup by default and on demand. The download source is selectable and installation goes through the system installer.

Settings export and import use one JSON file covering reading and singing parameters, appearance, language and voicebank choice; the local API token is not included and must be re-entered on a new device.

## How it works

| Layer | Component |
| --- | --- |
| Java API | `jp.hiroshiba.voicevoxcore.blocking.*`: `Onnxruntime` / `OpenJtalk` / `Synthesizer` / `VoiceModelFile` |
| JNI + core | `libvoicevox_core_java_api.so`, shipped in the official AAR (arm64-v8a / x86_64) |
| Inference backend | `libvoicevox_onnxruntime.so` (VOICEVOX build, 1.17.3) |
| Data | `open_jtalk_dic_utf_8-1.11` and `*.vvm` in assets, extracted to private storage on first launch |

Since 0.16 the upstream project ships Java/Kotlin bindings together with an Android AAR and explicitly supports ART in `Dll.loadLibrary()`, so this route is officially sanctioned. The engineering effort sits in asset installation, lifecycle, synthesis scheduling and UI, not in rewriting the native layer.

Three constraints that cannot be worked around:

1. **0.17 `.vvm` files use the quantized vv-bin format.** Microsoft's `onnxruntime-android` rejects them; the VOICEVOX build of `voicevox_onnxruntime` is required.
2. **The ORT version window is fixed**: `LIB_MIN_REQUIRED_MINOR_VERSION = 17`, `MAX_SUPPORTED_MINOR_VERSION = 29`. The VOICEVOX build stops at 1.17.3, which sits at the lower edge but works.
3. **Android only accepts real file paths.** `OpenJtalk(dictDir)` and `VoiceModelFile(path)` reject assets entries, so everything must be extracted; `OpenJtalk.useUserDict()` also requires `TMPDIR` to be set first. The 100 MB `sys.dic` is copied with a 1 MB buffer, otherwise first launch drags.

Synthesis is serialized: one engine instance shared by the UI and the TTS service, so two full model sets never compete for memory. Singing is split at 4096 frames with boundaries only on note starts and about one frame of silence at each seam; joining locates each chunk's `data` block and backfills the RIFF lengths. Rendering runs at roughly 3× realtime — a 50-second song in about 17 seconds, a 5-minute song in about 100.

## Building

```bash
git clone https://github.com/styisme/VoicevoxAndroid.git && cd VoicevoxAndroid
tools/fetch-assets.sh                       # dictionary, 0.vvm, s0.vvm, onnxruntime
./gradlew :app:assembleDebug                # JDK 17 and SDK 34 required
```

Output lands in `app/build/outputs/apk/debug/`, split by ABI:

```bash
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
```

Release builds need `keystore.properties` in the repository root (gitignored; the format is documented at the top of `app/build.gradle.kts`). Without a keystore, use the debug build — same features, different signature, and the two cannot replace each other.

These assets stay out of git (each exceeds GitHub's 100 MB limit) and are fetched by `fetch-assets.sh`: `app/src/main/assets/models/*.vvm`, `app/src/main/assets/dict/`, `jniLibs/*/libvoicevox_onnxruntime.so`.

### Continuous integration

Pushing to `main` or opening a PR runs `.github/workflows/android.yml`: JDK 17 + SDK 34 → unit tests → fetch assets (cached) → build both ABIs → `zipalign` / `aapt2` checks → `tools/check-legal.sh` verifies the bundled license texts → upload artifacts.

Signing credentials come from secrets (`ANDROID_KEYSTORE_BASE64`, `VOICEVOX_STORE_PASSWORD`, `VOICEVOX_KEY_ALIAS`, `VOICEVOX_KEY_PASSWORD`); no keystore is committed. When they are absent the build falls back to a debug prerelease. Pushing a `v*` tag creates a Release with both APKs and `SHA256SUMS.txt`.

### Self-checks

```bash
./gradlew --offline testReleaseUnitTest    # unit tests
bash tools/check-docs.sh                   # trilingual docs and language links
bash tools/check-legal.sh <apk>            # license texts inside the APK
```

## Layout

```
app/src/main/java/com/styisme/voicevoxport/
├─ VoicevoxEngine.kt     engine init and synthesis (ORT → OpenJtalk → Synthesizer → .vvm)
├─ VoicevoxRuntime.kt    process-wide singleton shared by UI and TTS service
├─ AssetInstaller.kt     extracts assets to private storage, versioned
├─ TtsService.kt         the system TTS engine
├─ TtsCompat.kt          handshake details (language, country codes, placeholder voices)
├─ ChatActivity.kt       conversation reading screen
├─ SettingsActivity.kt   settings
├─ PianoRollView.kt      piano-roll drawing and gestures
├─ SongProject.kt        multi-track project model
├─ SongRenderer.kt       segmented rendering, caching, joining
├─ ProjectBinder.kt      format detection and routing (.vvmproj / .vvproj / .ustx / .ust)
├─ LocalApiServer.kt     loopback HTTP service
└─ ZhJa.kt / ZhTone.kt   Chinese reading and tone contours
```

## Known limitations

- Chinese is read with Japanese phonology; the tone option is experimental and is not standard Mandarin.
- Singing depends on the kana inventory, so kanji or Latin lyrics are rejected; tuning offers per-frame f0 offsets only, not a full OpenUtau-style workflow.
- Synthesis is serial: a second request queues behind the one in progress.
- After long-song splitting, seams are a very short silence rather than a continuous waveform — one frame of breath.
- The official catalog is pinned to 0.17.1; newer official packs can be installed from GitHub, but the catalog itself does not update automatically.
- `.ust` pitch bends (`PBS/PBW/PBY`) are not converted, since tools disagree on the vertical axis; one `.ust` file holds one track.

## Licensing and credit

The code is MIT. An APK contains more than code:

| Component | Terms | Notes |
| --- | --- | --- |
| This project's source | MIT | Keep the copyright and license notice |
| `voicevox_core` | MIT (© 2021 Hiroshiba Kazuyuki) | MIT since 0.16; earlier releases were LGPL |
| `voicevox_onnxruntime` | VOICEVOX ONNX Runtime terms | Not MIT; an ONNX Runtime build with additional terms |
| Open JTalk dictionary | Modified BSD (© 2009 NAIST) | Keep `assets/dict/COPYING` |
| Voice models `.vvm` | VOICEVOX voice model terms | Redistribution with an app is allowed; public audio must be credited |

Public synthesized audio must credit `VOICEVOX:character`, e.g. `VOICEVOX:四国めたん`, `VOICEVOX:ずんだもん`, `VOICEVOX:波音リツ`. Reverse engineering and publishing the method, harming authors or third parties, and violating public order are prohibited, and some characters carry extra restrictions.

Settings → Licenses renders the MIT text, the license scope, the third-party list, both VOICEVOX terms and the dictionary `COPYING` verbatim, with a "copy credit" button. These texts are copied from the repository root into `assets/legal/` at build time, so the app and the repository show the same files.

## Contributing

Issues and pull requests are welcome. Read [CONTRIBUTING.en.md](CONTRIBUTING.en.md) first: it covers the build environment, code style, trilingual strings and docs requirements, and the disclosure rules for AI-assisted work (see [AI_DISCLOSURE.en.md](AI_DISCLOSURE.en.md)). Regression samples live in `samples/ustx/`, generated programmatically by `tools/make-test-fixtures.py`, containing no third-party melodies.

## Version

Current 0.44.0 (`versionCode 63`). Per-release changes, fixes and verification data are in [CHANGELOG.en.md](CHANGELOG.en.md).
