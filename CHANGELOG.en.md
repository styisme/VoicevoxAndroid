# Changelog

[简体中文](CHANGELOG.md) · [繁體中文](CHANGELOG.zh-TW.md) · **English** · [日本語](CHANGELOG.ja.md) · [한국어](CHANGELOG.ko.md)

Versions follow semantic versioning: bug fixes bump PATCH, features bump MINOR, breaking changes bump MAJOR.
`versionCode` simply increments by one (currently 0.45.1 = 65); that `major*10000+minor*100+patch` scheme is not used here.

## [0.48.0] - 2026-12-26

**New feature: streaming speech**

- Wired VOICEVOX CORE 0.17.2 `Synthesizer.streamingSynthesis` into system TTS: audio is now produced and delivered while inference is still running, instead of waiting for the whole sentence. The first segment (~0.5 s of audio) is pushed to the system via `SynthesisCallback.audioAvailable` as soon as it is ready
- New `[tts-perf] first-audio Nms stream=true` and `stream first/total/blocks/bytes` log lines make first-sentence latency directly comparable
- Fallback: only when the stream yields **no audio at all** (native error, empty result) do we re-run the whole-sentence path, so nothing is spoken twice. On user stop the stream is `close()`d immediately and the partial audio is **not** cached
- Cache integration: a fully drained stream is wrapped with a 44-byte RIFF header into the same TTS cache, so repeated sentences skip inference entirely; a cache hit is delivered as one block
- New settings switch "Streaming synthesis (lower first-sentence latency)", on by default; turn it off if a device shows stutter. The cache key includes the switch
- New `TtsPcm` helper (raw PCM ⇄ WAV: header wrap/unwrap, frame math) with 5 unit tests

## [0.47.12] - 2026-12-26

**Dependency upgrade**

- VOICEVOX CORE 0.17.1 → 0.17.2. Upstream only publishes the AAR on GitHub Packages (needs `read:packages`), so this repo now builds it: `cargo ndk` for `libvoicevox_core_java_api.so` (arm64-v8a and x86_64), `javac` for the Java bindings, packed into `app/libs/voicevoxcore-android-0.17.2.aar`
- 0.17.2 fixes the Rust panic when a voice model is unloaded mid-synthesis, and documents that memory is not freed while a `SynthesisStream` holds a model reference
- The Java API gains streaming synthesis (`Synthesizer.streamingSynthesis` / `SynthesisStream`); not wired up in this release (kept for 0.48.0 to cut TTS first-audio latency)
- Voice models in the new `vvm_format_version=3` cannot be used on 0.17.2 (it reports engine-internal-only and panics); that needs 0.17.3. This release still ships v1 models
- ONNX Runtime is unchanged: VOICEVOX fork 1.17.3 (arm64-v8a / x86_64)

## [0.47.10] - 2026-12-16

- Long text was silently cut at `MAX_CHUNKS=64`, dropping the sentence tail; it now logs `text truncated: n/m chars`
- A bad WAV header mid-utterance returned without `error` after `start` had fired, so the system waited forever for `done`; it now always errors out
- `LogStore` timestamps now go through a synchronized `SimpleDateFormat` (concurrent TTS/UI writes could garble times or throw)
- Deferred model loading failures were swallowed and still logged as `deferred done`; they now log `deferred FAILED` with the stack
- A broken user-imported `.vvm` no longer kills the whole engine: startup tries each file, skips the bad one and logs `skip broken model`

## [0.47.9] - 2026-12-16

**Fixes**

- Serialized + verified asset unpacking: concurrent callers could leave a half-copied dictionary ("unpacked in 15 ms"), making `OpenJtalk` throw `NotLoadedOpenjtalkDictException`
- Lazy loading now also triggers on UI/chat/export synthesis (previously only system TTS), so remaining `.vvm` files no longer wait the full 30 s
- Deferred loading waits for 2 s of engine idleness before taking the lock

## [0.47.8] - 2026-12-16

- Much lower first-utterance latency: startup now loads only the `.vvm` containing the currently selected voice; the rest are loaded in the background after the first sentence (on device `s0.vvm` alone costs 6.8 s of the 8.5 s init)
- New `[tts-perf]` timing split: `query` (OpenJTalk query building) vs `inference` (neural inference)

## [0.47.7] - 2026-12-15

- Fix the sample (and all system speech) reading a voice other than the one chosen in settings: placeholder voices were resolved to "the engine's first style", so the synth stage thought the system had named that voice and skipped the configured one
- Placeholders now always resolve to `PENDING_STYLE(-1)` (still non-null, so `loadVoice` passes), and synthesis uses `chooseStyleId()`: explicitly named voice > configured voice > first style; a stored name pointing at a deleted .vvm falls back correctly too

## [0.47.6] - 2026-12-15

- Answer `GET_SAMPLE_TEXT`: before the "listen to sample" button works, the system asks the engine for sample text. Nothing answered it, `onSampleTextReceived()` never fired, so the button stayed grey even with "fully supported" shown. It now returns a Chinese / English / Japanese sample sentence, with `RESULT_OK`(0) = `LANG_AVAILABLE`
- Fix the engine settings shortcut: `tts_engine.xml` pointed `settingsActivity` at `MainActivity` (the single-sentence screen); it now opens `TtsSettingsActivity`, which is also `exported` so the Settings process can launch it

## [0.47.5] - 2026-12-15

Fixed the actual cause of "default language: Chinese (China) not supported" — **our return constants were wrong**.

- `TtsCompat`'s `LANG_*` values were `0 / 1 / 3`, while AOSP uses `-2 / -1 / 0 / 1 / 2`. `zho-CHN` returned 3, `TextToSpeechService.getDefaultVoiceNameFor()` only accepts 0/1/2 and returns null on 3 → client `setLanguage(zh-CN)` returns `LANG_NOT_SUPPORTED(-2)` → settings page says not supported and greys out the sample button. Japanese returned 1, which happened to be valid, hiding the bug for three versions
- Device self-check (0.47.4 probe): `setLanguage(ja-JP)=1` ok, `setLanguage(zh-CN)=-2`, `setLanguage(en-US)=-2`, `getDefaultVoice=null`
- Now: exact language+country → `LANG_COUNTRY_VAR_AVAILABLE(2)`; language only/different country → `LANG_AVAILABLE(0)`; unknown → `-2`
- Added a unit test pinning the five constants to AOSP values (216 cases)

## [0.47.4] - 2026-12-15

- Fix the 0.47.3 self-check probe: `TextToSpeech` is now constructed on the **main thread** and hooked in `VoicevoxApp` — the previous build created it on a background thread where the init callback never dispatched, leaving no `[tts-probe]` lines at all

## [0.47.3] - 2026-12-15

- New "TTS self-check" log: on app start the client-side API is used to ask our own engine `isLanguageAvailable / getDefaultLanguage / getVoices / getDefaultVoice / setLanguage(zh·ja·en)`, recorded in the diagnostic report (`[tts-probe]`). The default-language verdict lives in the Settings process, so this is the only way to see where it breaks
- `CHECK_TTS_DATA` now also logs the exact locale list handed to the system

## [0.47.2] - 2026-12-15

Found the real cause of the "default language status" row: the locale list never reached the system.

- Fix the layer 0.47.1 missed: `TtsCheckDataActivity` reported `EXTRA_AVAILABLE_VOICES` with `putExtra(String[])`, while the settings page reads it with `Intent.getStringArrayListExtra()`. The type does not match, so it always comes back `null`. That leaves `mAvailableStrLocals` empty → no language entry, "not supported", greyed-out sample playback, regardless of what the engine answers (0.47.1 still reproduced on device while the log showed `query zho-CHN → 3`)
- Now uses `putStringArrayListExtra(ArrayList<String>)`, same for `EXTRA_UNAVAILABLE_VOICES`; the list still comes from `TtsCompat.LANGUAGES`
- `TtsCompat.availableVoiceList()` replaces `availableVoiceStrings()`, returning the type the system actually reads

## [0.47.1] - 2026-12-15

The system "Text to speech" page no longer misjudges the default language status.

- Fix "Default language status: not supported (Chinese, China)" sticking on and the sample playback staying greyed out: `onGetLanguage()` used to return only `jpn` with an empty country, while the settings page builds the string `jpn` and compares it against the `jpn-JPN` entries reported by `CHECK_TTS_DATA`. It never matches, so the page declares the language unsupported without even looking at the `setLanguage()` result. It now returns the protocol triple `jpn-JPN` / `zho-CHN` / `eng-USA`, and the current language is kept in sync on every synthesis request
- The language table moved into `TtsCompat.LANGUAGES`: `TtsService.onGetVoices()`, `onGetLanguage()` and `TtsCheckDataActivity`'s `EXTRA_AVAILABLE_VOICES` are now one source instead of two hard-coded copies
- Unit tests 212 → 215 (triple carries the country code, triple must appear in the advertised voice list, system language falls back to Japanese)

## [0.47.0] - 2026-12-12

The lane strip can be turned off, and audio blocks can finally be trimmed.

- Track lanes are optional: menu "Show / Hide track lanes"; when hidden the roll fills the whole area. The choice is stored in `ui_prefs`
- Three drags on an audio block: the middle moves it, the left edge trims the head (the right end stays on the timeline), the right edge trims the tail
- The waveform only shows the untrimmed remainder; the active track's block prints its start and end time, muted blocks dim and stop responding to drags
- `.vvmproj` gains `trim` and `length` for audio tracks (missing fields read as 0); playback and export read PCM from start + trim with the block length, cutting at the tail
- Unit tests 210 → 212 (trim/length math and project round trip)

## [0.46.0] - 2026-12-12

Audio tracks finally have a place of their own: a new lane strip above the piano roll shows one row per track on a shared timeline, so audio is no longer a background block squeezed under the notes.

- Track lanes: one row per track — singing tracks draw note bars, audio tracks draw a waveform block. Tap a row to make it active, long-press to open that track's settings. Up to 4 rows are shown; more tracks are reached from the top track bar
- Audio gets its own waveform lane: drag it sideways to set its start (`audioOffsetTicks`); playback and export mix from that start, and windows that cross the start are padded with silence instead of pulling the audio earlier
- Lanes and roll share the horizontal viewport: scrolling, zooming and the playhead stay aligned
- `.vvmproj` stores an optional `offset` for audio tracks; old projects without it open at 0
- Unit tests 205 → 210 (`AudioLaneTest`, 5 cases: offset math, project round trip, legacy fallback, mix delay)

## [0.45.1] - 2026-12-11

Fixes one omission in 0.45.0: the language menu in Settings listed only four languages, so **Traditional Chinese and Korean were not reachable there**. 0.45.0 added both to the reading screen and the onboarding screen, but the Settings copy was still a hand-written old list. All three entry points now read a single `LocaleUtil.SELECTABLE`, guarded by a unit test on count and order.

- Settings now offers "Traditional Chinese" and "한국어", matching the other two entry points, in the order System → 日本語 → 简体中文 → 繁體中文 → 한국어 → English
- Added `LocaleMenuTest`: all five languages present, no duplicates, each with its own label resource
- 205 unit tests, 0 failures, `versionCode 65`; same signing key, installs over 0.45.0

## [0.45.0] - 2026-12-11

Clears all four items that 0.44.0 listed as "not in this release": **prosody editing**, **per-phoneme singing lengths**, **per-mora detail from `.vvproj`**, and a **Traditional Chinese and Korean interface**.

### Added: prosody editing

