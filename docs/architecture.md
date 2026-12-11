# Architecture

How the app turns a camera frame into the fields on the front of a Chinese resident ID card,
without the frame or the text ever leaving the phone's memory.

> Status: this describes the 1.0 design. Until the rewrite is merged, `main` still holds the 0.x
> Paddle-Lite demo. The Kotlin rewrite (app shell and ID card parsing) and the ONNX Runtime engine
> land in separate changes; sections marked *(planned)* are not merged yet.

## Principles

1. **Offline only.** The app has no `INTERNET` permission. Models ship inside the APK.
2. **Memory only.** Frames, recognised text and parsed fields are never written to storage,
   logs, backups, screenshots or the recents screen.
3. **Read, never write.** The app reads a card the user holds. It does not create, edit or
   render card images, and it does not do face matching or liveness checks.
4. **Verifiable supply chain.** Every model file and dependency is pinned by version and
   checksum, and the build fails on a mismatch.

## Techniques used (no LLM)

The app uses no large language model, vision-language model or other generative AI, and calls no
cloud AI service. Each step uses a deterministic algorithm or a small, task-specific model:

| Step | Technique | Kind |
| ---- | --------- | ---- |
| Find, straighten and check the card | OpenCV: edge detection, contours, polygon fitting, perspective transform, Laplacian sharpness | Classical computer vision, no learned model |
| Find text lines | PP-OCRv5 mobile detection (DBNet-style, 4.8 MB) + OpenCV post-processing | Small convolutional network that outputs a text-probability map |
| Read each line | PP-OCRv5 mobile recognition (16.5 MB) with CTC decoding over a fixed character dictionary | Small network that outputs per-character probabilities; it transcribes what is printed and cannot add text |
| Turn text into fields | Hand-written rules: labels, card layout, GB 11643 checksum, multi-frame voting | No machine learning |

All of it runs on the phone with ONNX Runtime and OpenCV; no data leaves the device.

This is separate from the README's note that the source code was written with AI assistance:
that note is about how the code was developed, not about what the app runs.

## Overview

```mermaid
flowchart LR
    subgraph Device["Android device (no network)"]
        direction LR
        CAM["CameraX<br/>Preview + ImageAnalysis"] --> CROP["Crop to card guide"]
        CROP --> QUAD["Find card corners<br/>+ homography to ID-1 ratio"]
        QUAD --> GATE{"Sharp enough?<br/>No glare on fields?"}
        GATE -- "no: hint the user" --> CAM
        GATE -- yes --> ENG
        subgraph ENG["OcrEngine (ONNX Runtime)"]
            direction TB
            DET["Text detection<br/>PP-OCRv5 mobile det"] --> POST["DB post-process<br/>(OpenCV)"]
            POST --> WARP["Per-line perspective crop<br/>OpenCV warpPerspective"]
            WARP --> ORI["Text-line orientation<br/>0° / 180° (optional)"]
            ORI --> REC["Text recognition<br/>PP-OCRv5 mobile rec + CTC"]
        end
        ENG -- "TextLines<br/>text, confidence, box" --> PARSE["IdCardFrontParser"]
        PARSE --> VOTE["FrameVoter<br/>N of last M frames"]
        VOTE -- "complete" --> UI["Result screen<br/>masked ID, FLAG_SECURE"]
    end
    APK[("APK assets<br/>*.onnx + dictionary")] -.loaded once.-> ENG
```

## Modules and packages

Single Gradle module `app`, package `io.github.blackmesacanteen.idcardocr`.

| Package   | Android-free | Role |
| --------- | :----------: | ---- |
| `ui/`     | no  | Compose screens (permission, scan, result), `ScanViewModel`, CameraX binding, torch |
| `ocr/`    | no  | `OcrEngine` interface, `TextLine`, `Quad`/`Point`; engine factory; *(planned)* `OnnxOcrEngine` |
| `vision/` | no  | *(planned)* OpenCV steps: card corners and rectification, sharpness and glare checks, DB post-processing, line crops |
| `ocr/ctc/`| yes | *(planned)* CTC greedy decoding against the model dictionary |
| `idcard/` | yes | `IdNumber`, `Ethnicity`, `IdCardFrontParser`, `FrameVoter` |

Packages marked Android-free use only the Kotlin standard library, so they are covered by plain
JVM unit tests with no device or emulator. `vision/` needs OpenCV's native library, so it is
tested with instrumented tests on a device or emulator.

## One frame, step by step

