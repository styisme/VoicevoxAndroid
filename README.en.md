# VOICEVOX Mobile (Android port / 0.37.0)

[![android](https://github.com/styisme/VoicevoxAndroid/actions/workflows/android.yml/badge.svg)](https://github.com/styisme/VoicevoxAndroid/actions/workflows/android.yml)
[![license: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![version](https://img.shields.io/badge/version-0.37.0-green.svg)](CHANGELOG.md)

[简体中文](README.md) · **English** · [日本語](README.ja.md)

VOICEVOX CORE 0.17.1 packaged as a **fully offline, on-device** Android reader app. No Python, no VOICEVOX ENGINE, no network.

**Docs**: [**User guide (中文 / English / 日本語 wiki)**](https://github.com/styisme/VoicevoxAndroid/wiki) · [Build & CI](#0-whats-in-the-repo--how-to-run-it) · [Local API](docs/API.en.md) · [Changelog](CHANGELOG.en.md) · [Contributing](CONTRIBUTING.en.md) ·
[License scope](LICENSE-SCOPE.en.md) · [Third-party](THIRD-PARTY-NOTICES.en.md) · [Terms translations](licenses/README.md) ·
[AI disclosure](AI_DISCLOSURE.en.md) · [AI development guidelines](docs/AI-DEVELOPMENT-GUIDELINES.en.md)

> The code is **MIT**, but the APK also ships VOICEVOX voice models, the VOICEVOX-built onnxruntime and the Open JTalk
> dictionary. Those three are **not** MIT. What you may do and how to credit is defined only in
> [LICENSE-SCOPE.en.md](LICENSE-SCOPE.en.md).

- Artifacts: `dist/VoicevoxAndroid-0.19.0-arm64-v8a-debug.apk` (232 MB, includes the singing model), `dist/VoicevoxAndroid-0.19.0-x86_64-debug.apk` (for emulators)
- New in 0.2.0: **system-level TTS engine** — once VOICEVOX is selected under "Text-to-speech", any app's `speak()` is rendered locally by VOICEVOX
- Bundled voice models: `0.vvm` (talk, 4 characters / 10 styles: 四国めたん / ずんだもん / 春日部つむぎ / 雨晴はう) + `s0.vvm` (**singing**, ~30 characters, bundled since 0.14.0)
- Minimum OS: Android 8.0 (API 26)
- Dependencies: `jp.hiroshiba.voicevoxcore:voicevoxcore-android:0.17.1` (official AAR, JNI + core inside) + `voicevox_onnxruntime 1.17.3`

## 0. What's in the repo / how to run it

```bash
git clone <this repo> && cd VoicevoxAndroid
tools/fetch-assets.sh      # fetch Open JTalk dictionary, 0.vvm (talk) + s0.vvm (singing), onnxruntime
./gradlew :app:assembleDebug
```

What is *not* in the repo (all ignored by `.gitignore`, because single files exceed GitHub's 100 MB limit):

| Path | Size | How to get it |
| --- | --- | --- |
| `app/src/main/assets/models/*.vvm` | 181 MB | `tools/fetch-assets.sh`, or `VVM_FILES="0.vvm s0.vvm"` |
| `app/src/main/assets/dict/` | 103 MB | same script (open_jtalk dictionary v1.11.1) |
| `dist/*.apk` | 231 MB each | build it yourself, or take it from Releases / a mirror |
| `local.properties` | — | put your local `sdk.dir` here |

Third-party components and licenses: `THIRD-PARTY-NOTICES.en.md`; license boundaries: `LICENSE-SCOPE.en.md`.

### Cloud build (GitHub Actions)

Pushing to `main` or opening a PR runs `.github/workflows/android.yml`: install JDK 17 + SDK 34 → unit tests →
fetch voice models and dictionary (cached) → build arm64-v8a and x86_64 → `zipalign`/`aapt2` checks →
`tools/check-legal.sh` verifies the license texts are actually inside the APK → upload artifact.

Signing is injected from secrets; **no keystore is committed** (and its passwords are never printed):

| Secret | Purpose |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | base64 of release.jks; when missing the build falls back to a debug APK |
| `VOICEVOX_STORE_PASSWORD` | keystore password |
| `VOICEVOX_KEY_ALIAS` | key alias (default `voicevox`) |
| `VOICEVOX_KEY_PASSWORD` | key password |

Pushing a `v*` tag creates a Release with the APKs and `SHA256SUMS.txt`. **All four secrets are configured**, so tag builds are
**properly signed releases** (not prereleases): `apksigner verify` prints the certificate, whose SHA-256 starts with
`44:56:4a` (see the build log next to `SHA256SUMS.txt`).

Without the secrets (e.g. a fork) it publishes a **prerelease debug build**, so it never masquerades as a release.
**The signature differs from the debug builds**, so moving from a test build to a release needs an uninstall first.

Reproduce the same checks locally:

```bash
bash tools/check-legal.sh dist/VoicevoxAndroid-0.19.0-arm64-v8a-debug.apk
```

`samples/ustx/` holds four regression samples for the import feature (see `UstxParseTest`), **generated** by
`tools/make-test-fixtures.py` — plain scales and chords, no third-party melody or lyrics, so they ship under MIT;
`tools/ust2ustx.py` is the UST → USTX converter.

## 1. Porting route: why no Python and no hand-written JNI

Since 0.16 the upstream project ships Java/Kotlin bindings together with an Android AAR, and `Dll.loadLibrary()`
explicitly checks `java.runtime.name == "Android Runtime"` — the path is officially supported:

| Layer | Component | Notes |
| --- | --- | --- |
| Java API | `jp.hiroshiba.voicevoxcore.blocking.*` | `Onnxruntime` / `OpenJtalk` / `Synthesizer` / `VoiceModelFile` |
| JNI + core | `libvoicevox_core_java_api.so` | packaged in the AAR, arm64-v8a / x86_64 |
| Inference backend | `libvoicevox_onnxruntime.so` | **must be the VOICEVOX build**, see below |
| Data | `open_jtalk_dic_utf_8-1.11` + `*.vvm` | kept in assets, extracted to private storage on first run |

So the work here is "data placement + lifecycle + UI", not rewriting the native layer.

## 2. Three pitfalls you must get past

**1) 0.17 `.vvm` files use the quantized vv-bin format; Microsoft's onnxruntime cannot read them**

The first working attempt used `com.microsoft.onnxruntime:onnxruntime-android:1.23.2` and failed with:

```
This ONNX Runtime does not support "vv-bin" format
(note: load/link `voicevox_onnxruntime` instead of `onnxruntime`)
```

Switching to `voicevox_onnxruntime-android-arm64-1.17.3` from `VOICEVOX/onnxruntime-builder` fixed it immediately.
This is **not stated in any official Android doc** and is the easiest place to get stuck.

**2) The ORT version window is hard-coded**

`Onnxruntime.LIB_MIN_REQUIRED_MINOR_VERSION = 17`, `MAX_SUPPORTED_MINOR_VERSION = 29`. voicevox_onnxruntime is only
built up to 1.17.3, so it sits at the bottom edge of the window but works; anything newer has to be compiled yourself.

**3) Two path constraints on Android**

- `OpenJtalk.useUserDict()` requires `Os.setenv("TMPDIR", cacheDir, true)` first, otherwise user dictionaries blow up.
  Already done in `VoicevoxEngine.create()`.
- `OpenJtalk(dictDir)` and `VoiceModelFile(path)` accept **real file paths only**; assets entries have no path, so they
  must be extracted to `filesDir` first. Copy the 100 MB `sys.dic` with a 1 MB buffer, otherwise first launch drags on
  for over ten seconds.

## 3. Project layout

```
VoicevoxAndroid/
├─ app/src/main/
│  ├─ java/com/styisme/voicevoxport/
│  │  ├─ MainActivity.kt       # Toolbar + card UI: voice parameters / text & splitting / local API / log
│  │  ├─ TtsService.kt         # system TTS engine (TextToSpeechService), callable from any app
│  │  ├─ VoicevoxRuntime.kt    # process-wide engine singleton: UI and TTS share it, avoiding a double model OOM
│  │  ├─ VoicevoxEngine.kt     # ORT→OpenJtalk→Synthesizer→.vvm setup and synthesis (synthesis is serialized)
│  │  ├─ AssetInstaller.kt     # extract assets to filesDir, version-marked to avoid recopying
│  │  ├─ WavPlayer.kt          # RIFF parsing + AudioTrack(MODE_STATIC) playback
│  │  ├─ LogStore.kt           # ring-buffer log, the basis for diagnosing silent TTS failures
│  │  ├─ LocaleUtil.kt         # in-app language switching (per-app locale)
│  │  ├─ LocalApiServer.kt     # loopback HTTP server exposing voicebanks via the UtauTTS external-engine protocol
│  │  ├─ EngineApiService.kt   # foreground service for that server (ongoing notification + engine warm-up)
│  │  ├─ SentenceSplitter.kt   # auto sentence splitting / auto line breaking (UtauTTS rules)
│  │  └─ WavMux.kt             # concatenating multiple WAV segments
│  ├─ jniLibs/{arm64-v8a,x86_64}/libvoicevox_onnxruntime.so
│  ├─ assets/dict/             # open_jtalk dictionary
│  ├─ assets/models/0.vvm      # voice model (add or remove freely)
│  ├─ assets/licenses/         # voice model and ORT terms of use
│  ├─ res/values/               # default language = English
│  ├─ res/values-ja/ values-zh-rCN/   # Japanese / Simplified Chinese
│  ├─ res/xml/locales_config.xml      # system "App language" list
│  ├─ res/mipmap-anydpi-v26/ic_launcher.xml  # adaptive icon (base + mic/waveform + monochrome layer)
│  ├─ res/drawable/ic_launcher_foreground.xml / _monochrome.xml
│  ├─ res/menu/main_menu.xml          # language entry on the right of the Toolbar
│  ├─ res/colors.xml                  # same MD3 purple as UtauTTS
│  └─ res/xml/tts_engine.xml          # entry point for the system TTS settings page
├─ app/libs/voicevoxcore-android-0.17.1.aar   # not on Maven Central, pulled via flatDir
└─ tools/                     # SmokeTest.java (same call chain) + PitchProbe.java (measures rate/pitch mapping)
```

## 4. Building

```bash
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk     # needs platforms;android-34 + build-tools;34.0.0

./gradlew assembleDebug
# output: app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
```

Install (device):

```bash
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
adb logcat -s VoicevoxEngine VoicevoxCore     # first extraction logs here
```

Use `app-x86_64-release.apk` (or the debug one) for emulators. Building a release locally needs `keystore.properties` at the
repo root (gitignored; format documented at the top of `app/build.gradle.kts`). Without the keystore, debug builds behave the
same — only the signature differs, so the two cannot overwrite each other.

Assets (dictionary / `.vvm` / `voicevox_onnxruntime`) can be re-fetched with `tools/fetch-assets.sh`; change the
`VVM_VERSION` / `ORT_VERSION` environment variables to switch versions.

## 5. System-level TTS engine (0.2.0)

The skeleton follows the UtauTTS Android port (its 641-line `TtsService` proved to work); only the synthesis layer is
swapped for VOICEVOX.

**Registration**: the manifest service needs all three pieces, or you get "installed but not listed":

```xml
<service android:name=".TtsService" android:exported="true"
         android:label="@string/tts_engine_label"
         android:permission="android.permission.BIND_TTS_SERVICE">
  <intent-filter>
    <action android:name="android.intent.action.TTS_SERVICE" />
    <category android:name="android.intent.category.DEFAULT" />  <!-- without it, no "preferred engine" entry -->
  </intent-filter>
  <meta-data android:name="android.speech.tts" android:resource="@xml/tts_engine" />
</service>
```

**Parameters must actually take effect** (the pitfall the UtauTTS port hit: otherwise "shown, silent, rate ignored"):

| System parameter | VOICEVOX field | Mapping | Measured |
| --- | --- | --- | --- |
| `speechRate` 100/150/60 | `speedScale` | `rate / 100` (clamped 0.3–2.0) | 1.81 s / 1.21 s / 3.02 s — exactly 1.5× and 0.6× |
| `pitch` 100/150/50 | `pitchScale` | `log2(pitch/100)` (clamped ±1.0) | ±0.5 → about 1.37× / 0.71× of F0 |

The semantics of `pitchScale` are not documented; I measured them on the desktop JVM: synthesize a pure vowel at ±0.5
and measure F0 frame by frame — the ratio lands near 2^±0.5, hence the `log2` mapping. Negative lowers, positive raises.

**Other details**:

- Synthesis runs on a dedicated worker thread; `onSynthesizeText` returns immediately and never blocks the Binder thread;
- `onCreate` pre-warms the engine (160 MB of assets plus dictionary/model load), otherwise the first `speak()` caller
  usually gives up before audio arrives;
- Long text is chunked at sentence terminators (60 characters per chunk, up to 64 chunks) and streamed as PCM through
  `audioAvailable`, so the first sound does not wait for the whole paragraph;
- Every request carries a generation counter; after `onStop` old requests exit at chunk boundaries, so stale audio is
  never fed to a new request;
- Each character/style is registered as a system `Voice` (`voicevox-<styleId>`), so you can pick a timbre straight from
  system settings;
- Failures always go to `LogStore` (400-line ring buffer) and logcat — nothing fails silently.

**One honest caveat**: VOICEVOX parses text with Open JTalk (Japanese rules). `ja` is fully supported; for `zh`/`en` I
still report "available", because otherwise many Chinese reading apps that only ask about `zh` would mark the engine
unusable and skip it. The cost is that Chinese is read with Japanese phonology — proper Chinese needs a Chinese
model/front-end, which is a different project.

**Usage**: after installing, go to Settings → System → Text-to-speech → Preferred engine, pick `VOICEVOX (Offline)`,
tap "Listen to an example"; afterwards the read-aloud button in any app (readers, browsers, WeChat Read…) goes through
local inference.

## 6. Multilingual UI (0.3.0)

Built the same way as the UtauTTS Android port — same mechanism, no home-grown wheel:

| Layer | UtauTTS | This project |
|---|---|---|
| Switching API | `AppCompatDelegate.setApplicationLocales()` | same (`LocaleUtil.kt`) |
| Resource layout | English default / `values-ja` / `values-zh-rCN` | same |
| System "App language" | `res/xml/locales_config.xml` | same, listing `en` / `zh-CN` / `ja` |
| Persistence below API 33 | `AppLocalesMetadataHolderService` + `autoStoreLocales=true` | same |
| Entry point | language item in settings | "Language" button top-right of the main screen → PopupMenu |

Points worth knowing:

- The default resources are **English**, not Japanese. Same reason as UtauTTS: when the system language is outside the
  three, English is the safest fallback.
- `LocaleUtil.apply("")` means "follow system"; `current()` normalizes the `toLanguageTags()` prefix to `zh-CN` / `ja` /
  `en`, so `zh-Hans-CN` and `zh-TW` both collapse to `zh-CN`.
- Switching recreates the Activity via AppCompat. The engine is the process-wide `VoicevoxRuntime` singleton and does
  **not** re-read 160 MB of assets — only the strings change.
- Technical log lines (`asset` / `tts` / `ui` in `LogStore`) are always English regardless of UI language: logs are for
  debugging and three mixed languages make them harder to read. All UI text lives in `strings.xml`; no hard-coded
  user-visible strings remain in Kotlin.
- The system TTS engine name is localized too (`tts_engine_label`: `VOICEVOX (Offline)` / `VOICEVOX（オフライン）` /
  `VOICEVOX（离线引擎）`), because the system settings UI reads that resource directly.

## 7. External voicebank engine: serving voicebanks to UtauTTS (0.5.0)

**Course correction**: 0.4.0 made *this app call UtauTTS's local API* — the wrong direction. UtauTTS's design is the
opposite: third-party software **serves its own voicebanks on a local port**, UtauTTS registers it as an "external
voicebank engine", and then UtauTTS handles selection, editing and sentence splitting while synthesis is delegated.
So what is needed here is for **this app to be the server**.

The 0.4.0 client code (`ExternalEngine.kt`) and its UI card were deleted entirely rather than keeping two opposite
directions fighting each other.

### Minimal interface required by the peer (derived from UtauTTS `ExternalEngineClient` / `ExternalEngines.toLocalBank`)

| Endpoint | Purpose |
|---|---|
| `GET /v1/health` | Probe when "adding an engine"; passes when it returns 200 with `ok` not false |
| `GET /v1/voicebanks` | Voicebank list, each with `id` / `name` / `language` / `phonemizers[]` / `sample_rate` / `description` (`icon_url`, `portrait_url` optional) |
| `POST /v1/synthesize` | Returns WAV bytes (`Content-Type: audio/wav`), length must be > 44 |

Synthesis request fields sent by UtauTTS: `text` / `reading` / `voicebank_id` / `language` / `phonemizer` / `settings` /
`mora_durations_ms` / `pitch_offset_cent` / `api_version` / `client`.

### Implementation here

| File | Role |
|---|---|
| `LocalApiServer.kt` | Loopback HTTP server (`ServerSocket` + hand-written HTTP/1.1, `Connection: close`), four endpoints plus a `GET /` info page |
| `EngineApiService.kt` | Foreground service with an ongoing notification; also pre-warms the engine so the first request does not wait for 160 MB of assets |
| `ApiPrefs` | Port (default 8765) / token / on-off |
| "Local API" card on the main screen | Toggle, port, token, copy address, open UtauTTS, live status (port · voicebank count · request count) |

- Voicebank granularity = a VOICEVOX style (`id` is the decimal styleId string), named `character / style`.
- `settings.mora_duration_ms` → `speedScale = 150 / mora_duration_ms` (clamped 0.3–2.0);
  `settings.intonation_strength` → `intonationScale`, passed straight through.
- `mora_durations_ms` / `manual_pitch` are **ignored honestly** and logged: the Open JTalk front-end does not accept
  external syllable timing.
- `pitch_offset_cent` is currently unused (UtauTTS settings carry no pitch either); kept at 1.0.

### ⚠️ Why it fails to connect after installing (not this app — UtauTTS)

The `Cleartext HTTP traffic to 127.0.0.1 not permitted` in the screenshot is thrown by **UtauTTS itself**: it targets
`targetSdk = 35`, its manifest has neither `usesCleartextTraffic` nor `networkSecurityConfig`, and since Android 9 the
platform blocks cleartext HTTP by default — **including 127.0.0.1**. Its `ExternalEngineClient` uses `http://`, so the
"external voicebank engine" feature cannot work in its current release, regardless of who provides the engine.

The fix on the UtauTTS side (two places, no business-logic change):

1. Create `android/app/src/main/res/xml/network_security_config.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<network-security-config>
    <!-- allow cleartext for loopback only; everything else stays blocked -->
    <domain-config cleartextTrafficPermitted="true">
        <domain includeSubdomains="false">127.0.0.1</domain>
        <domain includeSubdomains="false">localhost</domain>
    </domain-config>
</network-security-config>
```

2. Add `android:networkSecurityConfig="@xml/network_security_config"` to `<application>` in
   `android/app/src/main/AndroidManifest.xml`.

## 7b. UI rework, icon, auto splitting and line breaking (0.5.0)

### Icon

`res/mipmap-anydpi-v26/ic_launcher.xml` (adaptive icon: `#101A24` base + mic/waveform foreground + Android 13
monochrome layer). Pure vector, no bitmaps, so it is sharp at any dpi and needs no per-density PNGs. `roundIcon` matches.

### UI

Rearranged after the UtauTTS Android port skeleton — no longer one long page of stacked controls:

- `CoordinatorLayout` + `AppBarLayout` + `MaterialToolbar` (language switch on the right, mirroring its `main_menu`)
- `NestedScrollView` + `Widget.Material3.CardView.Filled` cards
- Inputs use `Widget.Material3.TextInputLayout.OutlinedBox(.ExposedDropdownMenu)`; the character picker moved from
  `Spinner` to `MaterialAutoCompleteTextView`
- Three button tiers: primary `Button`, secondary `TonalButton`, tertiary `TextButton`
- Palette switched to the UtauTTS MD3 purple (`#6750A4`), so the two apps look like siblings

### Auto splitting

`SentenceSplitter.kt` is a straight port of UtauTTS's `SentenceSplitter.java` (rules unchanged):

1. Every newline breaks;
2. Break after sentence terminators `。！？；…!?;`; an English period only counts when followed by whitespace or end of
   text (`3.5` and `example.com` stay intact);
3. If a sentence exceeds 48 characters, cut again at the nearest 、/，/, / space / colon.

With "auto split" on, synthesis becomes **per-sentence synthesis + concatenation**: each sentence goes to the engine
separately (Open JTalk's intonation over very long sentences is unreliable anyway), `WavMux.concat()` joins the `data`
chunks (mismatched `fmt` raises an error instead of producing noise), and the progress bar shows "synthesizing 3 / 7: …".

### Auto line breaking

`wrapAtSentenceEnds()`: inserts `\n` only after each sentence terminator and touches nothing else. Consecutive
terminators ("！？", "……") get a single insert at the end, and positions that already have a newline are skipped.
This edits the text box content itself, so you can keep adjusting delivery by hand.

## 7c. Conversation page (0.6.0, redone against the original UtauTTS in 0.7.0)

The launch screen changed from "synthesis settings" to a conversation page, and settings dropped to a second-level page
reached by the gear icon (with a back arrow).

**0.6.0 shipped a chat-bubble stream that looked nothing like UtauTTS**: the original is "one message = one card", each
card carrying its own voicebank dropdown, editable body, status line, read-aloud button and a ⋮ menu. 0.7.0 rebuilt it
following `res/layout/item_chat_card.xml`:

| Area | Implementation |
| --- | --- |
| Top | Voicebank dropdown, hint "voicebank used for this message"; a status line below ("Restored N messages.", "Imported N sentences") |
| Card header | 44dp round avatar + `Dense.ExposedDropdownMenu` voicebank picker + ⋮ menu |
| Card body | Borderless `TextInputEditText`, `BodyLarge`, max 8 lines, selectable; editing immediately marks "modified, tap read-aloud to apply" |
| Card footer | Status line (pending / synthesizing 1/3… / playing 1/3… / done) + "Read aloud" text button |
| Card menu | Read aloud, play from this sentence, move up, move down, delete |
| Bottom | Multi-line input (max 4 lines) + "Stop" + "Send" |

**The one substitution**: UtauTTS uses character artwork on the left of each card and as the background; this project
ships no artwork, so it uses "first character of the name + one fixed pastel circle per character" and a very light
vertical gradient background (`bg_chat_gradient.xml`). Real artwork would require a commissioned artist or per-character
terms — a resource problem, not a code problem.

Playback still follows the original: `Synthesis → MediaPlayer.onCompletion → next sentence`, continuing sentence by
sentence inside a card; the `generation` counter invalidates in-flight results that get interrupted.

**Draft persistence**: every add/edit/delete writes the `{text, style}` list to `filesDir/chat_draft.json` (on a worker
thread); next launch restores it and shows "Restored N messages." in the status line. Clearing the conversation clears
the draft too.

## 7d. `.vvproj` import / export (0.7.0)

`.vvproj` is the VOICEVOX editor project format: UTF-8 JSON `{appVersion, talk:{audioKeys,audioItems}, song:{...}}`,
where each `audioItem` is `{text, voice:{engineId,speakerId,styleId}, query:{accentPhrases,...}}`. This project handles
the talk track only, never `song`.

- **Export** (⋮ → Export .vvproj, via SAF `CreateDocument`, no storage permission): each card calls
  `VoicevoxEngine.createQuery()` so the engine parses it right then, and the real AudioQuery is serialized into `query`.
  So when the editor opens it, mora durations and pitch curves are the engine's own output, not something invented here.
  A sentence that fails to parse is skipped and logged; the rest still export. File name
  `voicevox-chat-<timestamp>.vvproj`.
- **Import** (⋮ → Import .vvproj, `OpenDocument`, `*/*`): accepts both `talk.*` and the older top-level
  `audioKeys/audioItems`; maps `voice.styleId` back to a same-named style when possible (otherwise the currently selected
  style), creating one card per item and writing the draft. Empty/unopenable sentences count as skipped, and the status
  line reports "Imported N sentences (skipped M empty)".
- To be explicit: on import only **text + styleId + the four coefficients (speed/pitch/intonation/volume)** are used;
  per-mora durations and pitch points are not restored, because VOICEVOX CORE's Java binding offers no manual mora
  editing beyond "synthesize a given query", so restoring them would be meaningless. Export is complete, because the
  query is produced by the engine itself.

## 7e. On-demand voicebank download + localized names (0.8.0)

### Why not bundle everything

The official `voicevox_vvm` 0.17.1 talk set is **27 `.vvm` files, 53 characters, 138 styles, about 1.65 GB** (the
singing `s0.vvm` is not included; this port is talk-only). Neither shipping 1.65 GB in an APK nor making users pull it
from a CDN is reasonable.

Hence: **catalog built in + per-package on-demand download**.

- `VoiceCatalog.kt` is the full catalog and is **not hand-typed**: generated by fetching only the first 128 KB of each
  `.vvm` zip header over HTTP Range and reading `metas.json` (stored uncompressed inside the zip, plain text). Regenerate
  it when versions change.
- Only `0.vvm` (59 MB, 四国めたん / ずんだもん / 春日部紬 / 雨晴はう, 10 styles) ships in the APK as a fallback: without it
  the engine cannot start on first launch, so the voicebank page marks it "bundled" and non-deletable.
- The other 26 packages download from the "Voicebanks" page (`VoicebankActivity`) into `filesDir/voicevox/models/`, from
  `https://github.com/VOICEVOX/voicevox_vvm/releases/download/0.17.1/<key>.vvm`.
- Downloads write `.part` first and rename only after a length check; on completion the model is **hot-loaded** into the
  running engine (`VoicevoxEngine.loadModel`), and returning to the conversation page refreshes the dropdown on
  `onResume` — no restart.

### Localized names

VOICEVOX has no official Chinese/English names, so a fixed transliteration table is used (four tables in `VoiceCatalog`:
character × zh/en, style × zh/en):

- UI language **Japanese** → original text (`ずんだもん / ノーマル`)
- **Chinese** → `俊达萌 / 普通`, `春日部紬 / 傲娇`
- **English** → `Zundamon / Normal`, `Kasukabe Tsumugi / Tsundere`
- Names missing from the table **fall back to the engine's original string**, never an empty string.

The language comes from `LocaleUtil.displayLanguage()`: a manually chosen language wins; with `AUTO` it follows the
system (Chinese→zh, Japanese→ja, everything else→en).

### Card binding changed

Cards used to store "the index of the voicebank in the list"; once a new package was downloaded the list grew and the
index pointed at someone else. 0.8.0 stores **styleId** in every card and in `UiPrefs` (e.g. `3` = ずんだもん/ノーマル);
styleId is unique and stable across the whole catalog, and old drafts already stored the `style` field as styleId, so
this is backward compatible.

## 7f. Continuous playback / export all audio (0.8.0)

- **Continuous playback** (menu "Continuous playback"): pushes all non-empty cards into a queue and reads them one by
  one, skipping empty cards; pressing again mid-playback restarts from the first card (`generation` increments and
  invalidates in-flight results).
- **Export all audio** (menu "Export all audio"): SAF `CreateDocument("application/zip")`; inside each card sentences
  are still split by `SentenceSplitter`, synthesized one by one and joined by `WavMux` into a single WAV, then zipped by
  `ZipOutputStream` as `01_<first 16 chars>.wav` — the whole conversation's audio in one delivery. Entry names replace
  `\ / : * ? " < > |` and whitespace with `_` so extraction does not break on any platform.

## 7g. Auto-follow while reading (0.9.0, ported from UtauTTS `auto_follow`)

In UtauTTS this is called "auto follow while reading" and behaves like auto page-turning: whichever card is being read
scrolls into view, and the sentence currently being read gets a pale yellow background. If the user scrolls up to look
back, it does not fight for 2.5 seconds and only updates the highlight in the background.

Port points (matching `ChatActivity.java`'s `followCard` / `setActiveCard` / `highlightSentence` / `scrollCardIntoView`):

- **Toggle**: ⋮ menu "Auto-follow while reading" (checkable), persisted as `auto_follow` in `ui_prefs`, on by default.
- **Outline**: the playing `MaterialCardView` gets `strokeWidth=2dp`, `strokeColor=#6750A4`, others reset to 0; outline
  only, background untouched, so cards still look like Filled style.
- **Sentence highlight**: `SentenceSplitter` trims, so positions cannot be accumulated by length; it advances with
  `indexOf` in order instead (`sentenceRange`). If not found, no highlight rather than a wrong one.
- **Yielding**: `chatScroll.setOnTouchListener` only records `ACTION_DOWN/MOVE` timestamps and returns `false` without
  consuming events; scroll requests within 2.5 seconds are dropped.
- **Scrolling**: if the card is already fully visible, do nothing; otherwise `smoothScrollTo(top - 12dp)` so the card is
  not jammed against the top edge.
- **Timing**: `beginCard` scrolls once (so "scroll to bottom" in long conversations does not push the playing card out),
  `playFile` follows on every sentence, and `finishCard` / `finishConversation` / `stopAll` clear the outline and
  highlight.

## 7h. Separating single-sentence synthesis from settings (0.10.0)

The single `MainActivity` (titled "Synthesis settings") used to hold both "one sentence → WAV" and "local API / port /
token / language / log". The two refresh at completely different times: synthesis only cares whether the engine is
ready, settings care about port, connection count and language. 0.10.0 split it into two pages:

| Page | Class | Content | How to open |
| --- | --- | --- | --- |
| Single-sentence synthesis | `MainActivity` | Voicebank dropdown + speed/pitch/intonation + text box + split toggle/auto line break + synthesize & play / export WAV + progress/status | Conversation ⋮ → "Single-sentence synthesis" |
| Settings | `SettingsActivity` (new) | Local API (toggle, port, token, copy address, open UtauTTS, self-test, status line) + voicebanks / UI language / single-sentence entries + log | Gear on the conversation page; pages cross-link |

- Layouts split into `activity_main.xml` (synthesis only) and the new `activity_settings.xml`; `main_menu.xml` deleted
  (the synthesis page no longer needs a menu — all configuration lives in settings).
- Language switching moved from the synthesis menu to settings (`btnLanguage`, showing "UI language: 中文" and opening a
  `PopupMenu`); the conversation menu item stays. Both write `LocaleUtil`, so behaviour is identical.
- The API self-test, connection count and per-second status refresh moved to settings unchanged (`api_status_on` still
  takes 4 arguments).

## 7i. Green theme + the full system read-aloud settings (0.11.0)

### Theme color

The MD3 palette moved from purple to green, in the same hue family as the official icon base `#A5D4AD`: primary
`#2E6B45`, container `#B0F1C6`, `onPrimaryContainer #06210F`, surface `#F7FBF4`. The two purple values hard-coded in the
conversation page (card outline, avatar text) now read `R.color.md_primary` / `md_on_primary_container`, so future theme
changes only touch `colors.xml`.

### System read-aloud: porting the whole UtauTTS TTS settings set

UtauTTS's TTS capability has two parts: `TtsService` (the TextToSpeechService implementation) and `SynthSettings` plus
four cards in its settings page. 0.11.0 completes both:

- `TtsPrefs`: fields, defaults (mora 120 / pause 180 / lead 0 / intonation 4.0), ranges and SharedPreferences keys all
  mirror `SynthSettings`, so both apps sound the same out of the box.
- `VoicevoxEngine.synthesizeForTts()`: every setting really lands in the `AudioQuery` (not decoration):

| Setting | Where it lands in VOICEVOX |
| --- | --- |
| mora length | scales every `mora.vowelLength` proportionally (`consonantLength` likewise) |
| pause between sentences | every `accentPhrase.pauseMora.vowelLength`; the last sentence writes `postPhonemeLength` |
| leading silence | `prePhonemeLength` |
| intonation | `intonationScale = intonation / 4` (4.00 = neutral) |
| boundary tone | when off, clears `isInterrogative`, so no rising tail |
| stretch to fit | on: this layer scales mora lengths with `speedScale=1`; off: left to `speedScale` |
| pause context | on: interrogative 1.3×, first sentence 0.9×; off: uniform baseline |
| timing warp | on: proportional to the original rhythm; off: all moras equal length (mechanical but predictable) |
| micro prosody | hashed per index, ±3% pitch jitter per mora, stable within a sentence |

`TtsService` now uses this path too: voice priority "system Voice > voicebank chosen in settings > the engine's first
style", speech rate multiplies mora and pause lengths (matching UtauTTS's `scaledSettings`), pitch still goes through
`pitchScale`.

### UI

New `TtsSettingsActivity` (settings → "System read-aloud"), card order matching the original: system read-aloud
(voicebank dropdown + open system TTS settings + **preview**) → duration (three sliders) → intonation (slider + two
switches) → waveform (three switches) → restore defaults. Preview synthesizes one sentence with the current parameters
and plays it immediately, so you hear the difference right away.

### Desktop verification (actually run, not guessed)

`.work/dl/ttsmap/TtsMapTest.java` runs the same rewrite logic on the JVM against 0.vvm:

```
[base]   bytes=241196 phrases=7
[mapped] bytes=276524 mora120=5.76s base=5.024s
[slow]   23.381s        # mora 600ms
[flat]   6.571s         # timingWarp off, equal length
```

Conclusion: these fields are writable, synthesis raises no validation error after rewriting, and durations really follow
(5.0 s → 23.4 s for the same sentence).

## 7j. Per-syllable editing + batch editing (0.12.0, ported from the UtauTTS editor)

### Entry points

**Long-press the voicebank avatar** on a conversation card opens the editor (matching UtauTTS `ChatActivity`'s
`avatar.setOnLongClickListener → openEditor`); the ⋮ menu also has "Per-syllable editing…" and "Batch editing…", both
leading to the same page.

### Why the piano roll was not ported

UtauTTS's editor is a hand-drawn piano roll editing per-syllable cents and millisecond durations in its Go engine.
VOICEVOX's editing unit is also the mora, but the data source is `AudioQuery`, where the writable fields are:

| Field | Meaning | How this project edits it |
| --- | --- | --- |
| `Mora.pitch` | **log pitch** (ln Hz; measured 300 Hz ≈ 5.70, 0 = devoiced) | +n semitones = `pitch + n·ln2/12` |
| `Mora.vowelLength` | vowel segment length (seconds) | multiplied by the duration factor |
| `Mora.consonantLength` | consonant segment (seconds, may be null) | multiplied identically |

So the UI is "syllable strip + two sliders for the selected syllable (pitch in cents / duration factor) + two sliders for
the whole sentence (transpose in semitones / time scale)" — semantically one-to-one with a piano roll, without
introducing hand-drawn curves.

### A pitfall to remember: in log space you add, not multiply

The first version wrote "raise n semitones" as `pitch * 2^(n/12)` (thinking "scale = raise"), and the desktop run exposed
it: a 354 Hz syllable raised 6 semitones became **4039 Hz**. Because `pitch` stores ln(Hz), multiplying scales the
logarithm too and explodes exponentially. The correct form adds `n·ln2/12`; the same syllable becomes 501.9 Hz
(= 354 × 1.414), as expected.

Also: syllables with `pitch == 0.0` are **devoiced** and always skipped — they must not be turned into voiced notes. After
editing, values are clamped to `[2.0, 9.0]` (about 7 Hz – 8 kHz) so pushing the slider twice cannot reach illegal values.

### Edited cards must be synthesized as a whole sentence

Per-syllable indices are built from the **whole sentence's** `AudioQuery`; if the card still used auto-splitting, the
indices would be misaligned with the per-sentence queries. So when `VoiceEdit.isEdited` is true, `beginCard` degrades
`sentences` to `[card.text]` (the same rule as UtauTTS). Audio export and `.vvproj` export also follow the whole sentence
and the edited curve.

### Batch editing (something UtauTTS does not have)

With several cards selected: short tap "Apply" = **stack** on each card's current values (0 semitones / ×1.00 means no
change), long press "Apply" = **overwrite** with the slider values; optionally replace the voicebank for all; a separate
"Clear edits" restores the engine's automatic prosody. Per-syllable offsets stay with their own card, and "apply to all
cards" broadcasts only the two sentence-level values.

### Drafts and compatibility

Each `chat_draft.json` entry additionally stores `pitch` / `scale` / `mora_pitch` / `mora_length`; old drafts missing
those keys fall back to `0 / 1.0 / empty`, so nothing becomes unreadable.

### Desktop verification

`.work/dl/ttsmap/EditTest.java` (isomorphic to `applyEdit`) runs 0.vvm on the JVM:

```
[base]   5.024s
[edited] 5.067s      # syllable 2 +6 semitones, ×1.6 duration; that syllable 354 → 501.9 Hz, 0.100 → 0.114 s
[whole]  7.115s      # whole sentence +5 semitones, ×1.5
```

## 7k. Installing voicebanks from the official GitHub repo (0.13.0)

### Why an extra "repo" layer

`VoiceCatalog` is a 0.17.1 catalog written at **compile time** (27 packages); the upside is a complete offline list with
correct sizes and character names, the downside is that a new upstream release — or a package not in the table (future
characters) — cannot be installed. So `VoicebankSource` reads `github.com/VOICEVOX/voicevox_vvm` at runtime.

### Three data paths, degrading in order

| Path | URL | Provides | Limitation |
| --- | --- | --- | --- |
| GitHub REST API | `api.github.com/repos/VOICEVOX/voicevox_vvm/releases`, `/releases/tags/<tag>` | tag, `size` (exact bytes), `digest` (`sha256:`) | 60 requests/hour per IP unauthenticated; measured rate-limited |
| releases.atom | `github.com/.../releases.atom` | tags and timestamps only | no auth, no rate limit |
| expanded_assets page | `github.com/.../releases/expanded_assets/<tag>` | asset rows for that tag: file name, `sha256:`, display size (**base 1024**) | needs HTML parsing; falls back to cache if the structure changes |

When all three fail, the cache under `filesDir/github/` (`releases.json`, `assets-<tag>.json`) is used, so the last known
list is available offline.

### Download: resume + sha256 + hot load

- If a `.part` file exists, `Range:` is sent from its length; a 206 continues writing, a 200 clears and restarts
  (`VoicebankStore.downloadAsset`).
- When the official asset carries `sha256:`, the digest is compared after download; a mismatch deletes the file and
  reports an error.
- Size fallback: more than 1 KB short of the declared length counts as failure; the progress percentage prefers the
  server's `Content-Length`, because the "56.6 MB" on the page is a rounded display value.
- Only after verification does `.part → final name`, then `load()` hot-loads it into the running engine — no restart.

Measured (local curl): `Range: 0-1048575` returns `206 / bytes 0-1048575/59308488`; after a full download the `sha256`
matches `sha256:ecd35374…` on the page exactly, so the official digests are usable.

### UI

A new "Install from GitHub…" entry in the voicebank page opens `GithubVoicebankActivity`: a version dropdown at the top
(latest by default, with "Refresh" to force a network hit), one `.vvm` per row (known packages show character names,
unknown ones show the file name; singing `s*.vvm` files are labelled "for singing" — `s0.vvm` has been bundled since
0.14.0), and a "Download / Reinstall" button. After installing, packages outside the catalog appear in an "Other
installed" section on the voicebank page and can be deleted.

## 7l. Singing (0.14.0, modelled on the OpenUtau piano roll)

Said up front: **the officially open-sourced VOICEVOX has no singing**. The VOICEVOX editor only does talk
(`createAudioQuery` / `synthesis`); VOCALOID-style singing is an interface `voicevox_core` only gained after 0.16 with no
UI to match. The real piano roll is OpenUtau (also built on voicevox_core) and VOICEVOX's own `voicevox_song` (closed
source). So this version's UI learns from OpenUtau mobile while the engine uses voicevox_core's singing interface.

### Two keywords on the engine side: teacher and singer

The singing chain has two steps, and the two steps use **different** styles:

```
Score (notes + kana lyrics) --createSingFrameAudioQuery(teacherStyle)--> FrameAudioQuery
FrameAudioQuery             --frameSynthesis(singerStyle)-------------> WAV
```

- The "teacher" lays out the score (`sing` or `singing_teacher` types). In the official `s0.vvm` only **波音リツ
  ノーマル (6000)** is `sing`.
- The "singer" makes sound (`frame_decode` type). In `s0.vvm`, dozens work: 3002 四国めたん through 3074 琴詠ニア.
- Trying `3002` as a teacher yields `StyleNotFoundException`, whose message states only `[singing_teacher, sing]` is
  accepted.
- Every style in `0.vvm` is `streaming_talk` and cannot sing at all — so singing requires `s0.vvm`, which is why it is
  bundled and why the APK grew from 97 MB to 231 MB.

### Frame rate (measured, not read from docs)

A 4200-frame output is `44.800` seconds, and the `f0` array length equals the frame count exactly:

```
1 frame = 256 samples @24kHz = 10.6667 ms, 93.75 frames/second
```

Hence `SECONDS_PER_FRAME = 256.0 / 24000.0`, and `SongScore.framesOf(tick)` rounds by it.

### A constraint you must respect: rest at both ends

`Score.validate()` rejects three kinds of score: not starting with a rest, not ending with a rest, gaps between notes.
So `SongScore.toEngineScore()` does four things:

1. Insert at least `max(gap, 0.05s)` of silence before the first note;
2. Fill every gap between adjacent notes with rests (anything under one frame counts as one, otherwise the engine sees a
   discontinuity);
3. Append `0.05s` of rest at the end;
4. Merge USTX `+` (tie) into the preceding note of the same pitch.

A desktop replica of the same algorithm (`.work/dl/ttsmap/SongDemo.java`): 6 notes `ドレミファソら`, 120 BPM, 4/4 →
8 engine notes (5 frames rest + 6×47 frames + 5 frames tail rest = 292 frames); `createSingFrameAudioQuery(6000)` passes,
`frameSynthesis(3002)` outputs 149548 B / 24 kHz / mono / **3.115 s**, matching 292 × 10.667 ms exactly.

### UI (learning from OpenUtau mobile)

`SongActivity`: top toolbar + singer dropdown + BPM field + a hint line, `PianoRollView` in the middle, transport bar at
the bottom (play / stop / status / zoom).

Piano roll numbers: keyboard width 46 dp, pitch range MIDI 24–108, key height 34 dp, one beat 96 px by default (zoom
0.25×–4×).

Gestures follow OpenUtau conventions:

| Action | Result |
| --- | --- |
| Tap empty space | Add a note at the nearest 1/16 beat, lyric copied from the previous note (default "ら") |
| Drag note body | Move (snaps to 1/16 beat horizontally, semitones vertically) |
| Drag right edge | Change duration (minimum 1/16 beat) |
| Long-press note | Dialog to edit lyric / pitch / delete |

Dragging remembers the original value at touch-down plus total displacement instead of accumulating per frame, so finger
jitter cannot fling notes away.

Lyrics accept **kana only** (`Kana.isSingable`): `SongNote.lyric` stores hiragana, and `Kana.toKana()` converts to katakana
before sending — voicevox_core's singing model wants katakana and fails to parse kanji or English.

### Import / export (`.ustx` / `.ust` / `.vvproj`)

All three formats are read and written by hand against the official schema; no YAML library was pulled in (USTX only
uses a narrow slice of YAML).

`.ustx` (OpenUtau):

```
ustx_version / resolution: 480
tempos[{position,bpm}] / time_signatures[{bar_position,beat_per_bar,beat_unit}]
tracks[]{singer, phonemizer, track_name, mute, solo, volume, pan}
voice_parts[]{position, duration, track_no, notes[]{position, duration, tone, lyric, pitch}}
```

Keys come in **two spellings**: OpenUtau writes snake_case (`voice_parts` / `track_name`) while the C# properties are
camelCase (`voiceParts` / `TrackName`). Since 0.22.1 `UstxFile.parse` strips `_`/spaces and lower-cases before comparing,
so both work (0.22.0 only accepted the latter and threw `no note found in .ustx` on real projects). List items are told
apart by indent: OpenUtau puts parts at column 0 and notes at 2, older exports of this app used 2 and 6, and both must
parse. `+` in lyrics is kept for `toEngineScore()` to merge; unparsable lines are counted in `skipped` and reported.
`UstxFile.build` writes the **real OpenUtau keys**, so the file opens on desktop (singer left empty, OpenUtau calls
`USinger.CreateMissing()` to locate a voicebank).

`.ust` (legacy UTAU project, 0.23.0):

```
[#SETTING] Tempo=164.00 ...
[#0001] Length=240 / Lyric=た / NoteNum=70
```

UST has **no position field**: a note's position is the sum of every preceding `Length`, so `UstFile.parse` accumulates
in block order. `Lyric=R` (some tools write `-`) is a rest — the cursor advances and no note is produced, so it becomes
silence after import; `を → お / ゐ → い / ゑ → え` are normalised (the VOICEVOX score rejects "ヲ"); `PBS/PBW/PBY` pitch
bends are not converted because tools disagree on the vertical unit (semitone vs cent). Encoding degrades BOM → strict
UTF-8 → Shift-JIS, so old Japanese projects need no transcoding first. One `.ust` holds a single track: pick several
files to merge them into several tracks named after the files.

`.vvproj` (VOICEVOX editor):

```
appVersion / talk{audioKeys,audioItems} / song{tpqn, tempos, timeSignatures, tracks{id:track}, trackOrder}
track = name, singer{engineId,styleId}, singingTeacher{styleId}, notes[]{id,position,duration,noteNumber,lyric},
        pitchEditData[], volumeEditData[], phonemeTimingEditData{}, solo, mute, gain, pan
```

Note the note field is **`noteNumber`** (not `tone`), and `lyric` may be empty. `pitchEditData` / `volumeEditData` are
written as empty arrays and the editor fills in defaults; import reads `singer.styleId` and switches the singer
automatically when that style exists on the device.

WAV export has its own entry point (same `frameSynthesis`, writing straight to a SAF output stream).

### Entry points

- Settings → "Singing…"
- Conversation overflow menu → "Singing…"

### How the bundled model gets into the APK

`s0.vvm` (124 MB) goes into `assets/models/`, and `AssetInstaller`'s `BUNDLE_VERSION` moved from `0.17.1-1` to
`0.17.1-2` — only upgrading users re-extract and get the singing model. Because `.vvm` is declared `noCompress += "vvm"`
in `build.gradle.kts`, `assets.openFd().length` can be compared and extraction skipped when lengths match, avoiding
copying 124 MB on every launch.

### Known limits

- Attention is O(n²): at 36000 frames ORT asks for about 11 GB in one go and fails. Songs up to ~1 minute are fine;
  longer ones need chunking (no auto chunking yet).
- No `pitchEditData` curve editing (OpenUtau's tuning pencil); only note pitch and duration.
- Playback is "render the whole song, then play", so long songs have an obvious delay before the first note.

## 7m. Auto chunking for long songs + tuning pencil (0.15.0)

### Why chunk: O(n²) attention

`frameSynthesis` attention grows with the square of the frame count. The 0.14.0 pitfall: at 36000 frames ORT demands
about 11 GB. Back-solving gives roughly 8.5 bytes of attention buffer per frame²:

| Frames per chunk | Duration (≈) | Attention buffer |
| --- | --- | --- |
| 2048 | 21.8 s | ≈ 35 MB |
| 4096 | 43.7 s | ≈ 142 MB |
| 8192 | 87.5 s | ≈ 570 MB |
| 12000 | 128 s | ≈ 1.2 GB |

Hence `SongRenderer.DEFAULT_MAX_FRAMES = 4096`: 43.7 seconds per chunk, ~142 MB of buffer, which phones can afford, and
few enough seams that they are not obvious.

### Where to cut: note boundaries only

`SongScore.chunks(maxFrames)` groups by accumulated frames and **only cuts at note starts**, never splitting a syllable.
For each chunk:

1. Note positions are shifted to 0;
2. The tuning curve is shifted with the chunk, with an interpolated point added at each end so curves connect across
   chunks;
3. Leading/trailing silence shrinks from the whole song's 0.05 s to **0.011 s (about one frame)** — the engine requires
   rests at both ends, but one frame is enough between chunks, which sounds like a breath rather than a break.

### Joining: a hand-written 44-byte WAV header

`frameSynthesis` returns a complete WAV per chunk. Joining locates the `data` chunk per file (not assuming a 44-byte
header) and writes PCM sequentially into one file; because the total length is unknown until all chunks are written, the
header is written first and the `RIFF` and `data` little-endian lengths are back-filled via `RandomAccessFile.seek` at the
end.

### Tuning pencil

0.14.0's `synthesizeSong` did query and synthesis in one call, so intermediate results were unavailable and pitch could
not be edited. 0.15.0 splits the engine interface in two:

```
createSingFrameQuery(score, teacher) -> FrameAudioQuery（f0 is a writable float[], in Hz）
frameSynthesize(query, singer)       -> WAV
```

- UI: a "Tune" toggle on the transport bar; when on, the finger becomes a pencil. Drag horizontally across notes, and the
  vertical axis decides "how many semitones up/down relative to this note", range ±12, quantized to 1/16 beat and 0.1
  semitone.
- Apply: `f0[i] *= 2^(semitone/12)` (in log space you **multiply** — same origin as the 0.12.0 syllable-editing pitfall);
  `f0[i] <= 0` (rests / devoiced) is skipped.
- Frame↔tick mapping: frame i = `(i - leading rest frames) * 256/24000` seconds, and the engine's frame count equals the
  sum of note frames (measured: 292 frames = 292×256 samples), so the mapping is exact.
- Clearing: menu "Clear tuning".

### Export compatibility

- `.vvproj`'s `pitchEditData` is officially `z.array(z.number())`, **absolute Hz per frame**, with a sentinel for no data
  (`-1` here). Export converts "relative semitones" via `440 * 2^((n-69)/12) * 2^(off/12)`; import converts back to
  semitones and merges per 1/16 beat (otherwise a 5-minute song would generate hundreds of thousands of points).
- `.ustx` tuning points are `pitch.data: [{x: ms relative to note start, y: 0.1 semitone}]` + `snapFirst`; export adds one
  interpolated point at each end of every note. Import does not yet read the USTX pitch section (writing works in
  OpenUtau; reading ignores tuning).

### Desktop verification (a real 50-second song this time)

`.work/dl/ttsmap/SongLong.java`, 100 notes × 0.5 s = 50 s, chunked at 4096 frames:

```
chunks=2  frames=4091/613
chunk 0 f0=4091  pcm=2094592
chunk 1 f0=613   pcm=313856  tunedFrames=613   （whole chunk +3 semitones）
totalFrames=4704  pcmBytes=2408448  seconds=50.176  renderMs=16761
```

- Total frames equal the sum of chunk frames (4091+613=4704), so chunking neither dropped nor duplicated frames;
- 50.176 s ≈ 50 s plus the two chunks' head/tail silences (4 × ~11 ms plus gap fills) — consistent;
- Rendering 16.8 s for 50 s ≈ **3× realtime**; a 5-minute song takes about 100 s;
- All 613 tuned frames had f0 multiplied by `2^(3/12)`, and no rest frames were touched.

## 7n. Multi-track projects + audio tracks (0.16.0, targeting OpenUtau)

### Data structure

```
SongProject(title, tempo, tpq, tracks[], activeIndex)
  └ SongTrack(name, score{SongScore}, singerStyleId,
              mute, solo, gainDb, pan,
              audioPath?, audioSeconds, peaks)
```

- Singing track: `audioPath == null`, content is a `SongScore` (notes + tuning curve), rendered by the engine;
- Audio track: `audioPath` points at the decoded "24 kHz mono WAV" cache created on import, `peaks` holds 512 waveform
  buckets, and it is just a mix source at render time — never passed to the engine.

`SongProject.syncTempo()` propagates tempo/resolution into every track's `SongScore` (engine queries need it); otherwise a
track that was not activated after a BPM change would still use the old tempo.

### How audio tracks get in

`AudioImporter`: `MediaExtractor` finds the first audio track → `MediaCodec` decodes → per-frame averaging of channels into
mono → **streaming linear interpolation** resampling to 24 kHz → write WAV (44-byte header reserved, length back-filled).
Streaming rather than "read everything into a FloatArray": 10 minutes of 48 kHz stereo is 115 million samples, i.e. 460 MB
as floats.

After import, 512 peak buckets are computed (max absolute value per bucket) and drawn on the piano roll as "audio block +
waveform".

### Mixing (targeting OpenUtau's per-track volume/pan)

`SongRenderer.renderProject()`:

1. Filter with `audibleTracks()`: drop muted tracks; if any track is soloed, only solo tracks remain;
2. Each singing track is rendered as before in 4096-frame chunks into 24k mono temp files; audio tracks use the cache
   directly;
3. Read each track in blocks (4096 samples), `v = s * 10^(gainDb/20)`, then compute left/right gains from
   `pan ∈ [-100,100]`: left = `pan<=0 ? 1 : 1-pan`, right = `pan>=0 ? 1 : 1+pan` (both 1.0 at center; only the side you
   pan away from attenuates);
4. Sum, clip, write a **stereo** WAV (24 kHz / 16-bit / 2 channels).

The timeline length is the maximum across tracks; shorter tracks simply leave silence.

### UI

- A track strip appears at the top: buttons like `1 Track1 M S`; tap = switch track, long-press = track settings;
- Track settings: name, gain dB (-60..12), pan -100..100, mute, solo, singer (singing tracks), delete;
- "＋Track" adds a singing track, "＋Audio" imports audio via SAF;
- Switching to an audio track turns the piano roll into an audio block (waveform + file name) and disables the tuning
  pencil.

### Format mapping

| Format | Multi-track | Audio tracks | Mix parameters |
| --- | --- | --- | --- |
| `.vvproj` | `song.tracks{}` + `trackOrder[]`, one set of notes/pitchEditData per track | not written (the VOICEVOX editor has no audio tracks) | `gain` / `pan` / `mute` / `solo` |
| `.ustx` | `tracks[]` + one `voiceParts[]` per singing track (`trackNo` reference) | not written (`waveParts` requires the audio file next to the project, which SAF cannot provide) | `Volume` / `Pan` / `Mute` / `Solo` |

### Verification status (honest)

- Compiles, `versionCode 16 / 0.16.0`, `SongActivity` and the new widgets are in the APK;
- The mixing formula and the 0.15.0 chunked rendering were only statically derived plus earlier desktop engine tests;
- **Audio decoding (MediaCodec) and the whole mixing chain are not verified on a device** — this environment has no
  Android device and MediaCodec cannot run on the JVM. If the first audio import fails, `LogStore` will show an exception
  tagged `song`.

## 7o. Render-while-playing (0.17.0)

Previously "Play" rendered the whole project with `renderProject()` before any sound: 16 s wait for a 50-second song, and
about a minute and a half for a 5-minute song. 0.17.0 renders and plays by **time window**.

**Windowing rule**: only "all-track silence points" are used as window boundaries — the union of note intervals across all
singing tracks, whose gaps are the safe points. This never splits a syllable (which would sing it twice). Each window is
filled to a frame budget of `4096`, handled by `SongProject.windows(maxFrames)`.

**Rendering one window**: for each singing track, `Score.windowSlice(start, end)` takes the notes inside the window
(shifted to 0, tuning curve sliced accordingly) and renders to a 24k mono temp file; audio tracks are read as a sample
offset into the original file; then everything is mixed by `gain/pan` into a 24k stereo `seg-N.wav`. Each finished window
calls back `SongRenderer.Segment(index, total, startTick, endTick, file, samples)`.

**Playback queue**: the Activity starts a `MediaPlayer` as soon as window 0 arrives and enqueues later windows; when the
current one ends, the next is spliced in seamlessly if ready, otherwise "synthesizing next segment…" is shown while
waiting. The playhead advances by `startTick + elapsed ms / ms-per-tick`. Pressing Stop increments `renderToken`; the
render thread sees the changed token at the next window and stops, releasing the player.

**Cost**: the whole song is still synthesized window by window, so total time is unchanged (about 3× realtime), but first
sound drops from "wait for the whole song" to "wait for one window" (songs ≤43.7 s have a single window, so short songs
start almost instantly). There is one file switch between segments; I cannot confirm from measurement whether a few
milliseconds of gap appear. If you hear a seam, switching to `setNextMediaPlayer` pre-arming is the next step.

## 7p. `.ustx` import fixed (0.17.1)

The `.ustx` parser written in 0.14.0 had always been broken, just never exercised: in
`when (key) { "notes:" -> inNotes = true }` the `key` had already been split at the first colon, so it always equalled
`notes` and `inNotes` never became true; meanwhile any `-` line under `voiceParts` (including every note) was treated as a
new part. The result was "a pile of empty parts" → `no note found in .ustx`. 0.17.1 rewrote that section:

- `notes:` is matched on its own;
- Part lines (2-space indent) and note lines (6+ spaces) are distinguished by indentation, with `noteIndent` remembering
  the first note's indent;
- `pitch.data` inside notes is now read (`{x: ms, y: 0.1 semitone}` → `PitchPoint(absolute tick, semitone)`); previously
  write-only;
- After importing a `.ustx`, `fillSingers()` runs once: `.ustx` carries no singer, so without it every track would have
  `singerStyleId = 0`, the renderer would find no singer and the whole song would be silent; the same fallback was added to
  `playSong()`.

Regression test `app/src/test/java/.../UstxParseTest.kt`: four real samples (`ミク` 472 notes / `雨衣` 359 / `AI` 50 /
three-track merge 881) plus one `build → parse` round trip, all passing (`./gradlew :app:testDebugUnitTest`).

## 7q. 0.18.0: render cache / vertical piano-roll zoom / official ENGINE API

### 1. Chunk-level render cache (`RenderCache.kt`)

A singing chunk is ~40 s and ~2 MB, and previously every playback re-ran the model from scratch: editing one note
recomputed the whole song, and repeat playback did too. 0.18.0 adds a disk cache whose granularity is exactly
`SongRenderer`'s chunk:

- Key = SHA-256(version + tempo + tpq + singer styleId + teacher styleId + all notes in the chunk (position/duration/
  pitch/lyric) + that chunk's tuning curve), first 128 bits used as the file name;
- Value = the complete WAV (44-byte header + PCM), usable both for splicing into exports and for feeding `MediaPlayer`;
- Directory `filesDir/rendercache/` (not `cacheDir`, so the system clearing cache cannot delete a song you just rendered),
  capped at 512 MB, evicting least-recently-used down to 80%;
- `SongActivity` calls `resetStats()` before each `playSong()` and, after rendering, reports "N segments from the render
  cache" in the status bar; the menu item "Clear render cache" wipes it.

Any input change changes the key, so "edited a note but still heard the old audio" cannot happen. WAV export goes through
the same `renderProject(..., cache = renderCache)`, so segments just previewed are not recomputed.

### 2. Vertical piano-roll range

`keyHeight` used to be hard-coded at 34dp with the pitch range locked to 24..108 — only 16 semitones on screen. Now:

- Default row height 22dp (~25 semitones per screen), pitch range opened to MIDI 0..127;
- `offsetTone` changed from `Int` to `Float`, so dragging scrolls continuously instead of jumping cell by cell;
- `zoomVertical(factor)`: zooms row height around the centre pitch of the viewport, range 9dp (whole range) to 64dp
  (precision pitch-bend work);
- `fitNotesVertically()`: picks a row height from the current score's range and centres it;
- Pinch: horizontal changes beat width, vertical changes row height, decided independently per axis (3% threshold to avoid
  jitter);
- New menu items "Taller rows / Show more notes / Fit all notes on screen".

### 3. Official VOICEVOX ENGINE API (`EngineApi.kt`)

On the same port (default 8765), besides `/v1/*` (the UtauTTS external voicebank protocol), the root paths now speak the
official ENGINE protocol:

| Method | Path | Notes |
| --- | --- | --- |
| GET | `/version` | `"0.17.1"` (core version) |
| GET | `/speakers` | characters + styles (`type` is talk / sing / singing_teacher / frame_decode) |
| GET | `/speaker_info?speaker_uuid=` | structure correct, icon/portrait/preview empty (no official assets bundled) |
| GET | `/engine_manifest` `/supported_devices` `/models` `/setting` | for client compatibility checks |
| POST | `/audio_query?text=&speaker=&is_kana=` | text → AudioQuery |
| POST | `/accent_phrases?text=&speaker=&is_kana=` | prosody only |
| POST | `/validate_kana?text=&speaker=` | `true` when valid, 422 otherwise |
| POST | `/synthesis?speaker=` | AudioQuery (JSON) → WAV |
| POST | `/multi_synthesis?speaker=` | AudioQuery array → zip (000.wav…) |
| POST | `/cancellable_synthesis` `/connect_waves` | same semantics as upstream |
| POST | `/sing_frame_audio_query?speaker=` | score → FrameAudioQuery |
| POST | `/frame_synthesis?speaker=` | FrameAudioQuery → WAV |
| POST | `/sing_frame_f0` `/sing_frame_volume` | pitch / volume curves |

Two implementation details:

- `serve()` used to drop the query string; it is now parsed into a map and passed into `dispatch`, which every official
  endpoint needs for `text` / `speaker`;
- Official endpoints **skip token auth**: clients written against the official protocol do not know
  `X-UtauTTS-Token`, the server binds `127.0.0.1` only, and local trust is reasonable; `/v1/*` still validates as before.

`MAX_BODY` went from 1 MB to 8 MB (`sing_frame_*` f0 arrays get long).

Desktop verification (real core + real model, `ApiTest.java`): `createAudioQuery` returns 2 sentences / 5 mora,
`fromAccentPhrases` rebuild passes `validate()` and synthesizes an 87 KB WAV; `createAudioQueryFromKana("コン'ニチワ")`
works; `createSingFrameF0/Volume` returns 141 frames and `frameSynthesis` produces a 72 KB WAV.

### 4. 0.18.1: export lost the leading silence

Symptom: exporting a multi-track project to WAV, the silence at the start of every track disappeared — vocals started
immediately.

The cause was `SongScore.chunks()`: it took each chunk's start as "the first note of this chunk"
(`start = group.first().position`), shifted notes by `start` to 0, and `render()` then wrote chunks back to back — so
leading silence did not exist at the data level. Nor was it only the beginning: long rests between chunks were squeezed
out too, so longer songs felt increasingly rushed.

The fix does not touch audio bytes, only the chunking convention:

- Chunk 0 starts at tick 0; every later chunk starts at the **previous chunk's end** (`previousEnd`);
- Note local coordinates = original position − chunk start, so leading beats become the first note's `position` in the
  score;
- `toEngineScore()` already turns the `gap` before the first note into a rest (`max(gap, leadRest)`), so the silence
  reaches the engine score intact.

The same class of bug in render-while-playing was fixed too: `renderSegments` used to take each segment's length from
"the longest of all sources", so a short singing track shortened the segment and later segments started early; it is now
`project.framesBetween(start, end) * 256`, strictly aligned across tracks.

Verification:

- New unit test `ChunkTimelineTest` (4 cases): chunk 0 has `startTick=0` and keeps the first note's position; later chunks
  start at the previous end; adjacent chunks are contiguous and the last chunk ends at the song end; `windowSlice` keeps
  silence inside the window; `framesOf` asserts 1920 ticks = 188 frames and 7200 ticks = 703 frames.
- Desktop run of `LeadingRestTest` against the real engine: score = 188 frames rest + 47 frames "ラ" + 1 frame rest,
  synthesis output 60416 samples (= 236 frames × 256, zero error), first note sounding at 1.997 s (expected 2.005 s),
  proving the rest became an equally long silence (the engine leaves ~−50 dB noise floor rather than digital zero).

## 7r. 0.22.0: GPU / CPU backends + sentence synthesis cache

**Switchable acceleration.** `Synthesizer.Builder.accelerationMode` exposes only CPU / GPU; which execution provider
actually runs (CUDA / DirectML / …) is decided by the native ONNX Runtime. On Android, most devices ship an ONNX Runtime
without those EPs, so building a GPU session throws `GpuSupportException`. The feature is therefore best-effort:

- Settings gained a "Synthesis acceleration" card: CPU / GPU radio plus the current backend; the preference lives in
  `engine_prefs` (`cpu` / `gpu` strings, CPU by default);
- `VoicevoxEngine.switchAcceleration()` rebuilds `Synthesizer` in place: drop the old handle (`System.gc()` so native
  memory is reclaimed early), build for the target mode, then reload every loaded `.vvm` and refresh metas. Engine object
  identity is unchanged, so references held by `ChatActivity` / `MainActivity` / `TtsService` need no refresh;
- when GPU construction fails, `catch (Throwable)` falls back to CPU, the error text goes into `gpuFallbackReason`,
  Settings shows "Current backend: CPU (GPU unavailable: …)" and reverts both the preference and the radio to CPU —
  otherwise every launch would wait once more for a session that cannot be built;
- once GPU is known to be unsupported, `switchAcceleration()` returns immediately instead of rebuilding.

**Sentence-level cache.** It reuses `RenderCache` (LRU, trims to 80% when over) in a separate `filesDir/sentencecache`
directory with a 256 MB cap:

- the three text→WAV entry points (`synthesizeWav` / `synthesizeEdited` / `synthesizeForTts`) check the cache first and
  return bytes without entering native code; `synthesizeQuery` (AudioQuery input) is not cached — the same text can have
  unbounded query shapes, so a stable key is not worth it;
- key = entry point + **actual backend** + style + every parameter + text; edited synthesis also carries the whole
  `VoiceEdit` (maps serialized in key order), TTS carries all of `TtsPrefs.Conf` plus the rate/pitch multipliers, so any
  change produces a new key;
- the backend is part of the key: GPU and CPU floats may differ slightly, and switching should not hit stale files;
- Settings gained a "Synthesis cache" row: current size plus a clear button, with the freed amount in a toast.

Verification and limits:

- `./gradlew assembleRelease` passes; there is no Android device here, so **whether a real GPU session can be built is
  unverified** — the "fail → fall back" path is closed in code;
- cache benefits depend on text repetition: continuous playback, exporting all audio and TTS repeating one sentence show
  the most gain.

## 7s-24. 0.42.0: writing Mandarin tones into pitch

ZH→JA used to be a pure character-to-kana mapping, so tone was lost and the Japanese voicebank
raised the whole sentence in its own pattern: "妈麻马骂" measured 0 / +4.1 / +5.5 / +5.3 semitones —
four syllables that sound alike.

### Why phrases must be split

Within one accent phrase the engine interpolates and flattens written pitch targets: the whole
sentence as one phrase gave 0 / −5.3 / −8.1 / −2.4, one phrase per syllable gave
0 / −3.5 / −5.9 / +4.3 and kept all four targets. The speech plan therefore inserts `、` between
syllables and shortens those inserted pauses to 60 ms so it does not sound like a telegram.

### Units

`mora.pitch` is ln(Hz) (`analyzeMoras` reports Hz via `exp(pitch)`), so a semitone is `ln2/12 ≈ 0.0578`,
not 1/12. Desktop check on a steady vowel run: a pitch delta of 0.48 gave about 0.68× f0, roughly
5.6 semitones — the right order of magnitude.

### Tone templates

T1 flat-high +2.5, T2 low-start −1.6, T3 lower −2.6, T4 high-start +2.6 semitones. Single-mora
syllables take the **start** point; a midpoint would collapse T2 and T4 to the same value. Declination
(−0.35 per syllable, capped at −3), statement fall, question rise.

### Boundaries

Read-aloud only (chat, single sentence, system TTS); singing keeps the plain kana conversion and
lyrics are never split. Given the Japanese phone inventory this raises tone contrast, it is not
standard Mandarin. Off by default, strength 0–2.

## 7s-23. 0.41.1: completing the system TTS handshake

Users set the engine as preferred in system settings, left the page, and it snapped back to iFlytek;
once it stuck, the page still said "default language: Chinese (China) not supported". Neither was the
engine — both were handshakes.

### The legacy probe: `CHECK_TTS_DATA`

Huawei EMUI / HarmonyOS probes an engine with `android.speech.tts.engine.CHECK_TTS_DATA` before saving
it, an Android 1.x-era habit. Silence means "voice data incomplete", so `tts_default_synth` is never
written. Our models and dictionary ship in the APK and need no download, but the protocol still wants an
answer. `TtsCheckDataActivity` (`Theme.NoDisplay`, `exported=true`) now returns `CHECK_VOICE_DATA_PASS`
with `jpn-JPN` / `zho-CHN` / `eng-USA`. Other ROMs ignore it.

### Why "Chinese not supported"

AOSP's `getDefaultVoiceNameFor()` accepts only `LANG_AVAILABLE(1)` and `LANG_COUNTRY_VAR_AVAILABLE(3)`,
skipping `LANG_COUNTRY_AVAILABLE(2)` entirely. The service used to return 2 for Japanese, so the default
voice resolved to null, which the settings page reads as unsupported and greys out the sample.
Now exact language+country returns 3, language-only or mismatched country returns 1, unknown 0. Voices are
also reported per language (ja / zh / en, `-zh` / `-en` suffixes; old `voicevox-<id>` still resolves) and
ordered system-language first, so a ROM taking the first entry as default stays on Chinese.

### Names on the singing screen

Singing style ids from `s0.vvm` are absent from `VoiceCatalog.packs`, so `labelOfStyleId()` returned null
and the UI fell back to Japanese. `localizedSingingStyles()` now builds labels from `character()` /
`style()`, so speech and singing share one set of translations.

### Terms

The setup terms body was rewritten: nine pages, settings import/export (no API token), system read-aloud
and Chinese-reading conversion, the three network cases, and a note that the Chinese character names are
community translations for display only.

## 7s-22. 0.41.0: names settled, colour down to one path

No new features this time — this is housekeeping: **every character has a Chinese name**,
**every colour comes from a theme attribute**, and **the old text guide that the on-screen
walkthrough had already replaced is gone**.

### Names, following Moegirl article titles

Speech and singing share one table (`VoiceCatalog.charZh`), so one edit reaches both pickers.
Checked against `Template:VOICEVOX`: ずんだもん = 俊达萌, 四国めたん = 四国玫碳,
春日部つむぎ = 春日部䌷, 東北ずん子 / イタコ / きりたん = 东北俊子 / 东北伊达子 / 东北切蒲英,
九州そら = 九州宇宙, 中国うさぎ = 中国兔, もち子さん = 模型娘饼子, 中部つるぎ = 中部剑,
ぞん子 = Zone子, ユーレイちゃん = 幽灵酱, 冥鳴ひまり = 冥鸣阳葵, 波音リツ = 波音Ritsu,
櫻歌ミコ = 櫻歌Miko, 麒ヶ島宗麟 = 麒ヶ岛宗麟. The two without their own article are translated here:
ちび式じい = 迷你式爷爷, ナースロボ＿タイプＴ = 护士机器人T型.

The five that were still left in Japanese are filled in, and three that disagreed with the community
are corrected (玄野武宏 had been "玄武", 波音リツ "波音律", 冥鳴ひまり "冥鸣Himari").

`VoiceCatalogNamesTest` pins it: all 53 characters and every style name must actually change name
in Chinese and English (only Latin names, Japanese names already written in kanji, and the plain
"女声1" family may stay), and the table above is asserted line by line.

### Colour: dynamic colour and the green baseline on one path

Material3's dynamic colour writes system colours **into theme attributes** when the Activity is created;
it never changes the `@color/md_*` resources. Anything reading those resources therefore stayed green
under dynamic colour. The last three holdouts are gone:

- `bg_oobe_terms` → `?attr/colorSurfaceVariant` + `?attr/colorOutline`
- `bg_chat_gradient` → `?attr/colorPrimaryContainer` → `?attr/colorSurface`
- `bg_avatar_circle` → `?attr/colorSecondaryContainer`

Hard-coded colours in code got the same treatment: the chat avatar's six pastels now rotate through
`colorPrimaryContainer` / `colorSecondaryContainer` / `colorTertiaryContainer` with matching
`on*Container` text; the card outline uses `colorPrimary`; the piano roll's selected-note text uses
`colorOnPrimary` and its keys `colorOutline` / `colorSurfaceVariant` (black and white now only mean
scale degree, not colour); the tour scrim's fallback is the app's green instead of MD3 purple.

`md_tertiary_container` / `md_on_tertiary_container` were added (light and dark) so the avatar palette
has a third container to use, and the theme declares them.

### Removing the superseded UI

- **Text guide**: `GuideActivity`, `GuideCatalog`, `GuideSteps`, four layouts, `bg_guide_hint`,
  62 `guide_*` strings and 9 chapter arrays in three languages. The on-screen walkthrough stays.
- **The first-launch "want a guide?" dialog**, its `UiPrefs.guideAsked` flag and the reset code.
  Four entries used to point at one feature; skipping once meant losing it. One permanent entry now:
  the Settings card.
- **The guide icon in the chat toolbar**, so the menu is back to a permanent gear plus overflow.

### Copy

Welcome page "eight steps" → nine; page 3 becomes "Bring settings from your old phone"; the two
completion-page bullets that pointed at the toolbar icon and the text table of contents now describe
the Settings card; "Android read-aloud" becomes "system read-aloud"; two chat hints no longer assume
the character's gender.

## 7s-21. 0.40.1: import only during setup, exporting lives in Settings

Page 3 no longer offers "Export to file" or "Copy to clipboard": that page exists to restore a
configuration on a new phone, and offering an export before anything has been chosen is a branch
that leads nowhere. Exporting is untouched — the "Import / export settings" card in Settings still
has all four buttons. The page's export-only file-save launcher and write path were deleted with it,
so nothing dead is left behind.

## 7s-20. 0.40.0: settings you can carry, and a shorter first run

Two things in this release: **settings became something you can move between phones**, and
**three options that used to hide in Settings now show up during first-time setup**.

- **Import / export**: write a small `voicevox-settings.json` (or copy it as plain text) holding
  appearance (theme, dynamic colour), the three default voices (speak / sing / read-aloud),
  read-aloud parameters (mora, pause, lead, intonation and the five waveform switches), acceleration,
  Chinese readings, auto-update, and the local API switch and port. **The local API token is never
  exported** — it is a per-device key, and copying it out is handing over the key to your own door.
- **Two media, two directions**: files go through the system picker (open / save-as); the clipboard
  takes a copy and a paste. Both entry points, one codec.
- **Import sits on page 3**, after the terms and before any option. A successful import jumps to
  page 9 (Done) and skips appearance, voices, read-aloud and acceleration entirely — someone who
  already configured everything should not be asked again. Not importing? Next works as before.
- **Page 7, "acceleration and updates"**: synthesis acceleration (CPU / GPU), Chinese readings
  (ZH→JA) and automatic update checks. Switching acceleration rebuilds the engine right there, the
  status line reports the backend actually in use, and a GPU request on unsupported hardware falls
  back to CPU with the reason spelled out.
- **Checked on the way in**: the file carries `app` and `schema`; other apps' JSON and newer schemas
  are refused, numbers are clamped to their ranges, the language must be one of the known tags, and
  a `NaN` intonation is rejected at decode time (it would make the engine emit empty audio).

Verified: 150 unit tests, 0 failures (9 new `SettingsTransferTest` cases, 2 more in `OobeTest` for
page 3 and the jump to the last page).

## 7s-19. 0.39.1: the tour no longer freezes on settings step two

The report was specific: "the guide hangs on the second step of the settings page". It turned out not to be an ANR
but something **invisible and untappable**: the overlay dims the whole page and swallows every gesture, while that
step's target — the "local API server" switch — sits far below the viewport on a long page.

- **The old placement only tried above and below the hole**: with the target outside the viewport, both candidates
  landed off-screen, so the bubble and its "next" button went with them. You could not scroll (the overlay eats
  gestures) and could not tap (the button was off-screen). That is the "freeze".
- **The target now scrolls itself into view**: each step hands it to `requestRectangleOnScreen`, so the nearest
  scroll container brings it in with 96 dp of clearance above and below for the bubble. Steps already visible are
  left alone, so the page does not jump for no reason.
- **The bubble is always clamped inside the container**: it prefers below, then above, then the bottom edge, and is
  finally forced into `0..containerHeight - bubbleHeight`. Off-screen hole or an app bar on top, the button stays
  reachable.
- **Extracted so it can be tested**: placement and the scroll decision live in `TourGeometry`, with 8 unit tests
  covering this exact case (target at 3200 dp, screen 2000 dp) and the zero-height first frame.

Verification: 139 unit tests, 0 failures; both ABI release packages build. To confirm on a device, take this path:
first-time setup → "walk me through it now" → keep pressing next until the settings page, and check that step two
scrolls to "local API server" and shows the bubble button.

## 7s-18. 0.39.0: tune the read-aloud voice before you are in

Setup used to ask only who reads aloud; the three things that actually decide how it sounds sat a layer down in
settings. This version splits them onto their own page: page five, "Read-aloud" — pick the voice, set speed and
pauses, set the pitch range, then hear a sentence right there.

- **One page, one job**: the voice dropdown, mora length (speed), pause between sentences (breath) and intonation
  (how far the pitch moves), plus a "preview a sentence" button. Drag a slider, press it again, and the difference
  is audible without leaving for another app.
- **Defaults unchanged**: 120 ms per mora, 180 ms pause, 4.00 intonation (neutral), the same `synth_settings` file
  the read-aloud settings page uses. What you set here applies everywhere else immediately, and vice versa.
- **Unsure? Just listen**: with no voice chosen, preview says so; a failed synthesis puts the reason in the status
  line on that page.
- **The system engine card came along**: the status line and the shortcut into system settings moved here from the
  voices page, so it still tells you which engine is current and how to switch.
- **Fine detail stays in settings**: leading silence and the five waveform switches are tuning-level, so they stay
  out of first-run setup behind a "more voice parameters" row at the bottom.
- **Page count changed**: six to seven, and the top bar reads "1 / 7". The primary button now advances along the
  page table instead of hard-coded indices.

Verification: 131 unit tests, 0 failures (two new assertions: read-aloud follows the voices page, seven pages total);
both ABI release packages build, signed with the same certificate as earlier versions. Tapping through it on a real
device is still yours to confirm — there is no Android hardware here.

## 7s-17. 0.38.2: language moves to the top bar

0.38.1 tucked the language dropdown at the end of the welcome page text, which made it a feature nobody could see:
that page is taller than one screen, so without scrolling down there is nothing there. This version puts it in the
top-right of first-time setup, on the same row as "page 1 / 6".

- **On every page**: language decides the wording of each page, so having it in the top bar means you can change it
  without walking back to page one; the whole page switches immediately.
- **A four-item menu**: follow system / Simplified Chinese / Japanese / English, with the same wording as the
  settings entry; the current language is ticked and shown on the button.
- **A rebuild keeps your place**: switching rebuilds the activity, and `oobeStep` plus the Intent extra put you back
  on the current page.

## 7s-16. 0.38.1: language moves to the first page

0.38.0 put language on the third page, reasoning that nobody should be rebuilt in the face of the welcome text. But
that meant reading three pages in a language you may not want before getting to choose it. This version lifts it to
the bottom of the welcome page: the welcome copy is the only thing there, so switching it immediately is exactly
what that page is for.

- **Only the position changed, not the defaults**: dark mode still follows the system (`AppearancePrefs.MODE_AUTO`)
  and the storage keys are untouched, so anyone who already picked dark is not reset to auto by the upgrade.
- **A rebuild no longer bounces you back to the welcome page**: switching language rebuilds the whole activity
  through AppCompat, and `oobeStep` plus the Intent extra put you back on page one. Writing that extra back was
  added in 0.38.0 — without it, arriving from "run setup again" would throw you to page one on every switch.
- **The third page is now "Appearance"**: just the light/dark choice and the dynamic colour switch.

## 7s-15. 0.38.0: language, light or dark, and colours on the very first run

Setup used to be five pages. It now has a third one for language and appearance: interface language, light/dark and
dynamic colour, each taking effect the moment it is picked. The settings page gained the same switches, and the
language entry moved from the voicebanks card to a new "Appearance and language" card.

- **Why language sits third**: switching language rebuilds the whole UI (AppCompat per-app locales). Placed after
  the terms and before the voices, nothing typed or chosen can be lost. The current page is remembered through
  `oobeStep` plus an Intent extra — without that extra, anyone arriving from "run setup again" (extra = 0) would be
  thrown back to the welcome page on every rebuild.
- **Dark mode follows the system by default**: `values-night/colors.xml` carries a second set of `md_` values.
  Themes, cards and drawables all reference those names, so the UI darkens without touching a layout. Status and
  navigation bar colours now read `?attr/colorSurface`, with icon lightness left to `@bool/light_system_bars`,
  which flips in night mode — no more light strip above a dark page.
- **Dynamic colour is off by default**: Material You derives a whole palette from the wallpaper, a visible
  departure from the bundled green, so it is opt-in. It uses `DynamicColors.applyToActivitiesIfAvailable` with a
  precondition that reads the preference live, so a single `recreate()` applies it without restarting the process;
  below Android 12 the switch is greyed out with the reason spelled out.
- **The piano roll follows the palette**: it used to read `@color/md_*` directly, which only ever yields the green
  baseline — dynamic colour overlays the theme at runtime without changing resources, so keys and notes would have
  stayed green next to cards from another palette. Reading theme attributes fixes both paths at once.

## 7s-14. 0.37.0: updates live in the app, and you pick the source

Until now a new release meant watching GitHub and HiWear by hand. This version moves it inside the app:
settings has an "App updates" card, and launch does a silent check at most once a day (switchable).
When a new version shows up, the app does not decide where to download from — the dialog offers two buttons,
GitHub as the primary with a "recommended" label, HiWear as the secondary.

- **Why GitHub first**: GitHub Releases is the release source, with full notes and stable asset names for both
  ABIs (`VoicevoxAndroid-<version>-<abi>-release.apk`), so the asset URL can be built directly. HiWear is faster
  in mainland China but has limited server capacity; spreading the load is the point.
- **GitHub goes through atom, not REST**: the REST API is rate-limited per unauthenticated IP (60 requests/hour),
  and home broadband or shared egress hits that easily; `releases.atom` does not, and it carries the release notes.
  HiWear is queried through the public `getResourceDetail`, readable as a guest.
- **The higher version wins**: the two sources can drift (GitHub ships first, HiWear may still be reviewing), so the
  merge picks the higher version and attaches download URLs only for that same version; if the other source has no
  matching build, only one button is shown.
- **Download and install**: the APK is downloaded inside the app to `Android/data/<package>/files/updates`, with a
  percentage and a "Later" button that cancels; afterwards `FileProvider` hands it to the system installer. Without
  the "install unknown apps" grant the app opens that system setting first, and the retry succeeds.
- **Auto-check once a day**: `UiPrefs.lastUpdateCheck` records the last attempt, success or failure — retrying
  immediately only makes a blocked or rate-limited endpoint worse.

## 7s-13. 0.36.0: Japanese voicebanks read Chinese

Chinese was the awkward corner of this app: text went into Open JTalk, kanji were read with Japanese on'yomi,
and 中国 came out as "chuugoku" — Mandarin was nowhere in it. This release converts Chinese into katakana first,
so a Japanese voicebank pronounces Mandarin segments.

```
今天天气不错，我们去公园散步吧 → ヂンティェンティェンチブツォ、ウォメンチュゴンユエンサンブバ
月亮代表我的心 → ユエリャンダイビャオウォドシン
银行行长很重要 → インハンハンヂャンヘンヂョンヤオ
```

- **A syllable table, not letter-by-letter pinyin.** Mandarin has a finite syllable inventory (400-odd),
  and each syllable maps to a katakana string: `zhong` → `ヂョン`, `xue` → `シュエ`, `ci` → `ツィ`.
  The table is ported from cn2kana 0.1.1; its conventions are short vowels, `-n`/`-ng` both as `ン`,
  and `e` in the `オ` column — not loanword spelling, just intelligibility.
- **Readings come from a bundled dictionary.** pypinyin 0.55.0's single-character table (26k characters) plus a
  trimmed phrase table (3.3k polyphonic words) live in `assets/zh/*.tsv` and are parsed once on a worker thread.
- **Longest match first**: up to four characters are tried as a word before falling back to single characters,
  so 银行 reads `インハン`, not `インシン`.
- **One entry point for three paths**: chat cards, the single-sentence page and Android TTS all call `ZhJa.engine()`
  before synthesis; song lyrics are converted in `SongScore.toEngineScore()`, and the lyric editor accepts pure Han.
- **Any kana means Japanese.** Kana text is left untouched, so Japanese songs are unaffected. Latin letters and
  digits pass through; Chinese punctuation becomes Japanese punctuation.
- **Settings switch**: the new "Chinese readings (ZH→JA)" card is on by default and takes effect immediately.

## 7s-12. 0.35.0: the five pages on first launch

A fresh install used to land straight on the chat page: one empty input, one voice dropdown, no introduction.
This version adds **first-run setup**, and it happens exactly once.

```
welcome → terms (unlocked at the end) → default voices → the guide question → done → home
```

- **The terms gate is "at the end", not "how far you dragged"**. `canScrollVertically(1)` is the widget's own
  answer to "can it still scroll down", which is exactly the question; a percentage rule lets small screens or
  large fonts through early. Disagreeing leaves only quitting.
- **The three defaults are independent**: speaking `UiPrefs.styleId`, singing the new `UiPrefs.singStyleId`,
  Android read-aloud `TtsPrefs.styleId`. Singing used to pick "the first non-teacher character", which was
  effectively random with several voicebanks installed. The page also shows the current system TTS engine and
  offers the settings entry — selecting it as the preferred engine can only be done by the user there.
- **The guide question is one of the entries to that single route**: "walk me through it" runs all 18 steps and
  returns to page 5; skipping halfway also returns to page 5 and does not strand anyone in settings. Declining
  records `guide_asked`, and the home button reopens it later.
- **Existing users are left alone**: when `oobe_done` is absent, the presence of `style_id` means an upgraded
  device that has been in use, so it is let through; only a fresh install has neither and sees the five pages.
- **Settings can run it again**: that clears the "setup completed" mark only; language, acceleration, API port,
  voicebanks and projects stay as they are.

## ## 7s-11. 0.34.0: one route through six screens, one entry on the home page

In 0.33.x only chat and singing could be walked through. As screens multiply, a button on each one just brings
back "entry points everywhere". This version makes it a fixed route:

```
chat → voicebanks → singing → one-line synthesis → system read-aloud → settings and the API
```

- **Each segment closes itself**: the last step reads "Next: ...", takes the user over, and the next page puts
  the overlay back on at the end of `onCreate`. After the sixth, the tour returns to chat and clears the tour
  activities from the stack (`CLEAR_TOP | SINGLE_TOP`), so no trail of empty pages is left behind.
- **Entries folded, not removed**: a permanent guide icon in the chat toolbar (not an overflow item); the
  first-run prompt stays and starts the whole route; the settings card stays and opens the written contents.
  All three lead to the same content, at different depths.
- **The bubble is Material 3**: `MaterialCardView` (elevated) with a text and a filled button, copy on
  `colorOnSurface` / `colorOnSurfaceVariant`, ring on the theme `colorPrimary`, scrim 70% black. The old fixed
  dark card looked like a second UI in light mode; now it follows the theme. The first-run prompt uses
  `MaterialAlertDialogBuilder`.
- **Skip stops only this route**: the bubble's skip no longer sends the user onward, it just drops the overlay.

## 7s-10. 0.33.0: the tour happens on the real screen

The last version broke the guide into steps, but it was still cards in a guide screen: read where to tap, go back,
find it yourself. This one does not open a page at all: **the overlay sits on the real interface**, dims
everything, and leaves one hole where the tap belongs.

- **One coordinate system for the hole and the control.** Both are computed inside `android.R.id.content`
  with `offsetDescendantRectToMyCoords`, never from raw screen coordinates, so the status bar, a notch or the
  keyboard cannot break the alignment. The hole is re-measured every 400 ms and follows the layout when the
  keyboard pushes it up.
- **The tap is forwarded to the real control** as DOWN/UP, not `performClick()`. The dropdown actually expands,
  the button actually plays its own animation. That is the difference between a trial and a demo: a demo always
  behaves better than the real thing.
- **Tapping elsewhere does not count.** The overlay swallows touches outside the lit area so a stray tap cannot
  change the screen state halfway through. Miss the hole and it stays on the same step, without nagging.
- **The last step may be explanation only.** The top-right menu opens a PopupMenu that would push the overlay
  out, so that step is a `SHOW`: the highlight only says "it is here", and the bubble button advances.
- Four steps on chat, four on singing — enough for one minimal loop. Other screens still have the written cheat
  sheet, and each chapter's button now opens that screen and starts the tour there.

## 7s-9. 0.32.1: from "read it" to "do it with me"

The 0.32.0 guide was nine short essays: they explained each feature, but you still had to go find the buttons.
This version turns them into a sequence of actions: every chapter is split into steps, the screen shows only
the current one, one instruction plus one "you should see".

- **One card per step**: first "tap this now" (second person, imperative), then "here is what should appear".
  The second half is a check the user can perform: the dropdown opening, the progress bar finishing, the first sound.
- **Completed steps collapse into checked lines** above the current card, so scrolling never loses count.
  Tapping "Next" is the state; there is nothing else to track, and rotation restores the step, not chapter 1.
- **The last step becomes a wrap-up**: the button reads "That is this chapter", followed by "nicely done", a jump
  button into the real screen, and "Read this chapter again". No need to leave and re-enter.
- **One item, two halves**: copy lives in `string-array`s, each item split by `§` into action and hint. Two parallel
  arrays would drift — step 2's hint would land on step 3's action, and no translation review would catch it.
  Inside one item, a missing half affects only that step. Parsing lives in `GuideSteps` (pure JVM, 9 tests).
- **Empty chapters do not crash**: `clamp(step, total)` returns 0 when `total = 0`, `percent` returns 0, and the
  Activity falls back to a "no steps yet" line. A chapter added without its array is missing content, not a crash.

## 7s-8. 0.32.0: knowing what to tap on first launch

Since 0.31.0 this app has nine areas: chat, single-sentence synth, singing, voicebanks, system TTS, local API,
three project formats, language, logs. For daily users the menu is muscle memory; for a first install, eight
overflow items are a wall. "Which one first" is harder than "how". This version adds an in-app guide.

- **Contents and body on one screen**: a guide is something you read while poking around. If the body were a
  second Activity, pressing back in chapter 5 would drop you to the launcher instead of the contents, which is
  not what anyone expects. So `GuideActivity` runs both modes inside one `ScrollView`, and back leaves the guide.
- **Start anywhere**: all nine rows in the contents are tappable. "Back/Next" only moves within the chapter
  sequence and turns into "Done" at the end, so someone who only needs chapter 3 is not pushed through all nine.
- **A jump button per chapter**: the voicebank chapter ends with "Open voicebank manager", system TTS ends with
  its settings screen. Reading is rarely the failure; failing to find the screen afterwards is.
- **Ask once on first launch**: `ChatActivity` asks after the engine warm-up, posted rather than shown
  immediately, because covering the first frame with a half-screen dialog just feels slow. Skip writes the flag too:
  asked once should mean asked once, and skipping a tutorial is not the same as not wanting the document.
- **"Asked" and "read" are separate**: `UiPrefs.guideAsked` only records that the prompt appeared. The guide has
  no "read" state, so it stays reachable from the chat menu and the Settings card.
- **Copy in `string-array`s**: one array per chapter, items starting with `# ` become subheadings. Adding a chapter
  touches only the resources and `GuideCatalog.chapters`, and the three languages stay aligned (a missing item fails the build).
- **Every index is clamped**: `GuideCatalog.clamp` keeps external indices inside `0..8`, so a stale index restored
  from `onSaveInstanceState` or passed in later from a notification cannot go out of range.

## 7s-7. 0.31.0: importing your own voicebanks

Until 0.30.x there were exactly two ways a voicebank could get in: the bundled `0.vvm`, and a download
from the official GitHub repository. Your own trained `.vvm` could not — `filesDir/voicevox/models/` is
app-private, and nothing on a phone without root can write there. This release adds pick-a-file →
copy-in → usable-immediately.

- **One menu entry**: "Import voicebank…" on the voicebank screen opens the system picker. `.vvm` has no
  registered MIME type, so the filter is `*/*` and the real gate is validation after the copy — more
  reliable than MIME sniffing, and it never leaves files greyed out.
- **The same safety boundary as downloads**: write `.part` then rename (a process killed mid-copy leaves
  no half model behind); validate with CORE's `VoiceModelFile` before committing (a random zip or image
  fails right here instead of corrupting the character list on the next start); de-duplicate by model id
  (`loadedModels` only compares filenames and cannot stop the same voicebank arriving under a new name).
- **Names are normalised first**: a provider's `DISPLAY_NAME` can be anything — a whole path
  (`primary:Download/x.vvm`), no extension (`document`), illegal characters. Take the last segment,
  clean it, append `.vvm`, cap the base at 64 characters and always keep the extension.
- **Collisions with bundled packs are refused**: overwriting `0.vvm` would make the loaded model id clash
  with the bundled `s0.vvm`, and the catalogue would report your file as "official pack installed".
- **Openable from a file manager too**: a separate pair of VIEW filters for `.vvm` (typed and untyped).
  Tap the file → open with this app → it lands on the voicebank screen and imports immediately. The router
  only checks the extension plus the zip magic (`PK\x03\x04`) and stays out of the project text detection.
- **A "My voicebanks" section**: `.vvm` files outside the official catalogue (imported here or from the
  GitHub screen) get their own group with a count, individual delete, and they count toward the disk total.
- **No hot swap**: CORE only offers `loadVoiceModel`, with no way to unload a single model. To replace a
  character's model, delete the old one and restart — that limit is spelled out in the failure message
  instead of letting people retry the same file forever.

## 7s-6. 0.30.0: letting Android know (double-click a project in a file manager)

0.29.0 solved "which format is this", but the only way in was the app's own picker: tap a `.vvproj` in a file
manager and the system had no idea this app could open it — it wasn't in "open with". This release registers
the capability system-wide.

- **One transparent router**: `OpenWithActivity` (`Theme.VoicevoxPort.OpenWith`, no layout, `noHistory`,
  `excludeFromRecents`), registered for `.vvproj` / `.vvmproj` / `.ustx` / `.ust`. The launcher still shows one
  icon and the share sheet doesn't gain a pile of entries.
- **Why two filters**: one each for `content://` and `file://`, and **one with a mimeType, one without**. Some
  providers report no type, and an intent whose `type` is null only matches a filter that declares no mimeType;
  the `*/*` one catches file managers that hand over `application/octet-stream` by extension.
- **`<data android:host="*"/>` is not decoration**: `pathPattern` only takes part in matching together with an
  authority. Without a host, only the scheme applies and the path rule is dead text. `host="*"` parses to "any
  host", so `file://` (empty host) and `content://media/...` both match.
- **Content, not extension**: one `.vvproj` extension holds talk and singing projects; an extension can only
  guess "song", so people opening a talk project would stare at an empty roll. The router reads the head
  (16 MB cap) and asks `ProjectBinder.detect`: talk to the talk screen, singing (`.ustx` / `.ust` / `.vvmproj`
  included) to the sing screen; the extension is only the fallback when the content can't be read.
- **No skipping the warm-up**: the router decides, it doesn't parse. Parsing stays in the destination screen
  after the engine/singer list is ready (`EXTRA_IMPORT_URI` from 0.29.0) — parse a second early and styleIds
  fall back to the default voice, singing tracks end up with no singer, exports come out silent.
- **No `ACTION_SEND` filter**: a SEND intent has no data URI (it's in `EXTRA_STREAM`), so `pathPattern` has no
  scheme and matches nothing; declaring it would only put this app in every share sheet. The router still
  handles SEND if something targets it explicitly.
- **Also**: the suffix table is now `ProjectBinder.EXTENSIONS` / `isSupportedName()` / `guessByName()`, shared
  with the manifest's `pathPattern` so the two can't drift.

## 7s-5. 0.29.0: the three formats bound together (one entry, `.vvproj` decides talk vs song itself)

After 0.28.0 there were three project formats but three menu entries and three import functions, so you had to
know in advance which one you were holding. `.vvproj` was worse: the VOICEVOX editor puts **two different
projects behind one extension**, distinguished only by a top-level `talk` or `song` key, so picking the wrong
screen was guaranteed to fail. This release moves that judgement into code.

- **Content decides, not the name**: `ProjectBinder.detect` trims BOM/whitespace, then checks for JSON.
  `format == voicevox-mobile-project` is ours, a file starting with `ustxVersion:` is USTX (**YAML, not JSON**),
  `[#VERSION]` means UST, and the rest is judged by counting `talk` / `song` content. The extension is only a
  fallback, because extensions can be renamed at will.
- **Talk or song by content volume**: readable texts in `talk.audioItems` (blank ones do not count, matching
  `VvProj.parse`'s skip rule) versus notes in `song.tracks`. Whichever has content wins; if both do, the
  heavier side wins and the result says so — "both present: talk N / song M notes" — instead of hiding it.
- **A wrong guess no longer breaks anything**: the song screen hands a talk project's URI to `ChatActivity`,
  and the talk screen hands a song project back to `SongActivity`, both via `EXTRA_IMPORT_URI`. Each side
  **waits for its singer/voice list before importing** — import a second early and every track has no singer,
  which exports as silence.
- **`.vvmproj` binds its shells**: a `links` section remembers where `.ustx` / `.vvproj` were written (name +
  URI); a successful export takes a persistent write grant, and the menu then offers "Sync to xxx.ustx" that
  writes straight back. If it cannot write (file deleted, grant revoked) the binding is cleared and you are
  told to pick a new path instead of a fake success.
- **Old formats are byte-identical**: bindings live only in `.vvmproj`; the bytes written to `.ustx` / `.vvproj`
  are exactly what 0.28.0 produced.

## 7s-4. 0.28.0: `.vvmproj`, a third format of our own (vibrato and volume get a home)

`.ustx` and `.vvproj` are other people's formats and cannot hold what this app can edit: USTX's vibrato is
OpenUtau's semantics, VVPROJ has no volume curve at all, and neither has "per-point volume multiplier".
So the moment you export after tuning vibrato and dynamics, what comes out is a flat take, and the only
other copy is the auto-saved draft — gone with the machine. This release adds a third format, and **both
old formats still read and write exactly as before**.

- **What it is**: JSON text (`format: "voicevox-mobile-project"`, `version: 1`) that you can commit and
  hand-edit. Notes are objects, and `vibrato` is written only when the note actually vibrates; curve points
  are `{"position":0,"semitone":-0.5}` / `{"position":0,"gain":1.35}`; audio tracks keep only file name,
  length, peaks and path, **never the audio itself** — otherwise a few hundred KB becomes tens of MB and
  still cannot be diffed.
- **Where**: the song screen's "Open project / Save project" menu. After import the status line reports
  "N tracks, N notes, N with vibrato, N volume points", so you can see the expression arrived. Hold notes
  stay as `+` in the file; merging happens at render time, not on save.
- **Compatibility**: reading is always "ignore unknown fields, default missing ones". If an audio cache has
  been cleared or the project came from another machine, only that audio track is skipped and counted while
  the singing tracks still open; zero-length notes are dropped on read (the engine refuses them and keeping
  them only breaks rendering).
- **Export warning**: saving `.ustx` / `.vvproj` with vibrato or volume present first warns that those two
  formats cannot store them and suggests saving a `.vvmproj` too.
- **One serializer**: the draft and the project file now share `ProjectFile`. 0.26 already paid for having
  two: the draft stored vibrato, the export format did not, and the field lists drifted apart.

## 7s-3. 0.27.0: `+` hold notes, the OpenUtau way

UST/USTX has always written a held syllable as a second note with the lyric `+`: it does not sing again, it only
lengthens the previous note, and OpenUtau draws it as a pale block with a `+`.

- `SongScore.effectiveNotes()` merges holds into the previous note, and chunking, window slicing, export and the
  engine score all read that merged view. Merging must happen **before** windows are cut: a hold and its note are
  one sound, so a window boundary between them would re-articulate the syllable.
- A hold's own pitch is ignored (it is not synthesized), several `+` chain onto one note, and lengths are merged by
  comparing end points rather than adding durations.
- A `+` with nothing before it degrades to a singable `ー`; one merged note is capped at 30 seconds because
  `frameSynthesis` is O(n²) and a stray drag to minutes makes the native layer abort.
- Menu "Hold (＋)" turns the selection into holds (snapped to the previous note's end, pitch following it, own
  vibrato cleared); with holds selected the same item becomes "Cancel hold" and rewrites them to `ー`.
- Holds are drawn on the row of the note they extend, as a grey dashed block with `＋`, so they never look detuned.

## 7s-2. 0.27.0: export rewritten (halfway crash fixed, MP3 added)

The "export dies halfway" bug was never an out-of-memory accident; it was the chunker.

- `SongScore.chunks()` budgeted a chunk's frames by **summing note durations only**, ignoring rests. Any song with an
  intro, interlude or breath gaps eventually got a chunk with few notes but minutes of score; after the rests are
  filled in it wants tens of thousands of frames, `frameSynthesis` is O(n²), the native layer cannot allocate and
  aborts. Java never sees it and no crash log can be written. Playback is fine because `SongProject.windows()`
  slices by real time and never exceeds 2048 frames.
- The budget is now the **real span** of a chunk; long rests become pure-silence chunks that `render()` fills with
  16-bit zeros without calling the engine, and their length is aligned by absolute tick so per-chunk rounding cannot
  shorten the song (11 chunks used to lose 13 frames).
- New `SongExporter`: 512-frame (≈5.5 s) windows, render → `mixTo` → sink, 4096-sample peak memory, no more
  whole-song temp WAV per track. A failed window is replaced with silence and counted instead of killing the export,
  and the export can be cancelled.
- MP3 via `Mp3Writer` on jump3r (pure-Java LAME 3.98.4), 24 kHz / stereo / 128 kbps CBR. jump3r's own
  `lowlevel.LameEncoder` needs `javax.sound.sampled`, which Android lacks, so the low-level `mp3.Lame` API is used
  with every module wired through `setModules`.
- `diag/export.log` records one line per window and is appended to the shared crash report, because an in-process log
  dies with the process on a native abort.

## 7s. 0.26.0: editing ergonomics (undo / multi-select / snap / dynamics / vibrato / loop)

Not a new synthesis capability — this release is about the parts of tuning a song on a phone that actually hurt.

- **Undo / redo**: two snapshot stacks in `SongActivity` (`TrackSnapshot` = notes + pitch curve + volume curve), 60 steps deep. The point is that one gesture is one step: `PianoRollView` calls `onEditBegin()` when a drag or a curve stroke starts, and the snapshot is committed only on `onScoreChanged` at finger-up. Dialog edits (lyrics, split, transpose, vibrato) call `pushUndo()` directly.
- **Multi-select**: `selected` is a `LinkedHashSet`; tapping an already-selected note keeps the group, the box tool selects by tick-overlap × pitch-row, and group drags share one delta clamped by the group's min/max so relative rhythm survives hitting the range edge.
- **Snap**: `snapDiv` 8/16/4/0 persisted in `UiPrefs`; new notes, drags (aligned on the primary note's onset) and resizes all quantise, and 0 gives free per-tick editing.
- **Volume curve**: `SongScore.volumeEdit`, multiplied straight into `FrameAudioQuery.volume` in `SongRenderer.applyVolume()` — no engine change needed.
- **Vibrato**: per-note depth/rate/delay, rendered as sine × fade-in × 12% tail recovery added to the f0 semitone offset, so it never pollutes the user's own pitch curve.
- **Per-frame sampling**: `applyPitch` used to call `semitoneAt()` per frame, which re-sorted the whole curve each time; it now sorts once and walks a pointer (`sampleCurve()`), O(frames + points).
- **Loop playback**: `windows(maxFrames, from, until)` plus `renderSegments(endTick=...)`; when the last segment finishes, `readySegments[0]` is handed back to `MediaPlayer`, so looping re-uses rendered segments instead of re-synthesising.
- **Rendered waveform**: `SongRenderer.peaks()` reduces the 16-bit PCM to per-bucket peaks on the render thread; the roll shows them as a translucent strip, i.e. "how far has audio actually been produced".

Known trade-off: vibrato and volume are not yet written into `.ustx` / `.vvproj` (the two formats express them differently); drafts in `SongDraft` do persist them, and old drafts read back as no-vibrato / 1.0×.

## 8. Verification status (honest)

Done:

1. **The call chain really runs on the JVM** — `tools/SmokeTest.java` follows exactly the app's order
   (ORT→OpenJtalk→Synthesizer→loadVoiceModel→createAudioQuery→speed/pitch/intonation→synthesis) on x86_64 Linux and
   produces a 3.68 s / 24 kHz mono WAV, RMS 1930, peak 14071 — not silence; 2.7 s including model load.
2. **Rate/pitch mapping measured**: `speedScale` 1.0/1.5/0.6 → 1.81s/1.21s/3.02s; `pitchScale` ±0.5 → about 1.37×/0.71×
   of F0.
3. **APK builds**, `aapt2 badging` confirms minSdk 26 / targetSdk 34 / package `com.styisme.voicevoxport`, and the four
   `.so` files land in the right per-ABI directories.
4. **Multilingual config is really in the package**: `aapt2 dump xmltree --file res/xml/locales_config.xml` lists
   `en`/`zh-CN`/`ja`; `<application>` carries `android:localeConfig`; `AppLocalesMetadataHolderService` is in the manifest
   with `enabled=false` and the `autoStoreLocales` meta-data; `badging` shows `application-label-ja` / `-zh-CN`.
5. **(0.4.0 history) the external API protocol was exercised against UtauTTS's real server**: its `LocalApiServer.java`
   copied verbatim to a desktop JVM (only `AppLog` stubbed) plus an echo backend on 8765:
   - `GET /v1/health` with `X-UtauTTS-Token` → `{"ok":true,...}`; without → 401
   - `GET /v1/info` parses `plans` / `voicebanks` / `defaults.mora_duration_ms`
   - `POST /v1/synthesize` with the JSON this client actually builds (`text`/`language`/`phonemizer`/`voicebank_id`/
     `mora_duration_ms`/`pitch_offset_cent`/`intonation_strength`) → 200 `audio/wav` with `X-UtauTTS-Duration-Ms`,
     `-Units`, `-Reading`, `-Elapsed-Ms` headers. The echoed body matched what the client sent byte for byte.
6. **0.5.0's icon and foreground service are in the package**: `badging`'s `application-icon-*` all point to
   `mipmap-anydpi-v26/ic_launcher.xml`; `dump xmltree` confirms `EngineApiService` with `foregroundServiceType=dataSync`;
   `INTERNET` / `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_DATA_SYNC` / `POST_NOTIFICATIONS` are all present; `dexdump`
   contains `LocalApiServer` / `EngineApiService` / `SentenceSplitter` / `WavMux` / `ApiPrefs`.
7. **The TTS service is really in the package**: `aapt2 dump xmltree` confirms `.TtsService` with `BIND_TTS_SERVICE` +
   `TTS_SERVICE` action + `DEFAULT` category + `tts_engine` meta-data; `dexdump` confirms `TtsService` /
   `VoicevoxRuntime` / `LogStore` are in the dex.

### A real bug fixed in 0.6.0: "1 engine registered, 0 voicebanks"

The screenshot showed UtauTTS's "external voicebank engine" as `Voicevox · 127.0.0.1:8765 · 0 voicebanks`. That is not a
connection failure (which shows "cannot reach engine: …") — it **connected and received an empty list**.

Cause: `/v1/voicebanks` used `VoicevoxRuntime.peek()`. `peek()` only reads the singleton without triggering a load, while
`EngineApiService` warms up on a separate thread (160 MB of models to disk plus building the ONNX session, tens of
seconds at minimum). During that window `peek()` is always `null`, so the code dutifully returned
`{"voicebanks":[],"count":0}` — the peer saw zero voicebanks.

Fix (`LocalApiServer.kt`):

- New `readyEngine(app)`: when `peek()` is empty, call `VoicevoxRuntime.get(app)` **right there**. `get()` has a lock, so
  if the warm-up thread is loading it waits for that same instance instead of loading twice; on failure it logs and
  returns empty, so the peer gets a 503 rather than a fake success.
- `/v1/voicebanks`, `/v1/info`, `/v1/synthesize` all go through `readyEngine`.
- Every request logs one line like `GET /v1/voicebanks -> 200 1234B`, so the in-app log immediately shows whether the peer
  asked at all and what status it received.

After installing 0.6.0, tap "Refresh voicebanks" once in UtauTTS (the previously registered entry re-fetches the list).

8. **0.7.0's card conversation page and vvproj are in the package**: `aapt2 dump badging` still shows
   `launchable-activity` as `ChatActivity`, versionName 0.7.0; `dexdump` contains `ChatActivity` / `VvProj` / `UiPrefs`;
   all `card_*` / `vvproj_*` strings exist in the three `strings.xml` files (a missing one fails the build beyond
   `MissingTranslation`, and the build passed).
9. **`.vvproj` structure checked against official docs**: `appVersion` / `talk.audioKeys` / `talk.audioItems` /
   `voice.styleId` / `query.accentPhrases[].moras[].{text,consonant,consonantLength,vowel,vowelLength,pitch}` /
   `pauseMora` / `isInterrogative` all match what the VOICEVOX editor writes (cross-checked against a .vvproj format write-up
   and the AudioQuery definition in VOICEVOX sources). **I have never opened an exported file in the real VOICEVOX desktop
   app** — that step is yours to verify.

Not done: **no real device or emulator run** (no Android device, no KVM here). So "JNI dlopens the .so from
nativeLibraryDir on ART" is reasoned, not measured. The 0.5.0 loopback HTTP server was **only checked at the code level
against the peer's parsing rules, never started in a process** (the Kotlin service needs an Android Context and cannot run
on a desktop JVM), and app ↔ real-device UtauTTS integration was never attempted. To actually integrate, first solve
UtauTTS's cleartext HTTP restriction (section 7), otherwise it cannot reach any `http://127.0.0.1` engine. The
**language switch itself has never been tapped on a device** — per-app locale is pure AppCompat behaviour with low risk,
but "the dropdown resets after PopupMenu recreates the Activity" can only be seen on hardware. If startup hangs at
"loading engine…", check the `dlopen by path:` line in the log — the app already implements the two-level strategy of
absolute path first, soname fallback.

### 0.8.0 diagnostics (the "0 voicebanks" round)

The server no longer returns an empty list (all three endpoints use `readyEngine()`), so any remaining cause is on the
peer side. Two things were added:

- **Connection counter**: `LocalApiServer.connectionCount`, incremented on each `accept` and logged as
  `conn #n from <ip>`; the fourth parameter of the settings status line shows the cumulative count.
- **Self-test button**: "Run self-test" hits its own `/v1/health` and `/v1/voicebanks` with an HTTP client, showing the
  HTTP code / voicebank count / elapsed time, cleanly separating "the server is broken" from "the peer never connected".
  (This is why `network_security_config` was re-added: cleartext allowed only for `127.0.0.1` / `localhost`.)

Decision table — tap "Refresh voicebanks" on the peer once:

| Connection count | Meaning | Next step |
| --- | --- | --- |
| +1, list still empty | The peer asked but failed to parse | Check fields (is `id` a plain numeric string), check both logs |
| Unchanged | The peer sent no request (usually cached an earlier empty result) | Fix on the peer side: do not cache an empty list |

The peer-side issue is written up separately in `../UtauTTS-外部声库引擎-0声库问题.md`.

## 9. Adding other voice models

`.vvm` files are self-contained (one file may hold several characters). Grab `N.vvm` from
[voicevox_vvm releases](https://github.com/VOICEVOX/voicevox_vvm/releases):

- drop it into `app/src/main/assets/models/` and rebuild; or
- `adb push 3.vvm /sdcard/Android/data/com.styisme.voicevoxport/files/voicevox/models/` and restart the app.

The code loads every `.vvm` under `models/` and expands all styles in the dropdown — no logic change needed.

Since 0.8.0 it is even easier: open the app's "Voicebanks" page (side ⋮ menu → Manage voicebanks) and tap download; all
27 packages (53 characters / 138 styles) are listed there and usable once downloaded.

## 10. License and attribution (do not remove)

This project's **code** is MIT (see [LICENSE](LICENSE)). But an APK contains more than code; the per-item boundaries are
in [LICENSE-SCOPE.en.md](LICENSE-SCOPE.en.md) and the full texts in [`licenses/`](licenses/):

| Component | Terms | Key points |
| --- | --- | --- |
| This project's source | MIT | Use freely, keep the copyright and license notice |
| `voicevox_core` (AAR) | MIT (© 2021 Hiroshiba Kazuyuki) | MIT since 0.16; LGPL up to 0.15 — do not mix them up |
| `voicevox_onnxruntime` | VOICEVOX ONNX Runtime terms of use | **Not MIT**; based on MIT ONNX Runtime but the custom build adds its own terms |
| Open JTalk dictionary | Modified BSD (© 2009 NAIST) | Keep `assets/dict/COPYING` |
| Voice models `.vvm` | VOICEVOX voice model terms of use | "組み込んで再配布" is allowed, but audio must be credited |

Hard requirements for the voice models: when publishing synthesized audio you must write `VOICEVOX:character`
(e.g. `VOICEVOX:四国めたん`, `VOICEVOX:ずんだもん`, `VOICEVOX:波音リツ`); decompiling and publishing the methods is
forbidden, as is harming the authors or third parties and violating public order and morals; some characters additionally
forbid political/religious use — see the full text (`assets/licenses/voicevox_vvm_TERMS.txt` and
[`licenses/VOICEVOX-VOICE-MODEL-TERMS.txt`](licenses/VOICEVOX-VOICE-MODEL-TERMS.txt)).

Since 0.19.0 the app ships a "Settings → Licenses & credits" page that renders MIT, the license-scope note, the
third-party list, both VOICEVOX terms and the dictionary `COPYING` verbatim in-app, plus a "Copy credit line" button
(default `VOICEVOX:ずんだもん`; change it to the character you actually used). Those texts are copied from the repository
root into `assets/legal/` at build time by `copyLegalDocs`, so the repository and the APK show the same single copy.

In CI, `tools/check-legal.sh` verifies after packaging that the three term files, the three documents under
`assets/legal/`, the dictionary `COPYING`, the voice model and the native libraries are all inside the APK, and refuses to
upload otherwise — legality is enforced by a script, not by memory.

## 11. Possible next steps

- Pre-arm the next segment with `setNextMediaPlayer` between singing chunks to remove the few milliseconds of file switch
  (there is still one `prepare()` per segment boundary).
- Import user dictionaries (`UserDict`); `TMPDIR` is already set up; the official API's `/user_dict*` currently returns 501.
- The official API's `/speaker_info` currently leaves icon/portrait/preview empty (no official assets bundled); showing
  them would require bundled assets and verified permission.
- `.vvproj` / `.ustx` export drops audio tracks with no UI warning; a "audio tracks are not exported with the project"
  notice is needed.
- Device verification gaps: `MediaPlayer` segment playback, pinch gestures and `MediaCodec` audio-track decoding are only
  verified logically on the desktop, never as a full flow on hardware.
