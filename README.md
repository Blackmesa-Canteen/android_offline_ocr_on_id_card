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

> **Status:** 1.0 rewrite in progress, not released yet. The old 0.x app saved camera frames to
> shared storage and has been withdrawn: see [SECURITY.md](SECURITY.md#legacy-versions-0x).

## Install

Android 8.0+, `arm64-v8a`. Once 1.0 is out, download the APK from
[Releases](https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card/releases) and
[verify it](docs/verifying-releases.md).

## Build

JDK 21 and the Android SDK. The first build downloads the OCR models and checks their SHA-256.

```sh
git clone https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card.git
cd android_offline_ocr_on_id_card
./gradlew check assembleDebug    # same as CI
```

Details: [docs/development.md](docs/development.md).

## Privacy

Camera permission only; no network, analytics or crash reporting; backup off. `FLAG_SECURE` on
every screen, the ID number masked by default, and the result cleared when you leave the app.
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
