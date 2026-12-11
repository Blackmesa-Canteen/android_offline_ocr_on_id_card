# Development

How to build the project, where the code is, and how the OCR models get into the APK. The design
and the reasons behind it are in [architecture.md](architecture.md); rules for changes are in
[CONTRIBUTING.md](../CONTRIBUTING.md) and [AGENTS.md](../AGENTS.md).

Items marked *(planned)* arrive with the `:idcard-ppocr` module (ONNX Runtime + PP-OCRv5 +
OpenCV); until then the app runs with a no-op OCR engine.

## Build

Requirements: JDK 21, and the Android SDK with the platform named in the table below (Android
Studio installs it). A phone is needed only to try the camera and recognition.

```sh
git clone https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card.git
cd android_offline_ocr_on_id_card
./gradlew check assembleDebug      # unit tests, lint and the API checks; what CI runs
# APK: app/build/outputs/apk/debug/app-debug.apk
```

`./gradlew updateKotlinAbi` rewrites the committed API dumps (`*/api/*.api`) after an intended
change to a library's public API. Review the diff of the dump like code: a removed or changed
line breaks library users.

*(planned)* `./gradlew assembleRelease` signs with the keystore given by `KEYSTORE_PATH`,
`KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD` (environment variables or Gradle properties),
the four values `release.yml` passes. Without all four it falls back to the debug key, which is
why `release.yml` checks the certificate of the APK it builds. Never commit a keystore or its
passwords.

## Layout

Four Gradle modules, ports and adapters; each depends only on the ones above it:

| Module | Kind | Contents |
| ------ | ---- | -------- |
| `:idcard-core` | Kotlin/JVM library | ID number, ethnicity, front-side parser, weighted frame voting, geometry |
| `:idcard-scanner` | Android library | The ports `OcrEngine`, `CardRectifier`, `FrameQualityGate` and the `IdCardScanner` use case |
| `:idcard-ppocr` | Android library | Adapters: PP-OCRv5 on ONNX Runtime, OpenCV card rectifier and quality gate, model download |
| `:app` | Android app | Compose + CameraX sample |

Details, the dependency graph and how to plug in another OCR engine:
[architecture.md](architecture.md#modules-and-packages).

- Unit tests: `<module>/src/test/`. `:idcard-core` and the scanner pipeline are tested on the JVM
  with fakes; no device needed.
- All dependency versions: `gradle/libs.versions.toml`. The SHA-256 of ONNX Runtime, OpenCV and
  the JavaCPP test libraries is pinned in `gradle/verification-metadata.xml`:
  [dependency-verification.md](dependency-verification.md).

## OCR models *(planned)*

The models are not in git. The Gradle task `fetchOcrModels` in `:idcard-ppocr` downloads each
file from a URL pinned to a commit or tag, checks its SHA-256 against the value in the build
script, and merges it into the APK assets. A missing or different checksum fails the build;
there is no override. The first build therefore needs network access; later builds use the
cached copies.

| File | Source (pinned revision) | SHA-256 |
| ---- | ------------------------ | ------- |
| det `inference.onnx` | [`PaddlePaddle/PP-OCRv5_mobile_det_onnx@e6f4fa8`](https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx) | `a431985659dc921974177a95adcfbb90fd9e51989a5e04d70d0b75f597b6e61d` |
| rec `inference.onnx` | [`PaddlePaddle/PP-OCRv5_mobile_rec_onnx@ed152b8`](https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_rec_onnx) | `da72dc72ca4dc220df0dfde68c1dedc31c58d3e76a25871122e5056227d50092` |
| `ppocrv5_dict.txt` | [`PaddlePaddle/PaddleOCR@v3.8.0`](https://github.com/PaddlePaddle/PaddleOCR/blob/v3.8.0/ppocr/utils/dict/ppocrv5_dict.txt) | `d1979e9f794c464c0d2e0b70a7fe14dd978e9dc644c0e71f14158cdf8342af1b` |

To check a model by hand, download it from the pinned URL and compare:

```sh
sha256sum inference.onnx    # must equal the value in the table and the build script
```

Updating a model means changing its URL and SHA-256 in one reviewed pull request that names the
source, and checking recognition on a real device before merging (AGENTS.md, section 1).

## Toolchain and pinned versions

| Item                            | Version    | Note                                                             |
| ------------------------------- | ---------- | ---------------------------------------------------------------- |
| JDK                             | 21         | Temurin in CI                                                    |
| Gradle (wrapper)                | 9.9.3      | `distributionSha256Sum` pinned in `gradle-wrapper.properties`     |
| Android Gradle Plugin           | 9.5.3      | Built-in Kotlin; there is no `kotlin-android` plugin             |
| Kotlin                          | 2.4.21     | Also the Compose compiler plugin version; below 2.4.30 so CodeQL can analyse it |
| minSdk / compileSdk / targetSdk | 26 / 37.1 / 37 |                                                                |
| ABI                             | `arm64-v8a` only |                                                          |
| Compose BOM / CameraX           | 2026.06.01 / 1.7.0 |                                                          |
| binary-compatibility-validator  | 0.18.2     | API check for `:idcard-scanner`; `:idcard-core` uses Kotlin's built-in ABI validation |
| ONNX Runtime (`com.microsoft.onnxruntime:onnxruntime-android`) | 1.32.0 *(planned)* | Held for a human in Dependabot auto-merge |
| OpenCV (`org.opencv:opencv`)    | 4.14.0 *(planned)* | Held for a human in Dependabot auto-merge                |

## Logging

Logs may say that a step ran and how long it took. They never contain a frame, recognised text,
a parsed field or an ID number, in any build type ([SECURITY.md](../SECURITY.md)).

## Conventions

Comments and KDoc are bilingual, English first and then Simplified Chinese; identifiers, log
messages and commit messages are English. Public library APIs use `explicitApi()` and carry KDoc
for every declaration, including threading and ownership contracts.
