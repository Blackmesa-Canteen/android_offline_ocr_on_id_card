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

No LLM, no cloud, no network permission: classical computer vision (OpenCV) + small PP-OCRv5
models on ONNX Runtime, all on-device. Point the camera at the front of a Chinese resident
identity card and the app reads the name, sex, ethnicity, date of birth, address and ID number.
A personal, non-commercial proof of concept.

- **No LLM, no cloud, no network.** No large language model, vision-language model or
  generative AI, and no `INTERNET` permission. OpenCV handles the image steps; two small
  PP-OCRv5 networks only detect and transcribe printed text; hand-written rules pick the fields
  (labels, layout, the GB 11643 checksum, voting across frames).
  [How it works](docs/architecture.md#techniques-used-no-llm).
- **Nothing kept.** Camera frames and recognised text stay in memory. They are not written to
  storage or logs, in any build.
- **Verifiable.** Models are pinned by revision and SHA-256, and releases come with checksums, an
  SBOM and a build provenance attestation.

> **Status:** the 1.0 rewrite is in progress and has no release yet. The old 0.x app (a
> Paddle-Lite demo) saved camera frames to shared storage; its release was withdrawn. If you
> installed it, see [SECURITY.md](SECURITY.md#legacy-versions-0x).

## Install

Android 8.0 or newer on a 64-bit ARM phone (`arm64-v8a`). Download the APK from the
[releases page](https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card/releases)
once 1.0 is published, and check it before installing:
[docs/verifying-releases.md](docs/verifying-releases.md).

## Build

JDK 21 and the Android SDK. The first build downloads the OCR models from pinned Hugging Face
revisions and fails if a SHA-256 does not match.

```sh
git clone https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card.git
cd android_offline_ocr_on_id_card
./gradlew check assembleDebug    # what CI runs
```

Details: [docs/development.md](docs/development.md).

## Privacy

The app asks only for the camera. It has no network access, no analytics and no crash
reporting, and Android backup is off. Every screen uses `FLAG_SECURE`, so no screenshot or recents
thumbnail shows the card; the ID number is masked by default, and "Scan again" or leaving the
app clears the result. Threat model and reporting:
[SECURITY.md](SECURITY.md).

## Legal and intended use

This is a proof of concept for technical evaluation, not a product or a certified identity
verification tool. All processing happens on the device, and the project collects nothing. If
you adapt it to process other people's identity documents, you are responsible for complying
with the law that applies to you, such as China's Personal Information Protection Law (PIPL) or
Australia's Privacy Act 1988. This note is not legal advice.

## AI-assisted

The code and documentation were written with AI coding assistants (Anthropic's Claude models)
under the maintainer's direction. The maintainer reviews every change and is responsible for
it. This is about how the code was written, not what the app runs: the app itself uses no LLM
or generative AI (see above).

## Contributing and licence

[CONTRIBUTING.md](CONTRIBUTING.md) and, for AI agents, [AGENTS.md](AGENTS.md). Never attach an
image of an ID card to an issue or pull request. Licence: [MIT](LICENSE). Third-party components
and models: [docs/third-party-notices.md](docs/third-party-notices.md). Changes:
[CHANGELOG.md](CHANGELOG.md).