The editor no longer mutates the JNI `AudioQuery` directly. A serialisable data model is the single source of truth instead — `ProsodyMora` / `ProsodyPhrase` / `ProsodyModel` in `Prosody.kt` — so phrase boundaries, the accent nucleus and per-mora lengths survive in drafts and project files, and can be verified case by case in JVM tests.

- **Split a phrase**: cut before the selected mora. The left nucleus clamps to the left phrase length; the right nucleus becomes `accent − left length`, clamped. Pause and interrogative marker follow the right phrase, and the left phrase sets `pause = null`.
- **Merge phrases**: join two adjacent phrases with the nucleus `a1 + a2 − 1`, clamped; the pause comes from the right phrase. Merging the last phrase is a no-op.
- **Move the nucleus**: shift it one mora left or right, with morae before the nucleus shown in bold, so it is obvious where the stress falls.
- **Per-mora lengths**: three sliders for consonant 0–300 ms, vowel 20–1000 ms and pause 0–2000 ms; morae without a consonant disable the consonant slider. Ranges are clamped inside `withMoraLengths` / `withPauseLength` rather than relying on the UI.
- **Where it lands**: `VoiceEdit` gains a `prosody` field. `synthesizeEdited` applies `ProsodyModel.applyTo(query, model)` before any other edit, and `.vvproj` export rebuilds from the same model, so manual phrase boundaries and nuclei reach downstream tools.
- **Reset**: the editor keeps the auto-analysed result and a "changed" flag, writes nothing into project files when untouched, and can return to the automatic result in one tap.

### Added: singing

- **Per-phoneme lengths**: with notes selected, set "Consonant ×" and "Vowel ×" (0.2–4.0). `SongScore.toEngineScore()` assigns a stable id to every voiced note (`n$index`), core copies it into `FramePhoneme.noteId`, and `SongPhonemes.apply()` rewrites `frameLength` per note before rebuilding f0 and volume. Multipliers are applied after `createSingFrameQuery` and before tuning is written, so tuning curves stay on the right frame numbers.
- **Frame resampling**: `resample()` is a pure, testable function (nearest neighbour) mapping an old frame sequence onto a new length, filling out-of-range points with a fallback.
- **Project round trip**: `.vvmproj` gains `"phoneme": {"consonant", "vowel"}`, written only when actually changed; the 1.0 default is not stored.

### Added: per-mora detail from `.vvproj`

- Importing `.vvproj` no longer discards the `query` field: `VvProj.Item` keeps the raw query string and `ProsodyModel.fromQueryJson()` parses its camelCase form (`accent`, `moras`, `pauseMora`, `isInterrogative`) straight into an editable model. A whole project object or a single query both parse; bad data returns null instead of throwing.

### Added: languages

- **Traditional Chinese** (`values-zh-rTW`): all 649 strings generated from the simplified set with OpenCC `s2twp`, using Taiwan terminology (軟體, 設定, 快取, 聲庫).
- **Korean** (`values-ko`): 649 strings translated by hand, following the terminology already used in the UI (음성 엔진, 모라, 억양).
- The language picker, first-run setup and settings page each gain two entries; `SettingsTransfer` includes them in its allow-list, so a settings export never drops the language.
- `LocaleUtil` fallbacks: `zh-TW` falls back to `zh` for voicebank names (no dedicated Japanese-to-Traditional transcription), `ko` falls back to `en` (upstream has no Korean character names). `zh-TW` / `zh-Hant` is checked before `zh`, otherwise Traditional is swallowed as Simplified.

### Not in this release

- **Engine port / thread count / background start-stop**: needs safe in-process engine rebuilds, which touches the serial queue and the TTS service.
- **Automatic voicebank catalogue updates**: needs a new catalogue source and verification strategy, so a half-updated catalogue cannot mark installed voicebanks as unknown.

### Verification

- New `ProsodyTest` (13 cases: splits keep every mora, pause follows the right phrase, nucleus conversion, out-of-range rejection, merged nucleus addition and clamping, merging the last phrase is a no-op, nucleus and length clamping, JSON round trip, bad JSON, `fromQueryJson`, empty query) and `SongPhonemesTest` (8 cases: vowel test, equal-length / stretch / compress resampling, out-of-range fallback, empty input, only notes with multipliers collected, no multiplier means no work). Total **201 tests, 0 failures**.
- Boundaries: `ProsodyModel.applyTo` wraps the final `query.validate()` in `runCatching` and falls back silently instead of interrupting reading; per-phoneme lengths depend on core filling in `noteId`, and everything beyond the pure computation is covered by JVM tests only — on-device listening checks are still pending.

## [0.44.0] - 2026-12-11

Closes the remaining protocol-level gaps in one go: **presets**, a writable `/setting`, and an **MCP endpoint**. None of them changes the audio itself, which is why they ship apart from tuning and singing — if a device misbehaves, the regression can be bisected to the protocol layer.

### Added

- **Parameter presets**: a "Parameter presets" entry on the single-sentence page; tap an entry to apply speed / pitch / intonation plus the voicebank, long-press to delete, and save the current values as a new preset. Presets live in `presets.json` with the official `Preset` fields (`id`, `name`, `speaker_uuid`, `style_id`, four scales, pre/post silence length).
- **`/presets` family**: `GET /presets`, `POST /add_preset`, `POST|DELETE /delete_preset`, `POST /audio_query_from_preset` (build an AudioQuery from a preset, taking its `style_id`). These used to be 404 / 501.
- **Writable `/setting`**: `GET` reports the current acceleration preference; `POST {"use_gpu": bool}` stores it. Rebuilding the backend takes seconds and is deliberately not done inside this request — the client would only see a timeout. It applies immediately from Settings, or on the next launch, and the response says so.
- **MCP endpoint `POST /mcp`**: JSON-RPC 2.0 with `initialize`, `ping`, `tools/list` and `tools/call`. Tools: `list_speakers`, `audio_query`, `synthesis` (base64 WAV), `user_dict_list`, `user_dict_add`. Tool calls are forwarded to the same `EngineApi`, so validation is identical to the HTTP API.

### Implementation

- Preset ids are allocated and never reused (`nextId()` = max + 1), so an official client can `GET /presets` then overwrite the same id with `add_preset`.
- MCP implements only the required methods: `resources/*`, `prompts/*` and SSE progress are **not implemented** and answer `-32601`, instead of an empty list pretending support.
- MCP `synthesis` builds a query first; it only overrides `speedScale` / `pitchScale` / `intonationScale` and leaves the rest at engine defaults.

### Not in this release

- **Intonation editing** (accent phrase split/merge, accent nucleus position, separate consonant / vowel / pause lengths): it changes the AudioQuery pitch and duration model, i.e. it changes how the voice sounds, so it needs its own release with on-device listening checks.
- **Song phoneme-length editing, editable pitch curve, per-mora detail on `.vvproj` import**: same reason, plus it touches the singing render path.
- **Traditional Chinese / Korean UI**: beyond the three current languages that is ~650 strings × 2, to be scheduled separately.
- **Engine port / threads / start-stop, automatic voicebank catalog updates**: the first needs in-process engine rebuilds, the second a new catalog source; both are left for later releases.

### Verification

- New `PresetStoreTest` (5 cases: overwrite, id allocation, delete, on-disk field names, missing file) and `McpTest` (8 cases: initialize, tools/list, schema, notification without body, unknown method, bad JSON, no-engine error, unknown tool). Total **180 tests, 0 failures**.
- Both ABI release builds pass, signed with the same certificate as 0.42.0–0.43.0.

## [0.43.0] - 2026-12-11

Adds the one thing the official editor uses most and this port kept empty: a **user dictionary**. Names and loanwords used to be misread with no way out except rewriting the text — that just pushed the problem back to the user. This release makes “written form → katakana reading” registrable, importable, exportable, and actually applied before synthesis.

### Added

- **User dictionary page** (Settings → User dictionary): lists every entry; tap one to change the form, reading, part of speech or priority; delete from the entry dialog; import / export the official dictionary JSON (uuid → word) and clear everything.
- **Replacement before synthesis**: every “text → AudioQuery” path (reading, per-mora editing, system TTS, `/audio_query`) goes through the dictionary. At any position the **longest match** wins; ties go to the **higher priority** (0–10).
- **Official HTTP endpoints**: `GET/POST /user_dict`, `PUT/DELETE /user_dict_word`, `POST /import_user_dict` are live instead of returning 501. `accent_type`, `word_type` and `priority` are read and returned as the official fields; a non-katakana reading is rejected with 422.

### Implementation

- Entries live in `user_dict.json` in app-private storage with the shape of `GET /user_dict`, so a dictionary exported from the official editor imports directly.
- Replacement is a **single pass and non-recursive**: matched source text is skipped, so a reading produced by one entry is never matched by another; `A→B`, `B→C` cannot chain inside one sentence.
- Sentence cache keys include a fingerprint of the entries, so editing one word re-synthesizes the affected sentences instead of replaying the old reading.

### Limits

- The official dictionary goes into CORE and is used by OpenJTalk **during analysis**, which also affects the accent nucleus. This port replaces at the **text layer**; `accent_type` is stored and returned faithfully but does **not** drive accent computation. README and the `/user_dict` docs say so instead of pretending.
- Entries only affect text requests; `is_kana=true` requests are already kana and are left alone.

### Verification

- Ten new `UserDictTest` cases: longest match, priority on the same form, non-recursive replacement, empty entries, import override, round-trip field fidelity, update/delete by uuid, katakana validation, survives reopening from disk. Total **167 tests, 0 failures**.
- Both ABI release builds pass, signed with the same certificate as 0.42.0 / 0.42.1 / 0.42.2.

## [0.42.2] - 2026-12-10

Fixes the half 0.42.1 missed: on a real device, after selecting this app as the preferred engine, the system page **still** said "Chinese (China) not supported" and kept the sample greyed out. The cause was not the return code but the **default voice name changing with the warm-up state**.

### Fixed

- **The default voice name no longer changes after warm-up.** The framework client caches one `getVoices()` list when it binds the engine, and `getDefaultVoice()` only looks names up in that cache. 0.42.1 answered with the placeholder `voicevox-ja-zh` before warm-up and switched to the real `voicevox-2-zh` afterwards — at page open the engine is still extracting, so the cache only holds placeholders, and the later real name is not found, leaving `getDefaultVoice()` null. The page stayed unsupported and never recovered. The default name is now always the placeholder, which exists in every enumeration.
- **Placeholders are always listed**: the three names (`voicevox-ja` / `-zh` / `-en`) appear in `onGetVoices()` before and after warm-up, ahead of the real voices; real styles are still published as character / style × three languages, so a specific character stays selectable.
- **Numeric voice names are accepted more loosely**: `styleIdOf` accepts `voicevox-<number>[-zh|-en]` whenever the number is valid, without requiring the style to be listed right now. A name stored in Settings whose `.vvm` was later removed no longer makes `loadVoice` fail and drag the whole engine to "unavailable"; a genuinely missing style falls back to the voicebank chosen in settings at synthesis time.
- **Handshake logging**: `query <lang>-<country> → <result>`, `default voice …`, `onGetVoices → N` and `onLoadVoice …` all go to the ring log, so a device log shows exactly what the system asked.

### Implementation

- `TtsCompat` gains `defaultVoiceName()` and `voiceNames()`, turning "the default name must exist in the same voice list" into an assertable invariant; `styleIdOf` changes semantics from "must be listed" to "a valid number is enough".
- Two new unit tests: the default name resolves before and after warm-up, and real voices remain individually selectable afterwards; the old "unknown numeric name returns null" assertion is updated to the new semantics.

### Verification

