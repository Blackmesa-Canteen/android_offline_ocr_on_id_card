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

Four Gradle modules, arranged as ports and adapters: the domain and the use case in the middle
know nothing about cameras, UI or OCR runtimes, and the outer modules plug into their interfaces.

```mermaid
flowchart BT
    CORE[":idcard-core<br/>Kotlin/JVM, no Android"]
    SCAN[":idcard-scanner<br/>Android library: ports + use case"]
    PP[":idcard-ppocr <i>(planned)</i><br/>ONNX Runtime + OpenCV adapter"]
    APP[":app<br/>Compose + CameraX sample app"]
    SCAN --> CORE
    PP --> SCAN
    APP --> SCAN
    APP -.-> PP
```

Arrows point from a module to what it depends on. Each module depends only on the ones below it,
so the domain rules can be tested and reused without Android, and the OCR runtime can be replaced
without touching the scanner or the parser.

| Module | Kind | Package `io.github.blackmesacanteen.idcardocr.` | Public API (what a consumer uses) |
| ------ | ---- | ----------------------------------------------- | --------------------------------- |
| `:idcard-core` | Kotlin/JVM library | `core.geometry`, `core.ocr`, `core.idcard` | `Point`, `Quad`, `TextLine`; `IdNumber` (+ `IdNumberResult`, `IdNumberError`), `Gender`, `IdCardFront` (+ `ParseWarning`), `IdCardFrontParser`, `FrameVoter` (+ `VoteResult`, `CardField`) |
| `:idcard-scanner` | Android library | `scanner` | Ports `OcrEngine`, `CardRectifier`, `FrameQualityGate`; defaults `PassThroughRectifier`, `AcceptAllGate`; use case `IdCardScanner` with `ScanProgress`, `FrameQuality`, `FrameHint`, `RectifiedCard` |
| `:idcard-ppocr` *(planned)* | Android library | `ppocr` | An `OcrEngine` (PP-OCRv5 on ONNX Runtime), a `CardRectifier` and a `FrameQualityGate` (OpenCV) |
| `:app` | Android application | root, `scan`, `ui`, `ocr` | none: the sample app. Compose screens, CameraX binding, crop to the on-screen guide, `ScanViewModel`, the engine factory (`NoOpOcrEngine` until `:idcard-ppocr` lands) |

- **`:idcard-core`** uses only the Kotlin standard library and `java.time`. Everything in it is
  immutable or documented as single-threaded (`FrameVoter`), and every data type masks personal
  data in `toString()`. `Ethnicity` and the parser's helpers are `internal`.
- **`:idcard-scanner`** depends on `:idcard-core` (as `api`, since its signatures use core types)
  and on the Android SDK for `Bitmap`; no AndroidX, CameraX, Compose, ONNX Runtime or OpenCV.
  `IdCardScanner.process(frame)` runs one frame through rectify → quality gate → OCR → parse →
  weighted vote and returns `Rejected(hint)`, `InProgress(stableFields, required)` or
  `Complete(card)`. It is single-threaded by contract, never logs, and owns the bitmaps it
  creates (the rectified card) but never the caller's frame; the KDoc states these contracts.
- **`:app`** keeps everything that depends on the camera or the screen: the guide geometry
  (`CardGuide`) and the crop to it stay here, because they describe what the user sees.

### Plugging in your own OCR engine

Implement the port and hand it to the use case; nothing else changes:

```kotlin
class MyOcrEngine : OcrEngine {
    override fun recognize(image: Bitmap): List<TextLine> =
        myOcr.run(image).map { TextLine(it.text, it.score, Quad.fromRect(it.l, it.t, it.r, it.b)) }

    override fun close() = myOcr.release()
}

val scanner = IdCardScanner(engine = MyOcrEngine())   // on the analysis thread
when (val progress = scanner.process(croppedFrame)) {
    is ScanProgress.Complete -> show(progress.card)
    is ScanProgress.InProgress -> showProgress(progress.stableFields, progress.required)
    is ScanProgress.Rejected -> showHint(progress.hint)
}
scanner.close()                                       // also closes MyOcrEngine
```

The engine must follow the `OcrEngine` contract: called on one background thread, reads the image
only during the call (no recycling, no retained reference), returns boxes in the image's pixel
coordinates, and keeps frames and text in memory only (no storage, no logs, no network). A
`CardRectifier` or `FrameQualityGate` is plugged in the same way through the constructor.

### Public API discipline

Both library modules compile with `explicitApi()`: declarations are `internal` unless they are
part of what a consumer needs, and every public declaration has KDoc, including its threading and
ownership contract. The public API is dumped to a committed file, `idcard-core/api/idcard-core.api`
and `idcard-scanner/api/idcard-scanner.api`, and `./gradlew check` fails when the compiled API no
longer matches it (`checkKotlinAbi`). After an intended API change, run
`./gradlew updateKotlinAbi` and commit the updated dump with the change, so the review shows it.

