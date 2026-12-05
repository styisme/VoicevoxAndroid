[简体中文](DEVELOPMENT-CONSTRAINTS.md) · **English** · [日本語](DEVELOPMENT-CONSTRAINTS.ja.md)

> Constraint template adopted from [styisme/ai-development-guidelines](https://github.com/styisme/ai-development-guidelines)
> **v1.0.0** (CC BY 4.0). **The structure is unchanged**; the checkboxes and the module list are filled in for this
> repository.

---

# Development constraints and honest disclosure

This page states the actual conditions VoicevoxAndroid is built under, and where responsibility sits. It is not a disclaimer:
it exists so a contributor can see at a glance **which conclusions were verified and which merely compiled**.

## 1. Environment (ticked as it actually is)

- [x] Local JDK 17 and Android SDK 34; builds offline (`./gradlew --offline`)
- [x] Local diff tooling; changes can be reviewed line by line
- [x] Unit tests run locally (currently 10: 4 chunk-timeline, 5 `.ustx` parsing, 1 engine precondition)
- [ ] Android Lint (not wired up; CI does not run it either)
- [ ] Standard PR flow (single-maintainer repo, pushes straight to `main`)
- [ ] Cloud-CI-only builds (local builds work; CI is the second gate)
- [ ] Mobile-only / watch-only development
- [x] **Direct pushes to `main` (no PR, no second reviewer)**

> An unticked item means **this repository cannot do it or does not do it** — not that it was forgotten.

## 2. What is actually in place

### Disclosure

- [x] [`AI_DISCLOSURE.en.md`](../AI_DISCLOSURE.en.md) states the scope and rough proportion of AI involvement
- [x] `README` and `CONTRIBUTING` link this page and the spec
- [x] Commit messages tagged `[ai-assisted]` (since 0.19.1)

### High-risk capabilities

- [x] The local HTTP API is **off by default**; it only listens after the user enables it and sets a token
- [x] Loopback only (`127.0.0.1` is hard-coded), never exposed to the LAN
- [ ] A dedicated security section (no `SECURITY.md` yet; material is spread across the README and `docs/API.md`)
- [x] Enabling it requires explicit action (switch plus port/token entry)

### Gates

- [x] **Nothing is released unless CI compiles** (`.github/workflows/android.yml`: unit tests, trilingual docs check,
      legal self-check, two ABIs, `zipalign -c`)
- [x] Releases carry a version and a tag (`versionCode`/`versionName` plus a `v*` tag that creates a GitHub Release)
- [x] `CHANGELOG.md` records every change (Chinese / English / Japanese)

### Testing

- [ ] **Physical device** (none available)
- [ ] **Emulator** (the build machine has no KVM)
- [x] **Untested parts are labelled as such** (below)

## 3. Honest statement

> **This code has never run on a physical Android device.** CI compiling means the syntax, dependencies, packaging and legal
> self-check are correct — it does **not** mean the features work. Evaluate the risk yourself before relying on it.

Specifically, these are unverified on hardware:

- `MediaPlayer` render-while-playing and `MediaCodec` decoding of imported audio: compile-time only;
- `TtsService` being called from third-party apps: unverified;
- Export through the Storage Access Framework, writing large files: unverified;
- Gestures (piano-roll zoom, long-press drag): unverified;
- **An intermittent crash when exporting the singing WAV is not yet diagnosed**: 0.19.1 persists a crash log and adds
  "Share diagnostics" so we can get a real stack trace.

One more note: the local API port and token fields are always visible, but the server itself does not start by default.

## 4. Sensitive modules

| Module | Status |
|---|---|
| `VoicevoxEngine` (JNI boundary, `@Synchronized` serialisation) | CI compile only — native cannot run here |
| `EngineApi` / `EngineApiService` (local HTTP protocol parsing) | CI compile only; never driven by a real client |
| `SongRenderer` / export writing (paths, WAV header, chunk stitching) | CI + unit tests; **export crash undiagnosed** |
| `TtsService` (system read-aloud entry point) | unverified |
| `.github/workflows/android.yml` (release script, signing) | executed in CI; `apksigner verify` confirms the release cert |
| `copyLegalDocs` / `LicenseActivity` (terms shipped in the APK) | checked item by item in CI |

> "Compile only" or "unverified" does **not** mean "must not ship", but do assess the risk.

## 5. We admit this is imperfect

Formal PR flow, line-by-line review, local static analysis — a single-maintainer, no-hardware repository may **lack all of
them**.

We carry the substance through **disclosure + the gates we can build + off-by-default**, instead of pretending to satisfy
every procedural requirement.

That is a choice made under constraint, not a rejection of the standard.