- 157 unit tests, 0 failures; both ABI release builds pass, signed with the same certificate as 0.42.0 / 0.42.1.

## [0.42.1] - 2026-12-10

Fixes the **second handshake** of system speech: MIUI / HyperOS text-to-speech kept showing
"Default language status: Chinese (China) not supported" with the sample greyed out. 0.41.1 only fixed the
return code; two more things were still broken.

### Fixed

- **Placeholder voices could not be resolved**: the system's `setLanguage()` chain is
  `isLanguageAvailable → getDefaultVoiceNameFor → **loadVoice** → getVoices()`, and any ERROR from `loadVoice`
  becomes `LANG_NOT_SUPPORTED`. For the few seconds after the engine binds, before `voiceStyles` is enumerated
  (the first launch unpacks 100+ MB), `resolveStyleId("voicevox-ja-zh")` returned null, so the page showed
  "not supported" from the moment it opened and never recovered. Placeholder names now resolve to the sentinel
  `-1`, `loadVoice` succeeds, and synthesis falls back to "the voicebank chosen in Settings → the engine's first style".
- **Country codes were only accepted as two letters**: the framework passes ISO 3166-1 alpha-3 (`zho` / `CHN`);
  0.41.1 compared `CHN` against `CN`, never matched, and degraded to `LANG_AVAILABLE`. `CHN→CN`, `JPN→JP`,
  `USA→US` are now normalised and a full language+country match reports 3.

### Implementation

- The decisions and naming moved into pure logic `TtsCompat` (`availability` / `normalizeCountry` /
  `isPlaceholderVoice` / `styleIdOf`); `TtsService` only delegates.
- New `TtsCompatTest` (7 cases): ISO3/ISO2 normalisation, exact match → 3, language-only or other country → 1,
  unknown language → 0, placeholder names per language, placeholders resolve before warm-up, real and unknown names.

### Verification

- **156 unit tests, 0 failures**; both ABIs build; the signing certificate is unchanged from 0.42.0.

## [0.42.0] - 2026-12-10

**Chinese tone prosody (experimental)**: the four Mandarin tones are written into pitch targets, so a
Japanese voicebank no longer reads Chinese as one flat Japanese-sounding line.

### Added

- Regenerated the built-in reading tables **with tone digits** (`ma1` / `yin2` / `hao3` / `ma4`):
  26,704 characters and 3,365 phrases, about 30 KB larger. Generator lives in `tools/gen-zh-assets.py`
  (needs pypinyin at build time only).
- `ZhJa` now also produces a speech plan: kana plus a tone per syllable plus which pauses we inserted.
  Syllables are separated by `、` so each becomes its own accent phrase — desktop measurement showed
  in-phrase interpolation flattens written tone targets.
- `ZhTone`: per-tone semitone templates (T1 flat-high +2.5, T2 low-start −1.6, T3 lower −2.6,
  T4 high-start +2.6), declination (−0.35 per syllable, capped at −3), statement fall and question rise,
  strength 0–2. `mora.pitch` is ln(Hz), so semitones convert by `ln2/12`.
- Settings → Chinese reading card gains a "Chinese tone prosody (experimental)" switch and strength
  slider, **off by default**; the settings travel with export/import.
- Inserted pauses are shortened to 60 ms, otherwise every character drags like a telegram; punctuation
  pauses are untouched.

### Notes

- Applies to read-aloud paths only (chat, single sentence, system TTS); singing still uses the plain
  kana conversion, lyrics are never split.
- Limited by the Japanese phone inventory and mora granularity: this improves tone contrast and
  intelligibility, it is not standard Mandarin.
- Strength 1.0 is the measured baseline; 2.0 is deliberately exaggerated so you can confirm it moves.

### Verification

- 149 unit tests, 0 failures (new `ZhToneTest` 6, `ZhJaPlanTest` 4: tone directions, multi-mora
  spread, strength 0 no-op, mismatch protection).
- Desktop probe (Linux core 0.17.1 + `0.vvm`): unsplit phrases flatten the contour, per-syllable
  phrases keep all four targets.

## [0.41.1] - 2026-12-10

Three fixes: **the system TTS handshake**, **names on the singing screen**, and **the terms text in setup**.

### Fixed

- **Preferred engine reverting**: new `TtsCheckDataActivity` (`Theme.NoDisplay`, `exported=true`)
  answers `android.speech.tts.engine.CHECK_TTS_DATA` with `CHECK_VOICE_DATA_PASS`.
  Huawei EMUI / HarmonyOS probe an engine with that legacy intent before saving it as preferred;
  silence reads as "voice data incomplete", so `tts_default_synth` is never written and the user
  sees the choice snap back. Our data is bundled, so PASS is simply the truth; other ROMs ignore it.
- **"Default language status: Chinese (China) not supported"**: `onIsLanguageAvailable()` no longer
  returns `LANG_COUNTRY_AVAILABLE(2)`. AOSP's `getDefaultVoiceNameFor()` accepts only 1 and 3, returns
  null for 2, which makes `getDefaultVoice()` null, marks the engine unsupported and greys out the
  sample. Now exact language+country returns 3, language-only or mismatched country returns 1,
  unknown returns 0.
- **Every voice declared Japanese**: `onGetVoices()` now reports each style under ja / zh / en
  (`-zh` / `-en` suffixes; the old `voicevox-<id>` still resolves), ordered system language first,
  then Japanese, so a ROM that takes the first entry as default no longer lands on Japanese.
- **Singing screen still showing Japanese names**: singing style ids from `s0.vvm` are not in
  `VoiceCatalog.packs`, so `labelOfStyleId()` returned null and the UI fell back to the engine's
  Japanese "character / style". `localizedSingingStyles()` now builds labels straight from
  `character()` / `style()`, so speaking and singing share one set of Chinese names.

### Changed

- **Rewrote the terms text in setup** to match what the app actually does: nine setup pages,
  settings import/export (API token excluded), system read-aloud and the Chinese-reading conversion,
  three network cases (voicebank download, update check, loopback API), and an explicit note that
  the Chinese character names are community translations used for display only and change no
  character's terms or credit requirements.

### Verification

- 139 unit tests, 0 failures; `compileReleaseKotlin` passes.
- Both ABI release builds pass; signing unchanged from 0.41.0.

## [0.41.0] - 2026-12-10

Three things: **every character name now has a Chinese name (Moegirl article titles first)**,
**colour has exactly one path left — theme attributes**, and **the old text guide is gone**,
replaced by the on-screen walkthrough. Stale copy left over from the previous version is cleaned up too.

### Added

- **Renamed the whole character table against Moegirl**: speech and singing banks share one `charZh`;
  all 53 characters now have a Chinese name, following `Template:VOICEVOX` article titles —
  俊达萌, 四国玫碳, 春日部䌷, 东北俊子 / 东北伊达子 / 东北切蒲英, 九州宇宙, 中国兔, 模型娘饼子,
  中部剑, Zone子, 幽灵酱, 冥鸣阳葵, 波音Ritsu, 櫻歌Miko, 麒ヶ岛宗麟 and the rest.
  Two characters without their own article (ちび式じい, ナースロボ＿タイプＴ) are translated here:
  迷你式爷爷, 护士机器人T型.
- **`VoiceCatalogNamesTest` (6 cases)**: walks all 53 characters and every style name, requires a real
  Chinese and English name, and pins the Moegirl list so a later "friendlier" edit cannot silently undo it.
- **Tertiary container colours**: light and dark `md_tertiary_container` / `md_on_tertiary_container`,
  so the avatar palette has three container colours to rotate through.

### Changed

- **Every colour now reads a theme attribute**: `bg_oobe_terms` (`?attr/colorSurfaceVariant` + `colorOutline`),
  `bg_chat_gradient` (`colorPrimaryContainer` → `colorSurface`), `bg_avatar_circle`
  (`colorSecondaryContainer`) no longer reference `@color/md_*`, which ignored dynamic colour.
- **Chat avatars**: the six hard-coded pastels are replaced by `colorPrimaryContainer` /
  `colorSecondaryContainer` / `colorTertiaryContainer` plus their `on*Container` text colours; a given
  character still lands on the same slot.
- **Card outline**: `R.color.md_primary` → theme `colorPrimary`.
- **Piano roll**: selected-note text uses `colorOnPrimary`, keys use `colorOutline` / `colorSurfaceVariant`,
  key labels `colorOnSurfaceVariant`, and the text paint defaults to `colorOnSurface`.
- **Tour scrim**: the fallback accent is no longer the MD3 default purple.

### Removed

- **The old text guide**: `GuideActivity`, `GuideCatalog`, `GuideSteps`, `activity_guide`, `item_guide_*`,
  `bg_guide_hint`, 62 `guide_*` strings and 9 chapter arrays in three languages.
  The on-screen walkthrough (`GuideTour` + `TourOverlayView` + `TourGeometry`) stays and loses nothing.
- **The first-launch "want a guide?" dialog**: `maybeAskGuide()`, `UiPrefs.guideAsked` / `setGuideAsked`
  and the `guide_asked` reset are gone. Four entries used to point at one feature; skipping once meant
  never finding it again. One permanent entry is left — the Settings card, which lays the walkthrough
  straight over the real screens.
- **The guide icon in the chat toolbar**: `action_guide` is removed, so the menu is back to a permanent
  gear plus overflow.

### Copy

- Welcome page "eight steps" → nine; page 3 title "Import or export settings" → "Bring settings from
  your old phone" (export stays in Settings only).
- Two completion-page bullets that still pointed at the toolbar icon and the text table of contents
  now describe the Settings card.
- "Android read-aloud" unified to "system read-aloud" in four places.
- Two chat hints that assumed the character's gender now read "Type what you want it to read".
- `guide_title` / `guide_settings_desc` / `guide_start_tour` replace the old `guide_open_toc` set.

### Verification

- 139 unit tests, 0 failures (6 new `VoiceCatalogNamesTest` cases; 28 removed with the old guide).
- Both ABI release builds pass; signing key and certificate SHA-256 unchanged from 0.40.1.

## [0.40.1] - 2026-12-09

Setup page 3 keeps only importing; exporting moves back to Settings.

### Changed

- Page 3 no longer offers "Export to file" / "Copy to clipboard". The page is about restoring a
  configuration on a new phone; asking someone to export before they have made a single choice is
  just an extra branch that leads nowhere.
- Export itself is untouched: the "Import / export settings" card in Settings still has all four
  buttons (import from file, import from clipboard, export to file, copy to clipboard). The
  export-only `CreateDocument` launcher and the write path on page 3 were removed with it, so no
  dead code is left behind.

## [0.40.0] - 2026-12-09

First-time setup grows from seven pages to nine: page 3 imports settings from another phone,
page 7 covers acceleration, Chinese readings and auto-update; Settings gains an import/export card.
After a successful import, every remaining option is skipped and you land on the last page.

### Added

- **Import / export settings**: one small JSON file (`voicevox-settings.json`) carrying appearance
  (theme, dynamic colour), default voices (speak / sing / read-aloud), read-aloud parameters
  (mora, pause, lead, intonation and the five waveform switches), acceleration, Chinese readings,
  auto-update, plus the local API switch and port. **The local API token is never exported.**
- Both entry points work through **files** (system file picker: open / save-as) and the **clipboard**
  (copy a block of text / read it back).
- **Setup page 3, "Import"**: placed right after the terms and before every option, as requested.
  A successful import jumps straight to page 9 (Done), so appearance, voices, read-aloud and
  acceleration are all skipped. Not importing? Tap Next and continue as usual.