`:idcard-core` uses Kotlin's built-in ABI validation (`kotlin { abiValidation() }`). With AGP's
built-in Kotlin, Kotlin 2.4.21 registers those tasks for an Android library but does not feed them
the compiled classes, so `:idcard-scanner` registers the public task types of the standalone
binary-compatibility-validator on its release classes instead, under the same task names and with
the same dump format (details in `idcard-scanner/build.gradle.kts`).

### Conventions

Code comments and KDoc are bilingual: English first, then Simplified Chinese with the same
meaning.

## One frame, step by step

```mermaid
sequenceDiagram
    autonumber
    participant C as CameraX analyzer thread (ScanViewModel)
    participant S as IdCardScanner
    participant R as CardRectifier + FrameQualityGate
    participant E as OcrEngine
    participant PV as IdCardFrontParser + FrameVoter
    participant UI as Compose UI

    C->>C: ImageProxy → Bitmap, rotate, crop to guide, imageProxy.close()
    C->>S: process(crop)
    S->>R: rectify(crop), check(card)
    opt no card, or frame rejected
        S-->>C: Rejected(hint)
        C->>UI: show the hint (hold still, tilt to avoid glare)
    end
    S->>E: recognize(card)
    E->>E: det → boxes → crops → (orientation) → rec
    E-->>S: List<TextLine>
    S->>S: recycle the rectified card if it is a new bitmap
    S->>PV: parse(lines), add(result, weight = sharpness)
    S-->>C: InProgress(stable, required) or Complete(card)
    C->>C: crop.recycle()
    alt Complete
        C->>UI: show the result (in memory)
        Note over C,UI: the camera is unbound while the result is shown
    else InProgress
        C->>UI: update progress
    end
```

`ImageAnalysis` uses `STRATEGY_KEEP_ONLY_LATEST`, so a slow phone drops frames instead of
queueing them. The scanner (and with it the engine) is created once on the analysis thread and
closed there when the ViewModel is cleared.

## OCR engine *(planned)*

| Stage | Model / code | Input | Notes |
| ----- | ------------ | ----- | ----- |
| Detection | `PP-OCRv5_mobile_det` (4.8 MB) | BGR, /255, ImageNet mean/std, NCHW, sides rounded to ×32 | Outputs a text-probability map |
| Post-process | OpenCV, `:idcard-ppocr` | probability map | threshold 0.3, box score ≥ 0.6, unclip ratio 1.5 (PaddleOCR defaults) |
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
address and a checksum-valid ID number are all stable. Each frame carries a weight in 0..1, the
`FrameQuality.sharpness` from the quality gate: a value is stable when the weights of the frames
that read it add up to N, so with all weights at 1.0 this is plain N of M, and since no weight
exceeds 1.0 a value always needs at least N frames. Focus-weighted integration of per-frame
results lowered the mean error on MIDV-500 from 0.0634 (unweighted) to 0.0510 (Petrova, Bulatov,
Arlazarov, ICMV 2019, arXiv 1911.12028). *(planned)* The OpenCV quality gate supplies the
sharpness; until then every frame is accepted at weight 1.0.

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
| Screenshots and recents | `FLAG_SECURE` on the whole window for the app's lifetime: the camera preview shows the card, so every screen is covered, not only the result |
| Shoulder surfing | ID number masked by default (`110101********1234`); "Scan again" and Back clear the data |
| Data left in memory | Results (and partial votes) are cleared when the app goes to the background, though not on a configuration change such as rotation |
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

- **JVM unit tests** cover `:idcard-core` (parsing, ID numbers, weighted voting) and the
  scanner's per-frame logic in `:idcard-scanner`, with hand-written, clearly fictional text (names
  such as 张三, ID numbers with the unassigned region code 99xxxx and a valid checksum). The
  scanner is tested through fake ports: a fake engine returns hand-written `TextLine`s. Its frame
  logic is generic over the image type internally (`ScanPipeline<I>`), because `Bitmap` cannot be
  created in a plain JVM test; `IdCardScanner` instantiates it with `Bitmap`, so no Robolectric is
  needed. *(planned)* CTC decoding in `:idcard-ppocr`.
- **Instrumented tests** cover the OpenCV steps in `:idcard-ppocr` *(planned)* with generated
  geometric shapes and ordinary document
  images, never cards. The repository contains no image of any ID card, real, specimen or
  synthetic.
- **On-device checks** are done by the maintainer with their own card and images that stay on
  their machine.
