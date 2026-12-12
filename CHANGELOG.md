# Changelog

All notable changes to this project are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Changed

- Gradle plugin resolution falls back to the Gradle Plugin Portal when Maven Central does not
  serve a plugin marker, after two such transient failures in CI and in the release workflow.
- Dependabot commit messages start with `build(deps):`, a Conventional Commits type the project
  allows, instead of `deps:`.

### Fixed

- Documentation (English and Chinese) brought in line with the code: the "One frame, step by
  step" diagram renders again, and the architecture diagrams and text cover the back side, the
  motion gate, `SideComplete` and `FallbackCardRectifier`. The README now says that the optional
  "Debug info" overlay shows the raw OCR text, full ID number included. Stale *(planned)* markers,
  repository and Dependabot descriptions, and translation gaps are fixed.
- `tools/eval` uses a fictional ID number (region code 99xxxx) in its self-test.

## [1.1.1] - 2026-12-11

### Fixed

- The release workflow's SBOM step failed dependency verification because `opencv-4.14.0.pom`
  was not pinned, so v1.1.0 has no GitHub release (its JitPack libraries are fine). CI now builds
  the SBOM on every pull request.

## [1.1.0] - 2026-12-11

### Changed (breaking for library users)

- The public value types of the three libraries (`IdCardFront`, `IdCardBack`, `TextLine`,
  `ScanProgress.*`, `OcrStageTimings` and the others) are regular classes instead of data classes,
  so that a property can be added later without breaking binary compatibility. `equals`,
  `hashCode` and the masked `toString` stay; `copy` and `componentN` (destructuring) are gone.
- `ValidityPeriod` and `ValidityEnd.OnDate` no longer print their dates in `toString`.
- No longer public: `Gender.fromPrinted` and the default-value constants of `PpOcrEngine`,
  `OpenCvCardRectifier` and `OpenCvQualityGate` (the defaults themselves are unchanged and
  documented on the constructor parameters).

### Added

- `idcard-core`, `idcard-scanner` and `idcard-ppocr` are published on JitPack as
  `com.github.Blackmesa-Canteen.android_offline_ocr_on_id_card:<module>:<tag>`, with sources;
  `idcard-ppocr` ships the models, R8 rules and the removal of ONNX Runtime's telemetry.
- Layout filter: when the rectifier found the card (`RectifiedCard.corners` set), `IdCardScanner`
  drops OCR lines whose box centre lies outside the field areas of the side shown (photo, emblem,
  background pattern) before parsing; `CardLayout` in `idcard-core`. A frame passed on unrectified
  is parsed whole. No change on the evaluation's synthetic variants of the demo card
  ([docs/architecture.md](docs/architecture.md#card-layout)).
- `tools/eval`: front ends B_layout (the layout filter) and D (CLAHE), and `layout.py`, which
  measures the field areas on the demo card. CLAHE did not clearly help dark frames and hurt the
  others, so the app does not use it.

### Security

- Gradle dependency verification: the build fails unless the ONNX Runtime, OpenCV and JavaCPP
  artifacts match their pinned SHA-256 values ([docs/dependency-verification.md](docs/dependency-verification.md)).

## [1.0.0] - 2026-12-11

The 1.0 rewrite. It shares no code with 0.x. Design:
[docs/architecture.md](docs/architecture.md).

### Changed

- **Breaking:** rewritten in Kotlin with Jetpack Compose and CameraX. The package name is now
  `io.github.blackmesacanteen.idcardocr`, so 1.0 installs as a new app; uninstall 0.x.
- OCR engine: Paddle-Lite (no longer maintained) is replaced by ONNX Runtime with PaddleOCR's
  PP-OCRv5 mobile detection and recognition models.
- Image processing uses the official OpenCV 4.14.0 Java API from Maven Central. The app has no
  C++ code of its own and needs no NDK.
- Only `arm64-v8a` is built; minSdk is 26 (Android 8.0).
- The OCR models are no longer committed. A Gradle task downloads them from revision-pinned
  Hugging Face URLs and fails the build on a SHA-256 mismatch.

### Security

- ONNX Runtime's telemetry content provider and its network permissions are removed, its
  telemetry events are disabled, and the build fails if the merged manifest gains a permission
  or a background component that is not on an allow-list.
- Camera frames are no longer written to `DCIM/result.jpg`, and recognised text is no longer
  logged. Frames, text and results stay in memory, in every build type.
- No `INTERNET` permission, no storage permission, Android backup off, `FLAG_SECURE` on every
  screen, ID number masked by default, result cleared when the app goes to the background.

### Added

- The card is found and straightened with OpenCV (outline, perspective warp to 856 × 540);
  when no outline is found, the frame cropped to the guide is read as it is. A quality gate
  rejects dark, blurred or glare-covered frames. The camera is analysed at 1280 × 720.
- An "Open-source licences" screen, reachable from the scan screen.
- The scan screen shows the fields as they are read: ✓ when confirmed, … while still reading, the
  ID number masked, and what is wrong with an invalid one (checksum mismatch, invalid date).
- A scan stops after 15 s from the first read frame and shows "Scan incomplete" with what was
  read and why it did not complete.
- Frames taken while the phone moves (gyroscope, no permission) are skipped with "Hold the phone
  and the card still". The camera uses a fixed 30 fps exposure range, optical stabilisation where
  available, and focuses and meters on the card guide (again every 5 s and on a tap).
- "Debug info" on the scan screen (off by default): the raw OCR lines of the last frame, stage
  timings, line counts and the motion state, on screen only. Its on/off state is the only thing
  the app stores.
- The back of the card: 签发机关 and 有效期限 (dates or 长期), with warnings for an expired card,
  a period other than 5, 10 or 20 years and an implausible issue date. The app reads both sides
  in either order and asks to turn the card over in between; the result screen has a section per
  side.
- An instrumented benchmark and end-to-end tests on both sides of the fictional demo card
  (`testdata/demo-card`), the single ID card allowed in the repository.
- CI (unit tests, Android lint, debug build), CodeQL, dependency review, OpenSSF Scorecard and
  Dependabot with auto-merge of patch and minor updates.
- A manual release workflow: signed APK with a checked certificate, `SHA256SUMS.txt`, a CycloneDX
  SBOM and a GitHub build provenance attestation, published as a draft release.
- `SECURITY.md`, `CONTRIBUTING.md`, `CODE_OF_CONDUCT.md`, `AGENTS.md`, issue and pull request
  templates, and `docs/` (architecture, development, third-party notices, verifying releases).

### Fixed

- Recognition no longer copies the whole model output (about 15 million floats per batch) a
  second time before decoding.

### Removed

- Paddle-Lite, the native C++ pipeline, the CMake build and the checked-in build outputs.

## [0.2.0-alpha] - 2022-07-06 [YANKED]

Withdrawn on 2026-12-11. This Paddle-Lite demo wrote every processed camera frame to
`DCIM/result.jpg` on shared storage and logged the recognised text to logcat. If you installed
it, uninstall it and delete `DCIM/result.jpg`. A sample ID card image was also removed from the
git history. Details: [SECURITY.md](SECURITY.md#legacy-versions-0x).

[Unreleased]: https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card/compare/v1.1.1...HEAD
[1.1.1]: https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card/compare/v1.1.0...v1.1.1
[1.1.0]: https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card/compare/v1.0.0...v1.1.0
[1.0.0]: https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card/compare/v0.2.0-alpha...v1.0.0
[0.2.0-alpha]: https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card/releases/tag/v0.2.0-alpha