- **Setup page 7, "Acceleration and updates"**: synthesis acceleration (CPU / GPU), Chinese readings
  (ZH→JA) and automatic update checks — the three settings that used to live only in Settings.
  Switching acceleration rebuilds the engine on the spot, and the status line reports the backend
  actually in use (including the fallback reason).

### Changed

- Settings has a new "Import / export settings" card: import from file, import from clipboard,
  export to file, copy to clipboard, with results reported in the card.
- Page-count wording updated to nine pages (welcome "eight steps left", done "these nine pages",
  the reset description in Settings).

### Verified

- New `SettingsTransferTest` (9 cases): round-trip equality, unknown keys ignored, missing keys fall
  back to defaults, out-of-range values clamped, NaN intonation rejected, non-JSON / foreign files /
  newer-schema files refused, and no token in the exported text.
- 150 unit tests, 0 failures; both ABI release builds pass with the same signing key.

## [0.39.1] - 2026-12-09

Fixes the tour freezing the settings page on its second step.

### Fixed

- **Cause**: that step is about lending the voicebanks to a computer, and its target is the "local API server"
  switch far down the settings page. The overlay dims the page and swallows every gesture, so the user cannot
  scroll; the old bubble placement only tried "below the hole / above the hole", and with the target outside the
  viewport it produced a coordinate off the screen. The bubble — and the "next" button on it — became invisible
  and untappable while scrolling was blocked, which reads as a freeze.
- **The target scrolls itself into view**: each step hands the target to `requestRectangleOnScreen`, so the nearest
  scroll container (a NestedScrollView on the settings page) brings it into place with 96 dp of room above and
  below for the bubble. Steps whose target is already visible are left alone, so the page does not jump for no
  reason.
- **The bubble is always clamped inside the container**: placement still prefers below, then above, then the bottom
  edge, and is then forced into `0..containerHeight - bubbleHeight`. Whether the hole is off-screen or hidden under
  the app bar, the button stays on screen.

### Verification

- New `TourGeometry` plus 8 unit tests: hole in the lower half flips the bubble above; a hole far below the screen
  sticks to the bottom without overflowing; a hole above the screen clamps to zero; a zero-height container does not
  crash; and when scrolling is or is not needed.
- 139 unit tests, 0 failures; both ABI release packages build, same signing certificate.

## [0.39.0] - 2026-12-09

First-time setup gains a fifth page, "Read-aloud": voice, speed, pauses and pitch, adjusted and heard right there.

### Added

- **A fifth page for Android read-aloud**: the read-aloud voice dropdown, three sliders (mora length, pause between
  sentences, intonation strength) and a "preview a sentence" button, plus a card with the current system
  text-to-speech engine and a shortcut into system settings. A "more voice parameters" row at the bottom opens the
  full read-aloud settings page.
- The preview synthesizes one sentence with exactly the values on screen; if synthesis fails, the reason is shown on
  the page instead of a silent nothing.
- Tapping preview before a voice is chosen says so in the status line.

### Changed

- **The voices page lost its read-aloud card**: it now only asks who speaks and who sings. The read-aloud voice and
  the system-engine shortcut moved to the new page, which also makes that page short enough to see without scrolling.
- Setup is seven pages instead of six; the primary button now advances along `Oobe.steps` rather than hard-coded
  indices, so inserting a page only touches the page table.

### Implementation

- Sliders are written to `TtsPrefs` on release, sharing the same `synth_settings` file as the read-aloud settings
  page: tune it here and every other app hears the same values.
- The preview reuses one single-thread executor; the `MediaPlayer` is released when leaving the page and in
  `onDestroy`.
- The voice list shares the single engine request made on the voices page, so models are not loaded twice.

### Verification

- 131 unit tests, 0 failures (two new assertions: read-aloud sits right after voices, and the page count is seven).
- Both ABI release packages build and are signed with the same certificate as 0.38.x (CN=styisme).

## [0.38.2] - 2026-12-09

The language entry moves from the end of the welcome page text to the top bar of first-time setup.

### Fixed

- **0.38.1 put the language dropdown at the very bottom of page one**, and the welcome page is already taller than
  one screen: without scrolling down it is simply not there. It now lives in the top bar, on the same row as
  "page 3 / 6", present on every page.
- The top-bar button shows the current language and opens a four-item menu (follow system / Simplified Chinese /
  Japanese / English), sharing the wording and behaviour of the settings entry.

### Notes

- Switching language rebuilds the UI; `oobeStep` plus the Intent extra keep you on the current page instead of
  throwing you back to page one.
- Dark mode default is untouched (follow system).

## [0.38.1] - 2026-12-09

Interface language moves from the third setup page to the first (welcome) page; the third page keeps only light/dark
and dynamic colour.

### Changed

- **The language dropdown sits at the bottom of the welcome page**: language decides the wording of every page that
  follows, so earlier is better; the welcome page has nothing else to lose, so the rebuild that switching triggers
  costs nothing. The rebuild lands back on page one via `oobeStep` plus the Intent extra, and the dropdown shows
  the choice just made.
- **The third page is now "Appearance"**: only the light/dark choice and the dynamic colour switch, with the copy
  narrowed to match.

### Notes

- Dark mode **still defaults to following the system** (`AppearancePrefs.MODE_AUTO`); neither the default nor the
  storage key changed, so anyone who already chose a value keeps it across the upgrade.

## [0.38.0] - 2026-12-08

Language and appearance can be set on the very first run: first-time setup gains a third page for them,
and dark mode plus dynamic colour now have their own switches on the settings page.

### Added

- **Third setup page**: interface language (follow system / Simplified Chinese / Japanese / English), light or dark
  (follow system / light / dark) and a dynamic colour switch, each taking effect the moment it is chosen.
  Five pages became six; the old "Done" page is now the sixth.
- **New "Appearance and language" card in settings**: the language entry moved here from the voicebanks card, joined
  by the light/dark choice and the dynamic colour switch; on Android 11 and below the switch is greyed out with a
  note saying why.
- **Dark palette** (`values-night/colors.xml`): a second set of `md_` values. Themes, cards and drawables all
  reference those names, so the UI goes dark without touching a single layout.
- **System bars follow suit**: status and navigation bar colours now read `?attr/colorSurface`, with icon lightness
  driven by `@bool/light_system_bars`, so dark mode no longer leaves a light strip at the top and bottom.
- **Piano roll reads theme attributes**: reading `@color/md_*` directly only gets the bundled green baseline —
  dynamic colour overlays the theme at runtime and does not change resources, so the roll would have stayed green.

### Notes

- Defaults: dark mode **follows the system**, dynamic colour is **off**. Dynamic colour replaces the whole palette
  with one derived from the wallpaper, which is a noticeable departure from the bundled green; turn it on if you
  want that.
- Dynamic colour needs Android 12 (API 31) or above; flipping it rebuilds the UI once, since the theme overlay has
  to be applied again.
- Language and light/dark changes already rebuild the UI through AppCompat; during first-time setup the current
  page is remembered via `oobeStep` plus an Intent extra, so a rebuild keeps you on page three instead of sending
  you back to the welcome screen.

## [0.37.0] - 2026-12-08

In-app updates: settings can check GitHub and HiWear for a newer build, and the app checks once a day on launch
(switchable). When a new version appears, the user picks the download source — GitHub is the primary, recommended
button; HiWear is only the faster-in-China alternative.

### Added

- **Update check** (`UpdateService`): GitHub via `releases.atom` (the REST API is rate-limited per IP, the atom feed
  is not), HiWear via the public `getResourceDetail`; the two versions may drift, so the higher one wins and only
  download URLs for that same version are attached.
- **Two download sources**: GitHub URLs follow the fixed asset naming
  (`VoicevoxAndroid-<version>-<abi>-release.apk`); HiWear uses `version/<id>/download`. The dialog's primary button
  is "Download from GitHub (recommended)", the secondary is "Download from HiWear"; when only one exists, only that
  one is shown.
- **Download and install** (`UpdateFlow`): downloads to `Android/data/<package>/files/updates` with a percentage
  progress bar and a cancel button, then hands the APK to the system installer through `FileProvider`; if
  "install unknown apps" is not granted, the user is sent to the system setting first.
- **New settings card "App updates"**: current version, auto-check switch, a check-now button and a status line.
- **Silent check on launch**: `ChatActivity` checks at most once a day (`UiPrefs.lastUpdateCheck`); failures stay quiet.

### Notes

- Only the latest release is checked; there is no delta update — every APK is a full ~226 MB package.
- GitHub and HiWear serve the same signed APK; GitHub goes straight to the release source, HiWear is faster in
  mainland China but has limited server capacity.

## [0.36.0] - 2026-12-08

Chinese readings (ZH→JA phonemizer): Mandarin text is converted to katakana before it reaches a Japanese voicebank,
and all three paths — chat, singing and Android TTS — use it.

### Added

- **ZH→JA phonemizer** (`ZhJa.kt`): ports the syllable table from cn2kana 0.1.1 (418 Mandarin syllables → katakana)
  together with its punctuation map; character readings come from a bundled pypinyin 0.55.0 single-character table
  (26k characters) plus a trimmed phrase table (3.3k words containing polyphonic characters, e.g. 银行 `yin hang`),
  matched longest-word-first (up to four characters), and Chinese punctuation becomes Japanese punctuation.
- **One entry point for three paths** `ZhJa.engine(text)`: chat cards, the single-sentence page and Android TTS
  (`TtsService`) all run it before synthesis; song lyrics are converted in `SongScore.toEngineScore()`,
  and the lyric editor now accepts pure-Han lyrics (`ZhJa.singablePart`).
- **Language is decided per text**: any kana present means Japanese, so nothing is converted; only pure-Han text is.
  Japanese songs are unaffected.
- **New settings card** "Chinese readings (ZH→JA)": a switch stored in `UiPrefs.zhToJa`, on by default, effective immediately.

### Notes

- This is segment approximation, not Japanese kanji readings: short vowels only, `-n/-ng` both become `ン`,
  `e` goes to the `オ` column, and tones are ignored.
- Readings are "single-character default + polyphonic word override"; rare polyphones without context can still be wrong.
- Latin letters, digits and emoji pass through unchanged (same as cn2kana).

## [0.35.0] - 2026-12-08

First-run setup (OOBE): a fresh install opens onto five pages, the terms only unlock once scrolled to the end,
one page walks the user straight into the tour and returns to the last page afterwards, and settings keeps a
"run first-time setup again" entry.

### Added

- **Five pages** (`OobeActivity`): welcome, terms, default voices, the guide question, done. The order and the
  button labels live in `Oobe.kt` (pure data, unit tested); only one page view is attached at a time — not a
  ViewPager, because later pages depend on earlier answers and the button has to say what it will do.
- **Terms gate**: `canScrollVertically(1) == false` is what counts as the end; only then does "Agree and
  continue" light up. No percentage rule: the text grows with the system font size, and a ratio would let small
  screens through early. Disagreeing leaves quitting as the only option.
- **Default voices**: speaking (`UiPrefs.styleId`), singing (new `UiPrefs.singStyleId`) and Android read-aloud
  (`TtsPrefs.styleId`) are chosen separately on one page. The same page shows the current system TTS engine and
  offers the system settings entry — making this app the preferred engine can only be done there by the user.
- **Guide question**: choosing "walk me through it" goes straight into chat and runs the whole 18-step route;
  `GuideTour.oobeMode` returns to page 5 via `CLEAR_TOP` when it finishes, and "skip" also returns to page 5
  instead of stranding the user in settings. Declining records `guide_asked`; the home button reopens it later.
- **Done page**: names the three entry points (viewfinder icon on the home page, guide card in settings, run
  first-time setup again) and "Enter the app" lands on the home page.
