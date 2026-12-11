# Third-party notices

This project's own code is under the [MIT licence](../LICENSE). The APK also contains the
components below. The models and the dictionary are not in this repository; they are downloaded
at build time (see [development.md](development.md#ocr-models)).

| Component | Version | Licence | Source |
| --------- | ------- | ------- | ------ |
| ONNX Runtime for Android (`com.microsoft.onnxruntime:onnxruntime-android`) | see `gradle/libs.versions.toml` | MIT | https://github.com/microsoft/onnxruntime |
| OpenCV (`org.opencv:opencv`) | 4.14.0 | Apache-2.0 | https://github.com/opencv/opencv |
| PP-OCRv5 mobile text detection model | `PaddlePaddle/PP-OCRv5_mobile_det_onnx@e6f4fa8` | Apache-2.0 | https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx |
| PP-OCRv5 mobile text recognition model | `PaddlePaddle/PP-OCRv5_mobile_rec_onnx@ed152b8` | Apache-2.0 | https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_rec_onnx |
| PP-OCRv5 character dictionary (`ppocrv5_dict.txt`) | PaddleOCR v3.8.0 | Apache-2.0 | https://github.com/PaddlePaddle/PaddleOCR/blob/v3.8.0/ppocr/utils/dict/ppocrv5_dict.txt |

AndroidX, Jetpack Compose, CameraX and the Kotlin standard library are under Apache-2.0. Every
library in a release APK is listed in the release's CycloneDX SBOM (`sbom.cdx.json`).

## What the licences require

- **MIT (ONNX Runtime):** keep the copyright notice ("Copyright (c) Microsoft Corporation") and
  the permission notice with copies of the software. ONNX Runtime bundles further components
  listed in its
  [ThirdPartyNotices.txt](https://github.com/microsoft/onnxruntime/blob/main/ThirdPartyNotices.txt).
- **Apache-2.0 (OpenCV, PaddleOCR models and dictionary, AndroidX):** give recipients a copy of
  the [licence text](https://www.apache.org/licenses/LICENSE-2.0.txt), keep the copyright and
  attribution notices of the original, include the contents of any `NOTICE` file the component
  ships, and state when a file was modified. OpenCV's copyright holders are listed in its
  [COPYRIGHT](https://github.com/opencv/opencv/blob/4.14.0/COPYRIGHT) file. PaddleOCR's source
  files are marked "Copyright (c) PaddlePaddle Authors"; its licence file names no holder and
  neither project ships a `NOTICE` file (checked at PaddleOCR v3.8.0 and OpenCV 4.14.0).

The models and the dictionary are used unmodified. The APK carries the licence texts as assets
(`ppocr/licenses/` from `:idcard-ppocr`, `licenses/` from `:app`), including ONNX Runtime 1.32.0's
`ThirdPartyNotices.txt` copied unchanged from the `v1.32.0` tag, and the app shows them on its
"Open-source licences" screen. Parts of `:idcard-ppocr` are ported from PaddleOCR and PaddleX
(Apache-2.0; each ported function names its source in the KDoc) and from Clipper 6.4.2 (Boost
Software License 1.0, notice in `ClipperRoundOffset.kt`).

## Names

PaddleOCR, PP-OCR and PaddlePaddle are names of Baidu's PaddlePaddle project, ONNX Runtime is a
Microsoft project, and OpenCV is a project of the OpenCV Foundation. This project is not
affiliated with or endorsed by any of them.