```mermaid
sequenceDiagram
    autonumber
    participant C as CameraX analyzer thread
    participant E as OcrEngine
    participant P as IdCardFrontParser
    participant V as FrameVoter
    participant VM as ScanViewModel
    participant UI as Compose UI

    C->>C: ImageProxy → Bitmap, rotate, crop to guide
    C->>C: find card corners, rectify, check sharpness and glare
    opt frame rejected
        C-->>VM: hint (hold still, tilt to avoid glare)
    end
    C->>E: recognize(card)
    E->>E: det → boxes → crops → (orientation) → rec
    E-->>C: List<TextLine>
    C->>C: bitmap.recycle(), imageProxy.close()
    C->>P: parse(lines)
    P-->>C: IdCardFront + warnings
    C->>V: add(result)
    alt all required fields stable
        V-->>VM: complete IdCardFront
        VM->>UI: navigate to result (in memory)
        VM->>C: stop analysis
    else not yet
        V-->>VM: progress (fields found so far)
        VM->>UI: update hints
    end
```

`ImageAnalysis` uses `STRATEGY_KEEP_ONLY_LATEST`, so a slow phone drops frames instead of
queueing them. The engine is created once, off the main thread, and closed with the ViewModel.

## OCR engine *(planned)*

| Stage | Model / code | Input | Notes |
| ----- | ------------ | ----- | ----- |
| Detection | `PP-OCRv5_mobile_det` (4.8 MB) | BGR, /255, ImageNet mean/std, NCHW, sides rounded to ×32 | Outputs a text-probability map |
| Post-process | OpenCV, `vision/` | probability map | threshold 0.3, box score ≥ 0.6, unclip ratio 1.5 (PaddleOCR defaults) |
| Line crop | OpenCV `warpPerspective`, bicubic, replicated border | 4-point box | Same call as PaddleOCR's `get_rotate_crop_image` |
| Orientation | `PP-LCNet_x0_25_textline_ori` (1 MB) | 160×80 | Flips upside-down lines; optional |
| Recognition | `PP-OCRv5_mobile_rec` (16.5 MB) | height 48, dynamic width, (x/255 − 0.5)/0.5 | CTC; dictionary of 18,383 characters including rare name characters |

Why this stack: ONNX Runtime (MIT) is maintained and published on Maven Central, while
Paddle-Lite, which the old app used, is no longer maintained. Image processing uses OpenCV
4.14.0 (Apache-2.0, official `org.opencv:opencv` on Maven Central) through its Java API. That
gives well-tested implementations and the same functions PaddleOCR's reference code calls, at a
cost of about 33 MB per ABI. The app has no C++ code of its own and needs no NDK. Only
`arm64-v8a` is shipped.

PP-OCRv6 small is a drop-in candidate for the same pipeline. It will be evaluated on local test
images before any switch.

Sources for the post-processing: PaddleOCR `ppocr/postprocess/db_postprocess.py` (contours,
min-area box, polygon-mean score, round-join unclip) and the DBNet paper (Liao et al., AAAI 2020,
eq. 10: D′ = A′ × r′ / L′, r′ = 1.5). The port follows that file call by call with OpenCV's Java
API. For the unclip step only: for a rectangle, a round-join offset by D followed by a min-area
rectangle equals the rectangle grown by D on every side, so no polygon-clipping library is
needed; integer rounding in pyclipper is the only difference.

To check before the engine is merged:

- **Equivalence**: boxes match PaddleOCR's Python post-processing on stored probability maps
  (IoU ≥ 0.95). The maps come from ordinary document images, not ID cards.
- **Legacy preprocessing**: the 0.x app removed the card's background pattern before OCR (green
  channel, Otsu threshold, opening, dilated text mask; `pipeline.cc` in the git history). It is
  not used in 1.0. On MIDV-500 ID documents, Otsu raised PP-OCRv2's error from 0.052 to 0.102 on
  templates and from 0.084 to 0.286 on good video frames, and the authors advise against Otsu for
  ID documents captured from video (Sánchez-Rivero et al., Computer Optics 47(4), 2023,
  DOI 10.18287/2412-6179-CO-1207, tables 1 and 4). The study tested PP-OCRv2, not v5, so the old
  preprocessing is run once as a control in the maintainer's local evaluation and then dropped.
  The goal it served, ignoring the background pattern, is met instead by rectifying the card and
  keeping only boxes inside known field areas.
- **Speed**: per-frame time for inference and post-processing, measured on a real phone.

## ID card parsing

```mermaid
flowchart TD
    L["TextLines"] --> R["Group into rows by box y-centre"]
    R --> LB{"Row has a label?<br/>姓名 性别 民族 出生 住址 公民身份号码"}
    LB -- yes --> F["Value = rest of the label box<br/>or the next box in the row"]
    LB -- no --> G["Fallbacks: name-like text in the top rows,<br/>known ethnicity, 18-character ID-like text"]
    F --> ADDR["Address = rows between 住址 and the ID number row,<br/>left of the photo"]
    G --> ADDR
    ADDR --> ID["IdNumber: repair OCR look-alikes (O→0, I→1, …)<br/>only if the GB 11643 checksum then passes"]
    ID --> X["Cross-checks: birth date and gender<br/>from the number vs printed fields → warnings"]
    X --> OUT["IdCardFront"]
```