- **Launch detour**: `ChatActivity` checks before `setContentView`, sends a not-yet-set-up install to
  `OobeActivity` with the last page index, so a phone call in the middle does not restart from welcome. It does
  not detour when setup is done, when the tour itself brought it here (`EXTRA_SEGMENT`), or when a file is being
  opened from outside (action is not MAIN).
- **Run again**: a new "first-time setup" card at the bottom of settings; after confirmation it clears
  `oobe_done` and `guide_asked` and opens page 1 at once. Language, acceleration, API port, downloaded voicebanks
  and existing projects are untouched.
- **Existing users are not bothered**: when `oobe_done` is absent, `UiPrefs.oobeDone` looks for `style_id` — an
  upgraded device has been in use already and should not be stopped by five pages of welcome copy; a fresh
  install has neither and goes through the flow.
- Singing uses `UiPrefs.singStyleId` for new tracks instead of "the first non-teacher character", which was
  effectively random on devices with several voicebanks.
- All copy in three languages, all pages Material 3 (`MaterialCardView` / ExposedDropdownMenu / TonalButton /
  RadioButton).

### Tests

- `OobeTest`, 6 cases: page order, every page titled, the terms gate, the page-4 button following the choice,
  index round-trip, out-of-range fallback.
- 111 unit tests pass in total.
## [0.34.1] - 2026-12-07

The settings segment is now explanation only: none of its four steps asks for a tap, the bubble button advances.

### Changed

- Every step on the settings page is a `SHOW`. The first (voicebanks) and third (read-aloud settings) were `TAP`,
  and tapping them leaves the page before the rest of the sentence is read. Every row here takes the user
  somewhere, so none of them is a good target for a trial tap.
- Copy now points instead of asks: "this row leads to ...", no more "tap here".
- A new test locks it in: the settings segment may not contain a TAP.

## [0.34.0] - 2026-12-07

The 0.33.x tour only ran on the chat and singing pages; other screens had no way in. This version strings the
tour into **one route** and folds the entry points down to the single button on the home page, while keeping
both the first-run prompt and the card in settings.

### Changed

- **One route through six feature screens**: chat, voicebanks, singing, one-line synthesis, system read-aloud,
  settings and the API, 18 steps. The last step of each segment reads "Next: ..." and carries the user over;
  the next page puts its own overlay on. The final segment returns to chat and clears the stack.
- **Entry points**: a permanent guide icon in the chat toolbar (no longer an overflow item); the first-run
  dialog stays and accepting it starts the whole route; the settings card stays and opens the written table of
  contents, from which any single chapter can run its own page tour.
- **The bubble is Material 3 now**: `MaterialCardView` with a text and a filled button, copy on
  `colorOnSurface` / `colorOnSurfaceVariant`, the highlight ring on the theme `colorPrimary`, scrim at 70% black.
  No fixed colours are needed for dark or light. The first-run prompt uses `MaterialAlertDialogBuilder`.
- **Skip stops the route**: the bubble's "skip the tour" no longer sends the user to the next page; it just
  drops the overlay and stays put.
- Every segment ends on an explanation-only step: opening a menu would push the overlay out, so it advances
  from the bubble button instead of a tap.

### Tests

`GuideTourTest` grows to 7 cases: the fixed six-segment order, steps and target activities present, target ids
non-zero, every segment ending on a SHOW step, the chat order, and a "next station" title for all but the last.
**104 tests** total, all passing.

## [0.33.1] - 2026-12-07

Coming from the written guide's "open this screen and start the tour", only the singing page actually started one:
the chat page never called `startIfRequested`, so nothing happened on arrival. `ChatActivity` now calls it after
`setContentView`. Copy and steps are unchanged.

## [0.33.0] - 2026-12-07

0.32.1 broke the guide into steps, but you still read cards inside the guide screen, knowing where to tap and
then having to find it yourself. This version **walks you through on the real screen**: a dark scrim covers
everything except one spot, and the step only advances when you actually tap it.

### Changed

- New overlay, `TourOverlayView`: dim, a cut-out, a pulsing ring and a bubble. The hole and the control share one
  coordinate system (both inside `android.R.id.content`), so the status bar, a notch or the keyboard cannot
  shift the framing.
- The tap inside the hole is **forwarded to the real control** as DOWN/UP, not `performClick()`, so the dropdown
  really opens and the button really animates. What the user sees is their own tap.
- Two step kinds: `TAP` requires hitting the lit area (taps elsewhere are swallowed to avoid accidents), `SHOW`
  has no target and continues from the bubble button.
- Four steps on the chat page (pick a voice, type a line, tap synthesize, top-right menu) and four on the singing
  page (pick a singer, add a track, tap the piano roll, export menu).
- The target is re-measured every 400 ms, so when the keyboard pushes the layout up the hole follows instead of
  staying where it was.
- The first-run "skip" still asks only once; the written guide stays as a cheat sheet, and each chapter's button
  now opens that screen and starts the tour there.

### Tests

New `GuideTourTest`, 6 cases (which pages have a tour, target ids non-zero, the chat order, the closing step must
be a SHOW step, copy resources present). **103 tests** total, all passing.

## [0.32.1] - 2026-12-07

The 0.32.0 guide was something to read. This version makes it something to follow: **each chapter is broken into
steps, the screen shows only the current one, one action plus one "you should see" line, and "Done, next step"
moves it along.**

### Changed

- Chapter bodies are now steps: 42 across nine chapters. Each step is a card that says what to tap right now and
  what should appear afterwards, so the user can tell whether it worked instead of tapping and hoping.
- Completed steps stay above as checked lines, so scrolling down does not lose the thread.
- The last step's button becomes "That is this chapter", followed by a wrap-up, a jump button and "Read this chapter again".
- The first-run prompt now speaks in the first person: "I will walk you through it one step at a time".
- Copy lives in the three-language `string-array`s; one item is split into action and hint by `§`, so a missing half
  affects only that step and never shifts the rest. Parsing and stepping live in `GuideSteps` (pure JVM).

### Tests

New `GuideStepsTest`, 9 cases (splitting, no separator, trailing separator, a separator inside the hint, clamping,
empty chapter, last step not wrapping, percentage). **97 tests** total, all passing.

## [0.32.0] - 2026-12-07

First-time users no longer have to guess the menus: **there is now a nine-chapter in-app guide**, running from
"make one sentence speak" to "lend the voicebanks to your computer". Read it straight through, or jump to any chapter.
The first launch asks once whether you want it; skip and it never asks again, while the guide itself stays
reachable from the menu and from Settings.

### Added

- **In-app guide** (`GuideActivity`): contents and chapter body share one screen. You land on the contents,
  tap any chapter, and "back/next" only walks the chapter sequence; the last one turns into "Done".
- **Nine chapters**: first sentence, cards and continuous play, voicebanks (bundled/downloaded/your own),
  single-sentence synth and the three sliders, singing and the piano roll, three project formats,
  system TTS, local API, settings and license. Ordered by "make a sound, add voices, lend them out".
- **A jump button at the end of each chapter**: finish the voicebank chapter and get "Open voicebank manager";
  finish singing and get "Open the singing screen". Finding the screen is the part people fail at, not reading.
- **First-launch prompt**: `ChatActivity` asks once, after the engine warm-up, "Want the guided tour?"
  Start goes straight into chapter 1; Skip records the flag.
- **Two permanent entry points**: "Guide" in the chat overflow menu (opens the contents) and a Guide card in Settings.
  Skipping the prompt never means losing the guide.

### Changed

- "Asked once" and "read it" are tracked separately (`UiPrefs.guideAsked`): the dialog appears once,
  the guide can always be reopened.
- Every index goes through `GuideCatalog.clamp`, so a stale index restored from `onSaveInstanceState`
  (or passed in from outside) cannot push the page out of range. `-1` means "contents" and is kept out of the sequence.
- All copy lives in the three-language `strings.xml` `guide_` keys (one `string-array` per chapter; an item
  starting with `# ` renders as a subheading). `GuideActivity` only lays out; no hard-coded Chinese.

### Tests

`GuideCatalogTest`, 8 cases (chapter count and uniqueness, first/last chapter, valid index, clamping,
endpoints of previous/next, stale indices never escaping), **88 tests** total, all passing.

## [0.31.0] - 2026-12-07

Your own voicebanks can come in now: **the voicebank screen has an "Import voicebank…" entry, and
tapping a `.vvm` in a file manager opens this app and starts importing it.**

### Added

- **Import a local `.vvm`**: pick a file with the system picker, it is copied into
  `filesDir/voicevox/models/`, validated, then hot-loaded into the running engine — no restart. The new
  characters show up immediately in the talk screen, the sing screen and the system TTS voice list.
- **System-wide file association**: the manifest registers a dedicated VIEW filter for `.vvm` (one typed
  and one untyped), so file managers, download notifications and "open with" from chat apps can hand the
  file over; the voicebank screen starts importing on arrival. Still a single launcher icon, and the
  project filters are untouched.
- **"My voicebanks" section**: `.vvm` files that are not in the official catalogue (imported here, or
  installed from the GitHub screen) get their own group with a count, can be deleted individually, and
  count toward the disk total.

### Changed

- Importing uses the same safety boundary as downloading: write `.part` first and rename (a killed
  process never leaves half a model behind), validate with CORE's `VoiceModelFile` before committing
  (a random zip or image is rejected right here instead of corrupting the character list on next start),
  and de-duplicate by model id.
- Names are normalised before they reach the disk: a provider's `DISPLAY_NAME` may carry a whole path,
  may have no extension, may contain illegal characters. Take the last segment, clean it, append `.vvm`
  (base capped at 64 characters, extension always kept).
- Names that collide with a bundled pack (`0.vvm` etc.) are refused: overwriting it would make the
  loaded model id clash with the bundled `s0.vvm`.
- The engine gained `isModelLoaded(UUID)` so importing the same voicebank under a different filename is
  caught with "already loaded, models cannot be hot-swapped" instead of a raw native exception.

### Tests

`VoicebankNamingTest` ×8 (plain name, uppercase extension, path/volume-prefixed DISPLAY_NAME, no
extension, empty-name fallback, illegal and control characters, long-name truncation, reserved names
case-insensitive). **80 tests** green.

## [0.30.1] - 2026-12-06

Repack of 0.30.0: no functional change, just the version number moved one step so this site gets a proper
release note (the previous upload went through the resource API, which created the version but never stored
the changelog). Upgrading from 0.30.0 changes nothing.

`versionCode` 39.

## [0.30.0] - 2026-12-06

Teach the system that this app opens these files: **tapping a `.vvproj` / `.ustx` / `.vvmproj` in a file
manager now lands on the right screen.**

### Added

- **System-wide file association (VIEW)**: a transparent router, `OpenWithActivity`, registered for
  `.vvproj` / `.vvmproj` / `.ustx` / `.ust`. File managers, download notifications and "open with" from chat
  apps now list VOICEVOX Mobile — still one icon in the launcher. Both `content://` and `file://` schemes, and
  two filters (with and without a MIME type: some providers report no type, and an intent whose type is null
  only matches a filter that declares no mimeType).
- **Routing reads the content, not the extension**: one `.vvproj` extension holds two kinds of project, so an
  extension can only guess "song" — and then people opening a talk project stare at an empty piano roll. The
  router reads the head of the file (16 MB cap) and asks `ProjectBinder.detect`: talk projects go to the talk
  screen, singing ones (`.ustx` / `.ust` / `.vvmproj` included) to the sing screen. Only when the content is
  unreadable (truncated, mangled) does it fall back to the extension — still the right page, which then reports
  the parse failure itself.
