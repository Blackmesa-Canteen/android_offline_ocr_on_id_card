# Offline Chinese ID Card OCR for Android

English | [简体中文](README.zh-CN.md)

[![CI](https://img.shields.io/github/actions/workflow/status/Blackmesa-Canteen/android_offline_ocr_on_id_card/ci.yml?branch=main&label=CI)](https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card/actions/workflows/ci.yml)
[![CodeQL](https://img.shields.io/github/actions/workflow/status/Blackmesa-Canteen/android_offline_ocr_on_id_card/codeql.yml?branch=main&label=CodeQL)](https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card/actions/workflows/codeql.yml)
[![OpenSSF Scorecard](https://api.scorecard.dev/projects/github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card/badge)](https://scorecard.dev/viewer/?uri=github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card)
[![Licence: MIT](https://img.shields.io/badge/licence-MIT-blue)](LICENSE)
[![Kotlin 2.4](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)](gradle/libs.versions.toml)
[![Android 8.0+ (API 26)](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white)](https://developer.android.com/about/versions/oreo)
[![ONNX Runtime](https://img.shields.io/badge/ONNX%20Runtime-on--device-005CED?logo=onnx&logoColor=white)](https://onnxruntime.ai/)

安卓离线中国身份证识别：传统功夫机器视觉 + 轻量 OCR 模型，拒绝云端大模型，离线处理。


Classical computer vision + small OCR models, no cloud LLM, fully offline. Point the camera at a
Chinese resident ID card to read the name, sex, ethnicity, date of birth, address and ID number
on the front, and the issuing authority and validity period on the back. A PoC.

<p align="center"><img src="docs/images/scan-live-results.jpg" width="320" alt="Scanning the fictional demo card: fields appear live, the ID number is masked and flagged as a checksum mismatch"></p>

- **No LLM, no network.** OpenCV for the image steps, two PP-OCRv5 models for text detection and
  recognition, hand-written rules for the fields; the app has no `INTERNET` permission.
  [How it works](docs/architecture.md#techniques-used-no-llm)
- **Privacy.** Camera frames and results stay in memory, never in storage or logs.
- **Verifiable.** Models pinned by revision and SHA-256; releases come with checksums, an SBOM and
  a build provenance attestation.

> **Upgrading from 0.x?** The old app saved camera frames to shared storage and has been
> withdrawn: see [SECURITY.md](SECURITY.md#legacy-versions-0x).

## Install

Android 8.0+, `arm64-v8a`. Download the APK from
[Releases](https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card/releases) and
[verify it](docs/verifying-releases.md).

## Build

JDK 21 and the Android SDK. The first build downloads the OCR models and checks their SHA-256.

```sh
git clone https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card.git
cd android_offline_ocr_on_id_card
./gradlew check assembleDebug    # what CI runs, apart from the SBOM step
```

Details: [docs/development.md](docs/development.md).

## Use as a library

The three library modules are published on [JitPack](https://jitpack.io/#Blackmesa-Canteen/android_offline_ocr_on_id_card)
from each release tag starting with the first release after 1.0.0. Add the repository in
`settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}
```

Then pick one module (each brings the modules it builds on: `idcard-ppocr` includes
`idcard-scanner` and `idcard-core`; replace `<tag>` with a release tag such as `v1.1.1`):

```kotlin
implementation("com.github.Blackmesa-Canteen.android_offline_ocr_on_id_card:idcard-ppocr:<tag>")
```

| Artifact | What you get |
| -------- | ------------ |
| `idcard-core` | The rules only: ID number checksum, front and back parsers, multi-frame voting. Plain Kotlin/JVM, no Android. |
| `idcard-scanner` | Android: the ports (`OcrEngine`, `CardRectifier`, ...) and the `IdCardScanner` use case; bring your own OCR engine. |
| `idcard-ppocr` | Android: the offline engine (PP-OCRv5 on ONNX Runtime, OpenCV rectifier and quality gate), models included (AAR about 19 MB; ONNX Runtime and OpenCV come as dependencies), `arm64-v8a` only. |

The Android modules need minSdk 26 and compileSdk 34 or later. API and contracts:
[docs/architecture.md](docs/architecture.md#modules-and-packages).

## Privacy

Camera permission only; no network, analytics or crash reporting; backup off. `FLAG_SECURE` on
every screen, the ID number masked until you tap it (the optional "Debug info" overlay shows the
raw OCR text, full number included), and the result cleared when you leave the app.
See [SECURITY.md](SECURITY.md).

## Intended use

A technical PoC, not an identity verification product. If you use it on other people's documents,
follow your local law.

## AI-assisted

Code and docs were written with Claude under the maintainer's direction and review. This is about
how the code was written; the app itself runs no LLM.

## Contributing and licence

See [CONTRIBUTING.md](CONTRIBUTING.md), and [AGENTS.md](AGENTS.md) for AI agents. Never attach an
ID card image or number to an issue or PR.

[MIT](LICENSE) · [Third-party notices](docs/third-party-notices.md) · [Changelog](CHANGELOG.md)