`FrameVoter` keeps the last M parsed results (default 5) and treats a field as stable when the
same value appears in N of them (default 3). A scan is complete when the name, ethnicity,
address and a checksum-valid ID number are all stable. *(planned)* Votes are weighted by frame
sharpness: on MIDV-500, focus-weighted integration of per-frame results lowered the mean error
from 0.0634 (unweighted) to 0.0510 (Petrova, Bulatov, Arlazarov, ICMV 2019, arXiv 1911.12028).

*(planned)* After rectification the card layout is fixed, so each detected line is assigned to a
field by its position on the card, and lines outside every field area (background pattern,
emblem, photo) are dropped before parsing.

### Frame quality *(planned)*

| Check | Method | Evidence |
| ----- | ------ | -------- |
| Sharpness | variance of the Laplacian on the rectified card | Pech-Pacheco et al., ICPR 2000; Pertuz et al., Pattern Recognition 2013 |
| Glare | share of saturated pixels inside field areas; ask the user to tilt the card | no published evaluation found; tuned on local images |
| Resolution | request a higher `ImageAnalysis` resolution than CameraX's 640×480 default | Android CameraX docs; effect to be measured |
| Low-light contrast (CLAHE, gamma) | off by default; A/B test only | no study found for deep OCR |

## Privacy and security controls

| Risk | Control |
| ---- | ------- |
| Data sent off the device | No `INTERNET` permission; no analytics or crash-reporting SDKs |
| Images or text left on storage | No storage permissions; nothing written to files or preferences; bitmaps recycled after each frame |
| Text in logcat | Recognised text, ID numbers, names and addresses are never logged, including in debug builds |
| Backups | `android:allowBackup="false"` |
| Screenshots and recents | `FLAG_SECURE` while a result is shown |
| Shoulder surfing | ID number masked by default (`110101********1234`); "Scan again" clears the data |
| Tampered model or library | Model URLs pinned to a commit and checked by SHA-256 at build time; Gradle dependency verification for Maven artifacts |

### Legacy app (v0.2.0-alpha and earlier)

The old Paddle-Lite demo wrote every processed frame, with its recognition boxes, to
`DCIM/result.jpg` on shared storage, and logged the recognised text to logcat. Both are removed
in 1.0. The v0.2.0-alpha release has been withdrawn. If you installed it, uninstall it and delete
`DCIM/result.jpg`.

## Model supply chain *(planned)*

```mermaid
flowchart LR
    HF["Hugging Face<br/>PaddlePaddle/*_onnx<br/>URL pinned to commit"] -->|download once| T["Gradle task<br/>fetchOcrModels"]
    T --> S{"SHA-256 matches<br/>value in build script?"}
    S -- no --> FAIL["Build fails"]
    S -- yes --> CACHE["build/ocr-models (cached)"] --> AS["Merged into APK assets"]
```

Models are not committed to git, so a model update does not add 20 MB to the history each time.
Updating a model means changing its URL and SHA-256 in one reviewed commit.

| File | Source (pinned revision) | Licence |
| ---- | ------------------------ | ------- |
| det `inference.onnx` | `PaddlePaddle/PP-OCRv5_mobile_det_onnx@e6f4fa8` | Apache-2.0 |
| rec `inference.onnx` | `PaddlePaddle/PP-OCRv5_mobile_rec_onnx@ed152b8` | Apache-2.0 |
| orientation `inference.onnx` | `PaddlePaddle/PP-LCNet_x0_25_textline_ori_onnx@aea1f18` | Apache-2.0 |
| `ppocrv5_dict.txt` | `PaddlePaddle/PaddleOCR@v3.8.0` | Apache-2.0 |
| ONNX Runtime | `com.microsoft.onnxruntime:onnxruntime-android` (Maven Central) | MIT |
| OpenCV | `org.opencv:opencv:4.14.0` (Maven Central) | Apache-2.0 |

## Testing

- **JVM unit tests** cover `idcard/` and `ocr/ctc/` with hand-written, clearly fictional text
  (names such as 张三, ID numbers built with a valid checksum).
- **Instrumented tests** cover `vision/` with generated geometric shapes and ordinary document
  images, never cards. The repository contains no image of any ID card, real, specimen or
  synthetic.
- **On-device checks** are done by the maintainer with their own card and images that stay on
  their machine.