- **No skipping the warm-up**: the router only decides the type, it never parses the project. Parsing stays in
  the destination screen after the engine/singer list is ready (the same `EXTRA_IMPORT_URI` hand-off as 0.29.0),
  otherwise styleIds fall back to the default voice and singing tracks end up with no singer — silent exports.

### Changed

- `ProjectBinder` exposes its suffix table as `EXTENSIONS` / `isSupportedName()` / `guessByName()`, shared with
  the manifest's `pathPattern` so the two can't drift apart.
- No `ACTION_SEND` filter: a SEND intent has no data URI (it's in `EXTRA_STREAM`), so `pathPattern` has no
  scheme to work with and would match nothing — declaring it only puts this app in every share sheet. The
  router still handles SEND if something sends one explicitly.

### Tests

- `ProjectBinderTest` +2 (the extension allow-list matches the manifest filters; truncated content falls back to
  the extension), **72 tests** green.

## [0.29.0] - 2026-12-06

The three project formats are now wired together: **one entry recognises them all, a `.vvproj` says whether it
is talk or song, and a `.vvmproj` remembers the shells it handed out.**

### Added

- **A single "Open file… (auto-detect)" entry** for `.ustx` / `.ust` / `.vvproj` / `.vvmproj`. The decision is
  made on **content** (the extension is only a fallback), because extensions can be renamed and `.vvproj` puts
  two different projects behind one extension.
- **`.vvproj` now decides talk vs song by itself**: it counts the readable texts in `talk.audioItems` and the
  notes in `song.tracks`; whichever side has content wins, and when both do, the heavier side wins and the
  result says so ("both present: talk N / song M notes"). Open a talk project from the song screen and the URI
  is handed to the talk screen, and the other way round — no more guessing which menu to use.
- **`.vvmproj` binds its `.ustx` / `.vvproj`**: the project gains a `links` section that records which file each
  export went to (name + URI, with a long-lived write grant requested). The menu then offers "Sync to xxx.ustx"
  and writes straight back, instead of prompting for a path every time and leaving `song-20261206-xxxx.ustx`
  files all over. If the file was deleted or the grant is gone it says so and clears the binding instead of
  pretending it worked.

### Changed

- `.vvmproj` only gained one optional section, so **old projects still open** (no `links` means no binding);
  the draft shares the same serializer, so it carries the bindings too.
- The bytes written to `.ustx` / `.vvproj` are unchanged: bindings live only in `.vvmproj`, invisible to other
  editors and harmless to them.

### Tests

- New `ProjectBinderTest` with 11 cases (own format, USTX as YAML, talk/song detection, both sides present,
  empty project fallback, blank texts ignored, UST sections, unknown JSON, extension only as fallback, routing
  capability flags).
- `ProjectFileTest` gained 2 cases (link round trip, empty URI not persisted) — **70 cases** in total.

## [0.28.0] - 2026-12-06

The last missing piece: **vibrato and volume finally survive a save**.

### Added

- **`.vvmproj`, the app's own project format.** Until now there were only two exits, `.ustx` and `.vvproj`,
  and both belong to someone else, so they cannot hold what this app can edit: USTX's vibrato is OpenUtau's
  own semantics, VVPROJ has no volume curve at all, and neither has "per-point volume multiplier". So after
  tuning vibrato and dynamics for half an hour you export and get a flat, expressionless take — the only
  copy left was the auto-saved draft, which dies with the machine. A third format now owns that job, and
  **both old formats still read and write as before**, so interoperability loses nothing.
- The format is human-readable JSON you can commit and hand-edit (`format: "voicevox-mobile-project"`,
  `version: 1`): notes as objects (`position` / `duration` / `tone` / `lyric`, with `vibrato` written only
  when the note actually vibrates), curve points as `{"position":0,"semitone":-0.5}` /
  `{"position":0,"gain":1.35}`, and audio tracks as metadata only — file name, length, peaks, path,
  **never the audio itself**. Embedding it would turn a few hundred KB into tens of MB and still be
  undiffable.
- Two new menu items in the song screen ("Open project / Save project"), both for `.vvmproj`. After import
  the status line reports "N tracks, N notes, N with vibrato, N volume points", so you can see at a glance
  that the expression came along.
- Exporting `.ustx` / `.vvproj` now warns first when the project contains vibrato or volume curves:
  those two formats cannot store them, save a `.vvmproj` too if you want them kept.

### Changed

- **The draft and the project file share one serializer** (`ProjectFile`). The draft used to carry its own
  JSON logic, and 0.26 already paid for it: the draft stored vibrato, the export format did not, and the
  two field lists quietly drifted apart. Now one change applies to both, so they cannot diverge again.
- Reading is always "ignore unknown fields, default missing ones": an old build opens a new file without
  crashing, a new build reads an old file. If an audio cache has been cleared or the project comes from
  another machine, only that audio track is skipped (and counted) while the singing tracks still open;
  zero-length notes are dropped on read, because the engine refuses to sing them and keeping them only
  makes rendering crash.

### Tests

- New `ProjectFileTest` with 10 cases (round trip, byte-stable re-save, `vibrato` omitted when flat, legacy
  compact-array draft, unknown fields, zero-length notes, missing audio, foreign JSON rejected, volume
  clamping, empty project) — **57 cases** in total, all green.
- Unit tests need a real JSON implementation: the `org.json` in `android.jar` is mocked (`put`/`opt` throw
  "not mocked"), so `org/json` was added to the test classpath only (`app/testlibs/`, never in the APK).

## [0.27.0] - 2026-12-06

The whole export path was rewritten, and the real cause of "export crashes halfway" was finally found.

### Fixed

- **Exporting a sung WAV always crashed halfway (on a real phone too)**: this was never an out-of-memory accident,
  it was the chunker doing the wrong arithmetic. `SongScore.chunks()` budgeted frames by **summing note durations
  only**, ignoring every rest between notes. A song with an intro, an interlude or breath gaps therefore produced
  a chunk that holds few notes but spans several minutes of score; once the rests are filled in, that chunk asks
  for tens of thousands of frames, `frameSynthesis` is O(n²) in attention, the native layer can't get the buffer
  and calls abort — Java never sees an exception and no crash log gets written. Playback never crashed because
  it slices windows by **wall-clock time** (`SongProject.windows()`), where a window can never blow up.
- `chunks()` now budgets by the **real span of a chunk**, not by its notes: long rests are cut into pure-silence
  chunks, and `render()` writes 16-bit zeros for those without ever calling the engine. Silence chunks are aligned
  by **absolute time**, so per-chunk rounding no longer shortens the song (11 chunks used to lose 13 frames ≈ 0.14 s).

### Added

- **`+` hold notes, the OpenUtau way**: a note whose lyric is `+` (full-width `＋` works too) does not sing
  again; it only lengthens the previous note. UST/USTX files have always been written that way and OpenUtau
  draws them as a pale block with a `+`. This release wires it end to end:
  - data layer: `SongNote.isContinuation` plus `SongScore.effectiveNotes()`; chunking, window slicing, export
    and the engine score all read the merged notes, so "a note + its holds" is never split in two (splitting
    would re-articulate the syllable);
  - merge rules match OpenUtau: the hold's own pitch is ignored (it is not synthesized, so honouring it would
    only lie on screen), several `+` chain onto the same note, and a hold dragged a bit away cannot overrun the
    note (the end point is compared, not the durations added);
  - a `+` with nothing before it degrades to a singable `ー` instead of becoming a silent hole;
  - one merged note is capped at 30 seconds: `frameSynthesis` is O(n²) and a stray drag to several minutes
    makes the native layer abort;
  - editing: the "Hold (＋)" menu item turns the selected notes into holds (snapped to the previous note's end,
    pitch follows it, its own vibrato cleared); when the selection already holds, the same item reads
    "Cancel hold" and rewrites them to a singable `ー`;
  - typing `+` by hand works too, and UST/USTX import keeps existing `+` notes and snaps them into place.
- **MP3 export**: 24 kHz / stereo / 128 kbps. Android ships an MP3 decoder but no encoder (MediaCodec offers none),
  so the app bundles jump3r, a pure-Java port of LAME 3.98.4. No Xing/ID3 header is written; players estimate the
  duration from the CBR bitrate.
- **Streaming export**: one 512-frame window (≈5.5 s) at a time — render it, mix it, hand it to the encoder.
  No more writing each track to a whole-song temp WAV and reading it back to mix. Peak memory is one 4096-sample
  block and the only file left on disk is the final one.
- **A failed window no longer ruins the export**: a window that fails to synthesize is replaced with silence and
  counted; the result reports "N segments failed". Before, one failure threw away minutes of work.
- **Cancellable export**: a "Cancel export" menu item that deletes the partial file.
- **Export trace on disk** (`filesDir/diag/export.log`): one line per window with tick range, frames, note count,
  source count, elapsed time and heap use. When the native side aborts, the in-process log dies with the process;
  this file is what survives and tells which window died. "Share diagnostics" appends the last 80 lines.
- **Safe clamping for f0 and volume**: NaN/Inf or absurd multipliers (old drafts, hand-edited JSON) are clamped to
  40–2000 Hz / 0–4× instead of being handed to the native synthesizer.

### Changed

- The export window went from "whole track at once" to 512 frames per window, which is not the 2048-frame window
  used by playback, so cache keys are not shared: export re-synthesizes the song. In exchange the native peak drops
  from hundreds of MB to a few MB.
- `SongRenderer.renderProject()` (the old export path) is gone; `mixTo()` / `openSource()` and friends are the new API.
- New LGPL-2.1 component jump3r: `app/libs/jump3r-1.0.5.jar` is compiled in unmodified, with the full license text
  shipped in the APK (`assets/legal/licenses/JUMP3R-LGPL-2.1.txt`) and readable from the in-app license page.

## [0.26.0] - 2026-12-06

This release fills in the editing feel a phone needs, following OpenUtau Mobile's tool-bar approach.

### Added

- **Undo / redo**: two buttons in the tool bar; one gesture (drag, curve stroke, eraser swipe) is one step, up to 60.
- **Multi-select**: tap notes with the Select tool to add to the selection, or rubber-band with the Box tool. The status bar shows "N notes · M selected".
- **Copy / paste / delete selection / transpose**: in the menu. Paste lands at the playhead (or the left edge) and snaps to the grid.
- **Tool bar**: Select, Box, Note, Erase, Pitch, Dynamics — replacing the single "Tune" toggle. The Note tool adds notes on empty space; Erase deletes on swipe.
- **Snap grid**: 1/8 → 1/16 → 1/4 → off, remembered across launches; dragging, creating and resizing all snap to it.
- **Dynamics curve**: drawn like the pitch curve, vertically 0–2× (center = original volume), applied per frame to `FrameAudioQuery.volume`, so you can build crescendos, accents and tapered endings.
- **Vibrato**: set depth / rate / delay for the selected notes (or the whole track). It is summed into f0 per note — flat for the delay portion, released over the last 12%. Notes show a `~` badge.
- **Loop playback**: loops the selected notes' range (or the whole song), replaying already-rendered segments instead of re-synthesizing.
- **Double-tap a note** to open the editor; long-press still works.
- **Rendered waveform**: a thin waveform strip at the bottom of the piano roll shows rendered segments, so alignment problems are visible at a glance.

### Improved

- Curves are now sampled once per frame with a moving pointer instead of calling `sortedBy` every frame; a 20k-point pitch curve used to make playback crawl.
- Drafts now persist the dynamics curve and vibrato; older drafts default to no vibrato and 1.0 volume.
- The synthesis cache key includes vibrato and dynamics, so edits never reuse stale audio.

### Known

- Vibrato and dynamics are not written to `.ustx` / `.vvproj` yet (they live in the app and drafts); WAV export includes them.

## [0.25.2] - 2026-12-06

### Fixed

- **Chinese character names now follow Moegirlpedia**: the old table was home-made transliteration
  that disagreed with how the community actually names these characters. It is rewritten from the
  Moegirlpedia "VOICEVOX" entry and the per-character pages: `四国玫碳`, `春日部䌷`, `九州宇宙`,
  `模型娘饼子`, `NurseRobot TypeT`, `樱歌Miko`, `冥鸣Himari`, `小夜`, `猫使R` / `猫使B`,
  `春歌Nana`, `栗田栗子`, `IL碳`, `满别花丸`, `琴咏Nia`, `夜语帷`, `里石Yuka`, `安可萌`,
  `VV·Cobaco`, `玄武` (Kurono Takehiro), `东北切蒲英`, `东北伊达子` and more.
- **Characters that Moegirlpedia leaves untranslated keep their Japanese name** (`ちび式じい`,
  `ぞん子`, `中部つるぎ`, `暁記ミタマ`, `ユーレイちゃん`) instead of inventing a transliteration.
- English names, style names and the rest of the UI text are untouched.

## [0.25.1] - 2026-12-06

### Fixed

- **Launcher name is now consistently "VOICEVOX Mobile"**: `app_name` used to be `VOICEVOX mobile`
  (lower-case m), which did not match the store and repository spelling. All three locales now use
  `VOICEVOX Mobile`.
- README titles in all three languages changed from `VOICEVOX for Android` to `VOICEVOX Mobile`,
  with the version number brought up to date.

## [0.25.0] - 2026-12-06

### Added

- **Multiple syllables in one note (auto-split)**: the note editor now accepts lyrics like `か え る`.
  Saving splits the note into one note per syllable, dividing the original duration evenly and giving
  the remainder to the last one, so the total length is unchanged and later notes do not shift. A kana
  run typed without spaces (`かえる`) is split per mora as well, with small kana and the long-vowel
  mark (`きょ`, `っ`, `ー`) attached to the preceding syllable so nothing is cut in half.
- **Menu "Auto-split syllables"**: splits the selected note only, or sweeps the whole track when
  nothing is selected. Notes too short for one tick per syllable are skipped (zero-length notes are
  rejected by the engine); saving from the editor reports that instead.

## [0.24.0] - 2026-12-06

### Added

- **Play from the left edge of the piano roll**: pressing Play no longer always starts at tick 0 —
  it starts at whatever tick sits at the **current left edge** of the canvas (the right side of the
  keyboard). Fix one trailing note or re-listen to a chorus by scrolling there and hitting Play, with
  no need to re-synthesize the first half. If the start tick lands inside a note, it snaps back to that
  note's head, because window slicing only keeps notes fully inside a window and a mid-note cut would
  drop the syllable entirely. The playhead jumps to the start and the status line shows
  "Playing from 1:12.3".
- **Menu item "Play from the beginning"**: keeps whole-song playback on the same pipeline; the
  segment cache (`RenderCache`) is still keyed per window, so starting mid-song reuses windows that
  were already rendered.

## [0.23.0] - 2026-12-06

### Added

- **`.ust` import (legacy UTAU projects)**: new "Import .ust" entry in the song menu. UST has no position
  field, so positions accumulate from each block's `Length`; `Lyric=R` (some tools write `-`) rests advance
  the cursor without producing a note, so they turn into silence after import; `を → お / ゐ → い / ゑ → え`
  are normalised; encoding degrades automatically BOM → UTF-8 → Shift-JIS (older Japanese projects are
  usually Shift-JIS). `PBS/PBW/PBY` pitch bends are not converted, for the same reason as
  `tools/ust2ustx.py`.
- **Multi-select `.ust` merging**: pick several `.ust` files at once and they become several tracks named
  after the files — merging the ミク / 雨衣 / AI projects into one song now happens on the phone, no desktop
  conversion needed.
- **Piano roll follows playback**: when the playhead leaves the viewport the canvas scrolls along.
  Horizontally it page-flips (playhead lands at 25% from the left instead of nudging a few pixels every
  40 ms, which makes the whole song jitter); vertically it centres the current note's pitch, so a wide
  verse/chorus range no longer needs manual scrolling. New menu toggle "Follow playback: on/off",
  persisted in `ui_prefs`; after the user pans the canvas manually it stays out of the way for 2.5 s
  (same feel as `auto_follow` on the reading page).

### Tests

- New `UstFileTest`: position accumulation with rests, Shift-JIS, UTF-8 BOM, empty project.
- Verified on the three real UST files (ミク / 雨衣 / AI): 472 / 359 / 50 notes, 164 BPM, end ticks
  181049 / 181732 / 131125 — identical to a direct PyYAML read via `tools/ust2ustx.py`.

## [0.22.1] - 2026-12-06

### Fixed

- **Importing a genuine OpenUtau project always failed with `no note found in .ustx`**: `UstxFile.parse` only matched
  C# property names (`voiceParts` / `TrackName` / `trackNo` / `snapFirst`), while OpenUtau writes snake_case
  (`voice_parts` / `track_name` / `track_no` / `snap_first`). Section names never matched, so not a single part was built.
  Keys are now compared after stripping `_` / spaces and lower-casing (`normKey`), so both spellings parse.
- **Top-level list items under `tracks` / `voice_parts` were swallowed as top-level scalars**: the `xxx: value` branch now
  skips lines starting with `-`. Without this, even with correct section names no part or track was created, and every
  track name became "無名トラック".
- **Nested lists inside a note were mistaken for notes/parts/tracks**: `phoneme_expressions` entries such as
  `- {index: 0, abbr: mod, value: 0}` and `voice_color_names: - ""` are now skipped by indent; note detection tightened
  from "indent ≥ first note" to "indent equal", with separate list-item indents for parts and tracks.
- **Pitch points are matched by the `data:` indent** so only `- {x: …}` entries at or below it count.

### Fixed (export)

- **Exported .ustx opened as an empty project on desktop**: `UstxFile.build()` now writes the real OpenUtau keys
  (`ustx_version` / `track_name` / `voice_parts` / `track_no` / `snap_first`, pitch points get `shape: io`). The old
  writer emitted `ustxVersion` / `TrackName` / `voiceParts`, which OpenUtau ignores entirely — blank track names and
  no parts at all.

### Tests

- New fixture `samples/ustx/openutau-0.7.ustx` (generated by `tools/make-test-fixtures.py`) mirroring the USTX 0.7
  on-disk layout: snake_case keys, top-level list items, nested lists inside notes, and `- ""` under
  `voice_color_names`. It covers all three bugs above.
- New `UstxParseTest.openUtauDialect` (2 tracks, 7 + 2 notes, non-empty pitch edit, -6 dB / -30 pan, `skipped == 0`)
  and `buildUsesOpenUtauKeys` (export must use OpenUtau keys and parse back).
- Verified against a real project (3 tracks, 881 notes, 164 BPM): 472 / 359 / 50, identical to a direct PyYAML read;
  export → import keeps the note counts.

## [0.22.0] - 2026-12-06

### Added

- **Switchable synthesis acceleration (CPU / GPU)**: a new "Synthesis acceleration" card in Settings with a CPU / GPU
  radio group, persisted in `engine_prefs` (CPU by default). `VoicevoxEngine.switchAcceleration()` rebuilds the underlying
  `Synthesizer` in place (drop the old handle → build for the target mode → reload every loaded `.vvm` and refresh metas).
  The engine object identity is unchanged, so references held by activities and the TTS service pick up the new backend
  immediately, with no restart.
- **Automatic fallback when GPU is unavailable**: on Android, ONNX Runtime usually ships without CUDA / DirectML, so
  building a GPU session throws `GpuSupportException`. It is caught and the engine falls back to CPU; the error text goes
  into `gpuFallbackReason`, Settings honestly shows "Current backend: CPU (GPU unavailable: …)", and both the preference
  and the radio selection revert to CPU so the app does not retry a doomed session on every launch.
- **Sentence-level synthesis cache**: the three text→WAV entry points (`synthesizeWav` / `synthesizeEdited` /
  `synthesizeForTts`) consult a cache first and return bytes from disk without entering native code. New directory
  `filesDir/sentencecache`, 256 MB cap, reusing the LRU in `RenderCache` (trims to 80% when over). Keys cover the entry
  point, the actual backend, the style, every parameter and the text; edited synthesis includes the whole `VoiceEdit`
  (maps serialized in key order) and TTS includes all of `TtsPrefs.Conf`. Settings gained a "Synthesis cache" row showing
  the size plus a clear button (with the freed amount in a toast).

### Changed

- `VoicevoxEngine` now builds its object first and initialises afterwards instead of constructing the synthesizer in the
  constructor; the `synth` field can be null, and concurrent synthesis calls queue on the same lock while switching, so no
  half-initialised handle is ever observed.
- `switchAcceleration()` returns immediately when GPU is already known to be unsupported, instead of rebuilding a session
  that is bound to fail.

### Notes

- No Android device is available here, so whether a real GPU session can be created is unverified; the "fail → fall back"
  path is closed in code.

## [0.21.0] - 2026-12-06

### Release

- **First properly signed release**: a release keystore (RSA 4096 / SHA384withRSA / 10,000-day validity, alias `voicevox`) was
  generated and is kept outside the repository; the four secrets (`ANDROID_KEYSTORE_BASE64`, `VOICEVOX_STORE_PASSWORD`,
  `VOICEVOX_KEY_ALIAS`, `VOICEVOX_KEY_PASSWORD`) are configured. A `v*` tag now produces a **signed release**, no longer a
  prerelease. CI runs `apksigner verify --print-certs` after packaging: certificate SHA-256 `44:56:4a…d6:c9`, subject
  `CN=styisme`.
- **Upgrading from a test build needs an uninstall**: debug and release have different signatures, and Android refuses to
  overwrite a package with a differently signed one.

### Build

- `assembleRelease` no longer runs `lintVital` (`lint { checkReleaseBuilds = false }`). It needs to download `lint-gradle`,
  which breaks offline builds, and lint has never been part of this project's gates (see
  `docs/DEVELOPMENT-CONSTRAINTS.en.md`); turning it off keeps release builds reproducible offline.

## [0.20.2] - 2026-12-06

### Fixed

- **A `.ustx` with pitch data imported only its first note**: after a note's `pitch.data`, the parser treated every following
  note's `- position:` line as a pitch point and swallowed it, leaving one note with an ever-growing duration. The check only
  looked for a leading `-`, not the indentation; it now requires deeper indentation than the note line and clears the pitch
  state when a new note starts. It went unnoticed because no regression sample had pitch data.

### Repository

- **The repository is now public**: the code is MIT and the shipped voice/runtime terms are under `licenses/`. To make that
  safe, the four projects converted from **real songs** were moved out of `samples/ustx/` (local `.samples-private/`,
  gitignored) — they carry third-party melody and lyrics.
- They are replaced by generated scales/chords from `tools/make-test-fixtures.py` (scale, two parts, three tracks, pitch data),
  shipped under MIT. `UstxParseTest` now **fails** when a sample is missing instead of silently skipping — on CI those five
  cases had been testing nothing.

## [0.20.1] - 2026-12-06

### Fixed

- **The song project now autosaves a draft**: it only lived in memory, so one kill (low-memory reclaim, emulator
  backgrounding, native abort, activity recreation while the save dialog is up) wiped hours of work — exactly the
  "the app restarted halfway through saving" symptom, with only the demo melody left on return. Edits are now written to
  `filesDir/drafts/song.json` 1.5 s after they settle and immediately on pause; reopening the song page restores the draft and
  shows "Restored from autosave (time)". The draft has its own format instead of `.vvproj` because VVPROJ cannot hold audio
  tracks by design; a missing audio cache only drops that one track.
- **Checkpoints in export/save**: `save ustx/vvproj begin/end`, `wav copy begin/end`, and `heap=used/max` at export start.
  A process killed by the system leaves no stack trace, so these lines are the only evidence of where it stopped.
- **Diagnostics can be copied**: a new "Copy diagnostics" button. On an emulator nothing accepts `ACTION_SEND`, so sharing
  only produced "no app can perform this action"; a failed share now falls back to the clipboard.

## [0.20.0] - 2026-12-06

### Added

- **The Zunko-family voice-source terms now ship inside the APK** (`licenses/ZUNKO-VOICE-TERMS.txt`, source
  <https://zunko.jp/con_ongen_kiyaku.html>, retrieved 2026-12-06): VOICEVOX's `voicevox_vvm_TERMS.txt` only says "see zunko.jp
  for details" in each character section. That page is what actually defines how the credit must read, which uses are
  forbidden, and the price of credit-free commercial use. This app is fully offline, so a link is not terms — the body text is
  packaged and the "Licences and credits" page gained a section showing it in full. Chinese and English reference translations
  live in the repo (unofficial; the Japanese text governs).
- `tools/check-legal.sh` now requires `assets/licenses/ZUNKO-VOICE-TERMS.txt` in the APK; `tools/check-docs.sh` checks its
  translations, source URL and common-terms body.

## [0.19.1] - 2026-12-06

### Docs and process

- **Adopted [AI development guidelines](docs/AI-DEVELOPMENT-GUIDELINES.en.md) v1.0.0** (CC BY 4.0, credit styisme):
  the spec and the constraints template live under `docs/` unchanged except for the language switcher and internal links.
  New [AI disclosure](AI_DISCLOSURE.en.md) and [development constraints](docs/DEVELOPMENT-CONSTRAINTS.en.md) (stating which
  conclusions are only "it compiles"), a PR template with the three required checks (AI involvement declared / target
  platform built / security-sensitive code reviewed), and `tools/check-docs.sh` now verifies the spec version, upstream
  link, disclosure date and PR template. All three new documents exist in Chinese, English and Japanese.

### Fixed

- **Investigating and hardening the singing WAV export crash**:
  - chunk frame budget 4096 → 2048 (native peak ~140 MB → ~35 MB), so multi-track export no longer fails easily on
    low-memory devices;
  - every chunk is synthesised inside try/catch and the error now names the chunk index, tick range, note count and frame
    count instead of a bare `Failed: ?`;
  - playback is stopped before exporting, so MediaPlayer and the render thread no longer compete for the engine;
  - mixing now packs a whole block and writes it once (previously 4 `RandomAccessFile.write` calls per sample — over 30
    million syscalls for a three-minute song, which made export look like a hang).
- **Crash logs are now persisted**: `VoicevoxApp` installs an `UncaughtExceptionHandler` that writes the log snapshot and
  full stack trace to `filesDir/diag/last-crash.txt`; the settings page gained "Share diagnostics", which sends the crash
  log, the current session log and device details in one go.

## [0.19.0] - 2026-12-06

### Added

- **In-app "Licenses & credits" page** (`LicenseActivity`, entry in settings): renders MIT, `LICENSE-SCOPE.md`,
  `THIRD-PARTY-NOTICES.md`, both VOICEVOX terms of use and the Open JTalk `COPYING` verbatim, plus a "Copy credit line"
  button (`VOICEVOX:character` template, ready to paste into a video description).
  The legal texts are copied from the repository root into `assets/legal/` at build time by `copyLegalDocs` — one source, no
  drift.
- **Docs**: every document now also ships English and Japanese versions with switcher lines; `LICENSE` gained Chinese and
  Japanese reference translations; each of the four third-party term files in `licenses/` gained reference translations
  (all 44 characters of the voice model terms); added `tools/check-docs.sh` for the trilingual check.

### Changed

- `tools/check-legal.sh` gained three checks for `assets/legal/*`: if the paths the license page reads are not in the package,
  publishing is refused.
- `versionCode` 21. A `v*` tag makes CI create a Release (a debug prerelease when no signing secrets are configured).

## [0.18.1] - 2026-12-06

### Fixed

- **Exported WAV lost the intro silence and rests between chunks**: `SongScore.chunks()` used "the first note of this chunk" as
  the chunk start, shifted notes to 0 and wrote chunks back to back, so the intro and long rests vanished at the data level.
  Now chunk 0 starts at tick 0 and every later chunk starts at the previous chunk's end, with the silence filled in as rests by
  `toEngineScore()`.
- **Segment length in render-while-playing**: `renderSegments` used to take each segment's length from "the longest of all
  sources", so a short singing track shortened the segment and later segments ran early; it is now fixed to
  window frames × 256.

### Tests

- New `ChunkTimelineTest` (4 cases): chunk start, chunk contiguity, last chunk end, silence inside a window.

## [0.18.0] - 2026-12-06

### Added

- **Chunk-level render cache** (`RenderCache`): keyed by SHA-256 of "speed + tpq + singer + teacher + the chunk's notes + the
  chunk's tuning curve", storing the complete WAV; directory `filesDir/rendercache/`, 512 MB cap, LRU eviction; shared by
  preview and export; the menu can clear it and the status bar shows the hit count.
- **Official VOICEVOX ENGINE HTTP API** (`EngineApi`): `/version`, `/speakers`, `/speaker_info`, `/engine_manifest`,
  `/supported_devices`, `/models`, `/setting`, `/audio_query`, `/accent_phrases`, `/validate_kana`, `/synthesis`,
  `/multi_synthesis`, `/cancellable_synthesis`, `/connect_waves`, `/sing_frame_audio_query`, `/frame_synthesis`,
  `/sing_frame_f0`, `/sing_frame_volume`, `/initialize_speaker`, `/is_initialized_speaker`. Coexists with UtauTTS `/v1/*`;
  official endpoints do not check the token.
- Piano-roll vertical zoom: default row height 34dp → 22dp, pitch range 24..108 → 0..127, continuous scrolling, pinch,
  `zoomVertical()`, `fitNotesVertically()`, three menu entries.
- Settings page documents the official API; `MAX_BODY` 1 MB → 8 MB.

### Changed

- `LocalApiServer.dispatch()` now receives the query string (official endpoints read `text` / `speaker` from it).

## [0.17.1] - 2026-12-05

### Fixed

- **`.ustx` import always failed**: in `when (key) { "notes:" -> ... }` the `key` had already been split at the colon, so
  `inNotes` never became true; every `-` line under `voiceParts` was treated as a new part. Now parts and notes are
  distinguished by indentation, and `pitch.data` is read as well.
- `fillSingers()` runs after import and `playSong()` gained a "no singer assigned" fallback, avoiding a completely silent song.

### Docs

- New `THIRD-PARTY-NOTICES.md`: attribution for voicevox_core, voicevox_onnxruntime, open_jtalk and the voice model terms.

## [0.17.0] - 2026-12-05

### Added

- **Render while playing**: `SongProject.windows(maxFrames)` cuts windows at all-track silence points,
  `SongRenderer.renderSegments()` renders and mixes window by window, and playback starts as soon as window 0 is written — first
  sound latency drops from "the whole song" to "one window".
- `renderToken` increments implement stop/cancel.

## [0.16.0] - 2026-12-04

### Added

- **Multi-track projects**: `SongProject` / `SongTrack`, with per-track singer, gain, pan, mute/solo.
- Audio tracks: import any audio, normalized to 24 kHz mono PCM by `AudioImporter`.
- Mixdown export as 24 kHz stereo WAV.

## [0.15.0] - 2026-12-04

### Added

- Automatic chunking for long songs (frame budget 4096, cuts only at note boundaries).
- Tuning pencil: draw semitone offsets on the piano roll in 1/16-beat steps, with interpolated points across chunks.

## [0.14.0] - 2026-12-03

### Added

- **Singing**: piano-roll editor, `createSingFrameAudioQuery` + `frameSynthesis` chain.
- Import/export `.ustx` and `.vvproj`; teacher/singer selection.

## [0.13.0] - 2026-12-02

### Added

- Download and install voicebanks from the official `voicevox_vvm` GitHub releases (`GithubVoicebankActivity`).

## [0.12.0] - 2026-12-01

### Added

- Per-syllable (mora) editing: pitch, length, consonant length.
- Batch editing: uniform adjustments across a sentence.

## [0.11.0] - 2026-11-30

### Added

- Green theme (Material 3 dynamic color base).
- Full system read-aloud parameters: rate, pitch, intonation, volume, leading/trailing pauses.

## [0.10.0] - 2026-11-29

### Changed

- Single-sentence synthesis and settings split into two pages.

## [0.9.0] - 2026-11-28

### Added

- `auto_follow`: automatic scrolling to the currently read card.

## [0.8.0] - 2026-11-27

### Added

- On-demand download of all voicebanks (27 `.vvm`, 53 characters, 138 styles).
- Character names localized to the system language.

## [0.7.0] - 2026-11-26

### Added

- Card conversation page completed: long-press menu (move up/down/delete), play from this sentence.

## [0.6.0] - 2026-11-25

### Added

- Card + avatar + ⋮ conversation page skeleton (aligned with UtauTTS interaction).

## [0.5.0] - 2026-11-24

### Added

- **This app as a server**: `LocalApiServer` exposes `/v1/health|info|voicebanks|synthesize` on `127.0.0.1:8765` for UtauTTS to
  register under "Settings → External voicebank engine".

## [0.3.0] - 2026-11-22

### Added

- Multilingual UI: English / Simplified Chinese / Japanese.

## [0.2.0] - 2026-11-21

### Added

- Registered as a system TTS engine (`TtsService`), callable by any app.

## [0.1.0] - 2026-11-20

### Added

- First runnable version: official AAR `voicevoxcore-android:0.17.1` + `voicevox_onnxruntime 1.17.3`, bundled `0.vvm`, offline
  Japanese speech synthesis.

[0.19.1]: https://github.com/styisme/VoicevoxAndroid/compare/v0.19.0...v0.19.1
[0.19.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.18.1...v0.19.0
[0.18.1]: https://github.com/styisme/VoicevoxAndroid/compare/v0.18.0...v0.18.1
[0.18.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.17.1...v0.18.0
[0.17.1]: https://github.com/styisme/VoicevoxAndroid/compare/v0.17.0...v0.17.1
[0.17.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.16.0...v0.17.0
[0.16.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.15.0...v0.16.0
[0.15.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.14.0...v0.15.0
[0.14.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.13.0...v0.14.0
[0.13.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.12.0...v0.13.0
[0.12.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.11.0...v0.12.0
[0.11.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.10.0...v0.11.0
[0.10.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.9.0...v0.10.0
[0.9.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.8.0...v0.9.0
[0.8.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.7.0...v0.8.0
[0.7.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.6.0...v0.7.0
[0.6.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.5.0...v0.6.0
[0.5.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.3.0...v0.5.0
[0.3.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.2.0...v0.3.0
[0.2.0]: https://github.com/styisme/VoicevoxAndroid/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/styisme/VoicevoxAndroid/releases/tag/v0.1.0
