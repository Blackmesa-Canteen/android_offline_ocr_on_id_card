# Architecture

English | [简体中文](architecture.zh-CN.md)

How the app turns camera frames into the fields on both sides of a Chinese resident ID card,
without the frame or the text ever leaving the phone's memory.

> Status: this describes 1.1.1. Parts marked *(planned)* are not implemented yet. Recognition has
> been checked on one phone (Pixel 10a, Android 17) with the fictional demo card only; accuracy on
> real cards has not been measured.

## Principles

1. **Offline only.** The app has no `INTERNET` permission. Models ship inside the APK.
2. **Memory only.** Frames, recognised text and parsed fields are never written to storage,
   logs, backups, screenshots or the recents screen.
3. **Read, never write.** The app reads a card the user holds. It does not create, edit or
   render card images, and it does not do face matching or liveness checks.
4. **Verifiable supply chain.** Every model file and dependency is pinned by version; the models
   and the native libraries that process the image (ONNX Runtime, OpenCV) also by checksum, and
   the build fails on a mismatch.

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
        CROP --> STEADY{"Phone steady?"}
        STEADY -- "no: hint the user" --> CAM
        STEADY -- yes --> QUAD["Find card corners<br/>+ homography to ID-1 ratio<br/>(app: not found, use the crop as is)"]
        QUAD --> GATE{"Sharp enough?<br/>No glare on fields?"}
        GATE -- "no: hint the user" --> CAM
        GATE -- yes --> ENG
        subgraph ENG["OcrEngine (ONNX Runtime)"]
            direction TB
            DET["Text detection<br/>PP-OCRv5 mobile det"] --> POST["DB post-process<br/>(OpenCV)"]
            POST --> WARP["Per-line perspective crop<br/>OpenCV warpPerspective"]
            WARP --> REC["Text recognition<br/>PP-OCRv5 mobile rec + CTC"]
        end
        ENG -- "TextLines<br/>text, confidence, box" --> SIDE["CardSideDetector<br/>+ drop lines outside the field areas"]
        SIDE --> PARSE["IdCardFrontParser<br/>or IdCardBackParser"]
        PARSE --> VOTE["FrameVoter or BackFrameVoter<br/>N of last M frames"]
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
    PP[":idcard-ppocr<br/>ONNX Runtime + OpenCV adapter"]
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
| `:idcard-core` | Kotlin/JVM library | `core.geometry`, `core.ocr`, `core.idcard` | `Point`, `Quad`, `TextLine`; `CardLayout`; `IdNumber` (+ `IdNumberResult`, `IdNumberError`, `InvalidIdNumber`), `Gender`, `IdCardFront` (+ `ParseWarning`), `IdCardFrontParser`, `FrameVoter` (+ `VoteResult`, `PartialResult`, `FieldVote`, `CardField`); back: `IdCardBack` (+ `ValidityPeriod`, `ValidityEnd`, `BackWarning`, `BackField`), `IdCardBackParser`, `BackFrameVoter` (+ `BackVoteResult`, `BackPartialResult`); `CardSide`, `CardSideDetector` |
| `:idcard-scanner` | Android library | `scanner` | Ports `OcrEngine`, `CardRectifier`, `FrameQualityGate`, `MotionGate`; defaults `PassThroughRectifier`, `AcceptAllGate`, `AlwaysSteady`; decorator `FallbackCardRectifier`; use case `IdCardScanner` with `ScanMode`, `ScanResult`, `ScanProgress`, `FrameQuality`, `FrameHint`, `RectifiedCard` |
| `:idcard-ppocr` | Android library | `ppocr` | `PpOcrEngine` (an `OcrEngine`: PP-OCRv5 on ONNX Runtime, + `OcrStageTimings`), `OpenCvCardRectifier` (a `CardRectifier`) and `OpenCvQualityGate` (a `FrameQualityGate`) |
| `:app` | Android application | root, `scan`, `ui`, `ocr` | none: the sample app. Compose screens, CameraX binding, crop to the on-screen guide, `ScanViewModel`, the engine factory (`createOcrEngine`), the open-source licences screen |

- **`:idcard-core`** uses only the Kotlin standard library and `java.time`. Everything in it is
  immutable or documented as single-threaded (`FrameVoter`, `BackFrameVoter`), and every value type masks personal
  data in `toString()`. `Ethnicity` and the parser's helpers are `internal`.
- **`:idcard-scanner`** depends on `:idcard-core` (as `api`, since its signatures use core types)
  and on the Android SDK for `Bitmap`; no AndroidX, CameraX, Compose, ONNX Runtime or OpenCV.
  `IdCardScanner.process(frame)` runs one frame through motion gate → rectify → quality gate →
  OCR → side detection → field-area filter → front or back parser → weighted vote and returns
  `Rejected(hint)`, `InProgress`, `SideComplete` (in `ScanMode.BOTH`, after the first side),
  `Complete(result)` or, 15 s (`DEFAULT_TIMEOUT_MILLIS`, a constructor parameter) after a side's
  first accepted frame, `TimedOut`. It is single-threaded by contract, never logs, and owns the bitmaps it
  creates (the rectified card) but never the caller's frame; the KDoc states these contracts.
- **`:idcard-ppocr`** depends on `:idcard-scanner` (as `api`), ONNX Runtime
  (`com.microsoft.onnxruntime:onnxruntime-android:1.32.0`) and OpenCV (`org.opencv:opencv:4.14.0`).
  It has no C++ code of its own. The pipeline itself works on OpenCV `Mat`s and is separate from
  the thin `Bitmap` adapters, so all of it runs in JVM unit tests (see [Testing](#testing)).
- **`:app`** keeps everything that depends on the camera or the screen: the guide geometry
  (`CardGuide`) and the crop to it stay here, because they describe what the user sees. The
  rectifier then finds the card inside that crop.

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
    is ScanProgress.InProgress -> showProgress(progress.partial)   // leading values, ✓ or …
    is ScanProgress.SideComplete -> askForSide(progress.next)   // only in ScanMode.BOTH
    is ScanProgress.Rejected -> showHint(progress.hint)
    is ScanProgress.TimedOut -> showIncomplete(progress.partial, progress.missing)
}
scanner.close()                                       // also closes MyOcrEngine
```

The engine must follow the `OcrEngine` contract: called on one background thread, reads the image
only during the call (no recycling, no retained reference), returns boxes in the image's pixel
coordinates, and keeps frames and text in memory only (no storage, no logs, no network). A
`CardRectifier`, `FrameQualityGate` or `MotionGate` is plugged in the same way through the
constructor.

### Public API discipline

All three library modules compile with `explicitApi()`: declarations are `internal` unless they are
part of what a consumer needs, and every public declaration has KDoc, including its threading and
ownership contract. The public API is dumped to a committed file, `idcard-core/api/idcard-core.api`
and `idcard-scanner/api/idcard-scanner.api`, and `./gradlew check` fails when the compiled API no
longer matches it (`checkKotlinAbi`). After an intended API change, run
`./gradlew updateKotlinAbi` and commit the updated dump with the change, so the review shows it.

`:idcard-core` uses Kotlin's built-in ABI validation (`kotlin { abiValidation() }`). With AGP's
built-in Kotlin, Kotlin 2.4.21 registers those tasks for an Android library but does not feed them
the compiled classes, so `:idcard-scanner` and `:idcard-ppocr` register the public task types of
the standalone binary-compatibility-validator on their release classes instead, under the same
task names and with the same dump format (details in `idcard-scanner/build.gradle.kts`). The dump
of `:idcard-ppocr` is `idcard-ppocr/api/idcard-ppocr.api`.

Rules that keep later releases binary compatible, from Kotlin's
[backward compatibility guidelines for library authors](https://kotlinlang.org/docs/api-guidelines-backward-compatibility.html):

- **No data classes in the public API** ("Avoid using data classes in your API"): adding a
  property would change the constructor and `copy`, and reordering would change `componentN`.
  Value types are regular classes with hand-written `equals`, `hashCode` and `toString`
  (masked wherever recognised data could appear); there is no `copy` or destructuring.
- **No new parameters on published functions or constructors** ("Avoid adding arguments to
  existing API functions"). To add an optional one, keep the old signature as an overload, or use
  `@IntroducedAt` (experimental since Kotlin 2.4). No `@JvmOverloads`: the libraries are
  Kotlin-first, each generated overload would become API to keep, and the guidelines note that it
  does not preserve compatibility for Kotlin callers (it also cannot be combined with
  `@IntroducedAt`). Java callers pass every argument.
- **Tuning defaults are not public constants.** A public `const val` is copied into the caller's
  bytecode, so a retuned default would not reach code compiled earlier. The defaults of
  `PpOcrEngine`, `OpenCvCardRectifier` and `OpenCvQualityGate` are `internal` and documented on
  the parameters; `FrameVoter.DEFAULT_REQUIRED`/`DEFAULT_WINDOW` and
  `IdCardScanner.DEFAULT_TIMEOUT_MILLIS` stay public because other modules and the app use them.

### Publishing

The three libraries are published on [JitPack](https://docs.jitpack.io/building/) from release
tags (`jitpack.yml` runs `./gradlew publishToMavenLocal` with JDK 21). Coordinates:
`com.github.Blackmesa-Canteen.android_offline_ocr_on_id_card:<module>:<tag>`; JitPack's
multi-module convention is `com.github.User.Repo:Module:Tag`. On JitPack the version is the tag
(`VERSION`), elsewhere `VERSION_NAME`. `:idcard-core` publishes a jar with a sources jar (its
javadoc jar is empty: the KDoc is in the sources jar); the Android modules publish the release AAR with sources. Each POM lists the next module
inward as a compile dependency, ONNX Runtime and OpenCV as runtime dependencies of
`:idcard-ppocr`. The `:idcard-ppocr` AAR contains the models, `consumer-rules.pro` (R8 keep rules
for ONNX Runtime and OpenCV) and the manifest that removes ONNX Runtime's telemetry provider and
network permissions, so an app that depends on it inherits all three.

### Conventions

Code comments and KDoc are bilingual: English first, then Simplified Chinese with the same
meaning.

## One frame, step by step

```mermaid
sequenceDiagram
    autonumber
    participant C as CameraX analyzer thread (ScanViewModel)
    participant S as IdCardScanner
    participant G as MotionGate, CardRectifier, FrameQualityGate
    participant E as OcrEngine
    participant P as CardSideDetector, parsers, voters
    participant UI as Compose UI

    C->>C: ImageProxy → Bitmap, rotate, crop to guide, imageProxy.close()
    C->>S: process(crop)
    S->>G: isSteady(), rectify(crop), check(card)
    opt phone moving, no card, or frame rejected
        S-->>C: Rejected(hint)
        C->>UI: show the hint (hold still, tilt to avoid glare)
    end
    S->>E: recognize(card)
    E->>E: det → boxes → sort → crops → rec
    E-->>S: text lines (TextLine)
    S->>S: recycle the rectified card if it is a new bitmap
    S->>P: detect the side from the labels
    opt the side shown is already read
        S-->>C: Rejected(TURN_CARD)
        C->>UI: show the hint (turn the card)
    end
    S->>S: if rectified, drop lines outside the field areas of that side
    S->>P: front or back parser, then its voter (weight = sharpness)
    S-->>C: InProgress, SideComplete, Complete or TimedOut
    C->>C: crop.recycle()
    alt Complete or TimedOut
        C->>UI: show the result (in memory), the ID number masked until tapped
        Note over C,UI: the camera is unbound while the result is shown
    else SideComplete
        C->>UI: ask for the other side
    else InProgress
        C->>UI: update progress
    end
```

Once the first frame has been accepted, every call also checks the time-out (default 15 s per
side, also for a rejected frame) and returns `TimedOut` with what was read so far.

`ImageAnalysis` uses `STRATEGY_KEEP_ONLY_LATEST`, so a slow phone drops frames instead of
queueing them. The scanner (and with it the engine) is created once on the analysis thread and
closed there when the ViewModel is cleared.

## OCR engine

`PpOcrEngine` follows PaddleOCR v3.8.0's inference pipeline (`tools/infer/predict_system.py`)
step by step, with ONNX Runtime and OpenCV's Java API. Each step's KDoc names the PaddleOCR (or
PaddleX v3.8.0) file and function it ports.

| Stage | Model / code | Parameters | PaddleOCR source |
| ----- | ------------ | ---------- | ---------------- |
| Bitmap → image | OpenCV `bitmapToMat`, RGBA → BGR | BGR, as the models were trained on `cv2.imread` images (`img_mode: BGR` in `inference.yml`) | — |
| Detection input | OpenCV `resize` (bilinear) | `limit_type` max, `limit_side_len` 960; sides rounded to ×32 (halves to even, like Python); `x / 255`, ImageNet mean/std per BGR channel, NCHW | `DetResizeForTest`, `NormalizeImage`, `ToCHWImage` (`ppocr/data/imaug/operators.py`), configured as in `tools/infer/predict_det.py` |
| Detection | `PP-OCRv5_mobile_det` (4.8 MB) | — | — |
| DB post-process | OpenCV, `DbPostProcess` | `thresh` 0.3, `box_thresh` 0.6, `unclip_ratio` 1.5, `max_candidates` 1000, `min_size` 3, score mode fast, no dilation | `DBPostProcess.boxes_from_bitmap`, `get_mini_boxes`, `box_score_fast`, `unclip` (`ppocr/postprocess/db_postprocess.py`) |
| Box filter | `filter_tag_det_res` | corners ordered clockwise, clipped to the image, boxes with a side ≤ 3 px dropped | `tools/infer/predict_det.py` |
| Sort | `sorted_boxes` | by top-left (y, x); boxes less than 10 px apart vertically ordered left to right | `tools/infer/predict_system.py` |
| Line crop | OpenCV `getPerspectiveTransform` + `warpPerspective` | bicubic, replicated border; rotated 90° counter-clockwise when height / width ≥ 1.5 | `get_rotate_crop_image` (`tools/infer/utility.py`) |
| Recognition input | OpenCV `resize` (bilinear) | height 48, aspect ratio kept, `(x / 255 − 0.5) / 0.5`, zero padding on the right; lines sorted by aspect ratio, batches of 6 padded to `int(48 × max(320 / 48, widest w/h))`, at most 3200 (PaddleX `max_imgW`) | `TextRecognizer.__call__`, `resize_norm_img` (`tools/infer/predict_rec.py`); `OCRReisizeNormImg` (PaddleX) |
| Recognition | `PP-OCRv5_mobile_rec` (16.5 MB) | — | — |
| CTC decoding | `CtcDecoder` | greedy: argmax per step, repeats collapsed, blank (0) dropped; dictionary order, space appended last; confidence = mean of the kept steps' maximum probabilities | `BaseRecLabelDecode`, `CTCLabelDecode` (`ppocr/postprocess/rec_postprocess.py`) |
| Result | `TextLine` | lines with confidence < 0.5 (`drop_score`) or empty text are dropped; boxes in the input bitmap's pixels, clockwise from top-left | `TextSystem.__call__` |

ONNX Runtime runs on the CPU with 4 intra-op threads per session, 1 inter-op thread, sequential
execution and all graph optimisations (`ALL_OPT`). Both models are read from the APK's assets as
bytes when the engine is created, on the analysis thread, and both sessions are closed in
`close()`. OpenCV's native library is loaded once per process with `OpenCVLoader.initLocal()`.
`PpOcrEngine.lastTimings` reports the det, post-process (with sorting and line crops) and rec times of the last call and the
recogniser's work (detected and returned lines, batches, total padded input width), numbers only;
debug builds of the app log them, with the rectify, gate and parse times, at most once per
second (log tag `ScanTimings`).

**Execution provider.** XNNPACK (`SessionOptions.addXnnpack`, present in
`onnxruntime-android` 1.32.0; configured as ONNX Runtime's
[XNNPACK EP page](https://onnxruntime.ai/docs/execution-providers/Xnnpack-ExecutionProvider.html)
recommends: XNNPACK `intra_op_num_threads`, ORT pool 1, no spinning) is not used. On a Pixel 10a
(Android 17) the recognition model crashed the process with SIGSEGV inside `OrtSession.run`
under XNNPACK, even on a zero input; a native crash cannot be caught, so a "fall back to CPU if
adding the provider throws" does not protect against it. Detection ran, but 1.1–2.5× slower than
the CPU provider (`DemoCardBenchmarkTest` and a raw-session probe). The benchmark keeps an internal detection-only
switch to repeat the measurement after an ONNX Runtime upgrade.

**Recognition cost.** Batching follows PaddleOCR: lines sorted by aspect ratio, batches of 6,
each padded to its widest line and at least 320 px. On the demo card (856 × 540) detection finds
12 lines, none dropped by `drop_score`, so no background false positives there; 2 batches, total
padded width about 4 900 px. The recogniser's output is batch × steps × 18 385 classes (about
15 million floats for a full batch); ONNX Runtime's `getFloatBuffer` already returns a copy, and
the pipeline used to copy that again into a new array before CTC decoding. That second copy is
gone (decoding reads the buffer's backing array), but it saved only about 6 %: in the
benchmark's debuggable process, copying and decoding (an argmax over 18 385 classes per step, in
Kotlin) took about 700 ms of a 1.6–1.9 s recognition, the model itself 0.9–1.1 s. Debug builds
of the app are debuggable too, so their timings overstate the Kotlin steps; "Debug info" shows the
same timings in a release build. Over 60 runs in a row on one input recognition and detection both rose by
about 10 % (heat), so repeated runs do not explain a rise from 140 ms to 1 s in the app; the recognition time follows the number and width of the lines (`recWidth` in the
timing line).

**Detection size.** A rectified card is 856 × 540, so the detector input is 864 × 544 and the card
is not scaled. With `max`/960 (the defaults of `tools/infer/utility.py`) a larger image passed
directly is shrunk, which bounds the cost; PaddleX's pipeline default (`min`/64) gives the same
864 × 544 for a rectified card.

**Unclip.** PaddleOCR grows each box with pyclipper's round-join polygon offset. For an exact
rectangle that is the same as growing the rectangle by D on every side (the offset is a rounded
rectangle whose minimum-area rectangle is that rectangle), and that was the first
implementation. But pyclipper works on integers: it truncates the box's float corners and rounds
the offset vertices, and the analytic version missed PaddleOCR's box with IoU 0.947 on a rotated
box of the equivalence test. So `ClipperRoundOffset` ports the few functions of Clipper 6.4.2 that
pyclipper runs for this call (Boost Software License, notice in the source file), on the
truncated corners, and OpenCV's `minAreaRect` is taken of the result as in PaddleOCR. Clipper's
final union step is left out; it cannot change the convex hull, and `minAreaRect` depends on the
hull only.

Deviations from PaddleOCR, and why:

- No text-line orientation classifier: the card is rectified, so lines are upright.
- `drop_score` 0.5 is PaddleOCR's `tools/infer` default; PaddleX's OCR pipeline keeps every line
  (`text_rec_score_thresh` 0.0). Lines with empty text are dropped in either case, since they
  carry nothing for the parser.
- Recognition batches are formed with a stable sort by aspect ratio (NumPy's `argsort` is not
  stable; ties only change which lines share a batch).
- PaddleX's width cap of 3200 is applied per batch; a line wider than that is squeezed, as in
  PaddleX. It is never reached on a card.

Why this stack: ONNX Runtime (MIT) is maintained and published on Maven Central, while
Paddle-Lite, which the old app used, is no longer maintained. Image processing uses OpenCV
4.14.0 (Apache-2.0, official `org.opencv:opencv` on Maven Central) through its Java API. That
gives well-tested implementations and the same functions PaddleOCR's reference code calls, at a
cost of about 26 MB of native code (OpenCV with `libc++_shared`) plus 36 MB (ONNX Runtime) for
arm64, before APK compression. The app has no C++ code of its own and needs no NDK. Only
`arm64-v8a` is shipped.

**ONNX Runtime telemetry.** `onnxruntime-android` 1.32.0 declares the `INTERNET` and
`ACCESS_NETWORK_STATE` permissions and a content provider, `ai.onnxruntime.TelemetryInitializer`,
that starts Microsoft's telemetry client at app start (it reads device information such as
`android_id` and sends it over HTTP). It is blocked in four layers:

1. `:idcard-ppocr`'s manifest removes the provider and both permissions
   (`tools:node="remove"`), so they are absent from every app that uses the library; `:app` also
   removes `INTERNET`.
2. Without `INTERNET` the OS refuses to open sockets for the app.
3. `PpOcrPipeline` calls `OrtEnvironment.setTelemetry(false)` (ONNX Runtime's
   `DisableTelemetryEvents`); if that call fails, the failure is ignored and only its class name
   logged.
4. `:app`'s `check` verifies the merged manifest of every variant (see
   [Privacy and security controls](#privacy-and-security-controls)).

Whether the native library still tries to reach the Java client without the provider has not been
checked on a device; with no network permission it cannot send.

PP-OCRv6 small is a drop-in candidate for the same pipeline. It will be evaluated on local test
images before any switch.

Checks:

- **Equivalence** (done): the Kotlin DB post-processing returns the same boxes as PaddleOCR's
  Python `DBPostProcess` (vendored in `tools/db_postprocess_reference.py`, run with OpenCV 4.14.0,
  pyclipper 1.4.0) on three synthetic probability maps (near-horizontal lines on a card-sized
  map, rotated lines and ellipses, thin lines; with noise; scaled up and down): 61 boxes, every
  box IoU 1.0 and the same score (`DbPostProcessEquivalenceTest`). The maps are generated shapes,
  not images.
- **Smoke test** (done, JVM): the whole pipeline with the real models reads rendered plain text
  lines (`PpOcrPipelineTest`). Spaces between Chinese and Latin text are not reliably recognised.
- **Legacy preprocessing**: the 0.x app removed the card's background pattern before OCR (green
  channel, Otsu threshold, opening, dilated text mask; `pipeline.cc` in the git history). It is
  not used in 1.0. On MIDV-500 ID documents, Otsu raised PP-OCRv2's error from 0.052 to 0.102 on
  templates and from 0.084 to 0.286 on good video frames, and the authors advise against Otsu for
  ID documents captured from video (Sánchez-Rivero et al., Computer Optics 47(4), 2023,
  DOI 10.18287/2412-6179-CO-1207, tables 1 and 4). The study tested PP-OCRv2, not v5, so the old
  preprocessing was run as a control in the local [evaluation](#evaluation) (front end C): it
  made PP-OCRv5 far worse, so it stays dropped.
  The goal it served, ignoring the background pattern, is met instead by rectifying the card and
  keeping only boxes inside known field areas.
- **Speed and accuracy on a phone**: `DemoCardBenchmarkTest` (instrumented, `:idcard-ppocr`)
  runs the engine on the demo card and checks the printed fields against its ground truth; see
  [Testing](#testing). Accuracy on real cards is checked by the maintainer only.

## Card rectification

`OpenCvCardRectifier` finds the card inside the guide crop with the usual document-scanner
pipeline (for example Rosebrock, PyImageSearch, 2014): grey scale → 5 × 5 Gaussian blur → Canny
(50, 150; Canny, IEEE TPAMI 1986) → one 3 × 3 dilation → outer contours (`findContours`, Suzuki
and Abe, 1985) → their convex hulls, the 5 largest first → `approxPolyDP` on the hull
(Douglas–Peucker, ε = 2 % of the perimeter) → the first convex quadrilateral that covers at least
5 % of the crop and whose long side / short side is within 1.25–2.0 (ID-1 is 85.6 : 54 ≈ 1.59) →
corners ordered by angle around their centre, long side as the width → `warpPerspective`
(bicubic) to 856 × 540. Edges are searched on a copy whose longer side is at most 960 px. These
parameters come from the [evaluation](#evaluation) (limited evidence).

Ranking by hull area matters on light backgrounds: the outline of a light card on a light table is
broken, so its own contour area is tiny while its hull is the card. Even so, the card is found on
far fewer light backgrounds than dark ones. The app therefore wraps the rectifier in
`FallbackCardRectifier` (`:idcard-scanner`): when no card outline is found, the guide crop itself
is read (`PassThroughRectifier`), which reads about as well as the rectified card except when
the card is rotated in the plane. A rectifier used without the fallback still makes the scanner
report "no card".

856 × 540 is 10 px per millimetre of the card: the smallest print gets roughly 25–30 px, close to
the recogniser's 48 px input height, and the detector input stays at 864 × 544.

The four edges of the card must be visible inside the image the rectifier gets. A user who fits
the card exactly to the on-screen guide puts its edges on the guide's border, so `ScanViewModel`
crops the guide region grown by 8 % of its width and height on every side
(`CardGuide.CROP_MARGIN`, clamped to the camera frame). The card then covers about 74 % of the
crop.

If the engine cannot be created (models or native libraries fail to load), `ScanViewModel`
remembers the failure instead of retrying on every frame and shows "The OCR models could not be
loaded" with a "Try again" button.

### Evaluation

A local evaluation (`tools/eval`, see [tools/eval/README.md](../tools/eval/README.md)) ran the
same pipeline in Python on 300 capture-condition variants (placement, scale, tilt, rotation,
background, blur, noise, exposure, colour temperature, glare, JPEG) of **one** fictional demo
card. The card's text was never edited. This is limited evidence: one source image, synthetic
augmentation, no real phone. Front ends: **A** the raw frame, **B** the rectified card (856 × 540),
**C** B plus the 0.x app's binarisation.

Exact match per field, % of variants:

| Front end | Name | Gender | Ethnicity | Birth date | Address | ID number |
| --------- | ---: | -----: | --------: | ---------: | ------: | --------: |
| A raw frame | 86 | 73 | 79 | 82 | 52 | 90 |
| B rectified | 87 | 79 | 81 | 84 | 59 | 91 |
| C rectified + legacy binarisation | 1 | 1 | 0 | 0 | 0 | 59 |

Findings, and what the code does with them:

- **Rectification** is about as good as the raw frame overall, and much better under in-plane
  rotation: at 12–35° the raw frame's character error rate was 0.34–0.42, the rectified card's 0.
  Hence rectify when possible.
- **Finding the card** works on 83–91 % of dark backgrounds but only 34–39 % of light ones
  (broken edges; the largest contour is not the card). Ranking candidates by convex-hull area
  instead of contour area raised the overall success from 60 % to 68 %. Hence the hull ranking
  and the fallback to the unrectified crop (`FallbackCardRectifier`).
- **Rectifier parameters** chosen from a parameter sweep: working long side 960, Gaussian 5 × 5,
  Canny 50/150, one 3 × 3 dilation, ε = 0.02 × perimeter, rank by hull area, aspect 1.25–2.0,
  minimum area 5 % of the frame.
- **Sharpness**: the Laplacian variance of the 856 × 540 grey card had a median of 14 on misread
  frames and 34 on correctly read ones; a cut near 30 kept 70 % of frames with 96 % read
  correctly among those accepted. The gate rejects below 25 and gives full vote weight from 150.
  The absolute values depend on the source scale and camera, so they must be recalibrated on a
  device.
- **Resolution**: recognition degraded when the card was narrower than about 420 px in the frame
  and was fine from 600 px. In portrait at 1280 × 720 the guide makes the card about 650 px wide,
  so the app analyses 1280 × 720 frames (the preview stays at 1920 × 1080).
- **Legacy binarisation** (C, a line-by-line port of the 0.x `pipeline.cc`) is strongly harmful:
  after its Otsu text mask, a fixed threshold of 100 on the green channel erases field text whose
  green channel is about 85–125. This is consistent with Sánchez-Rivero et al. (Computer Optics
  47(4), 2023), who found Otsu binarisation harmful for ID documents captured from video. It is
  not used.

**Layout filter and CLAHE** (a later run of the same tool with the same seed; B differs from the
table above by up to 5 points, so compare within this table). Exact match per field, % of the 300
variants, and the mean character error rate over the six fields:

| Front end | Name | Gender | Ethnicity | Birth date | Address | ID number | All six | CER |
| --------- | ---: | -----: | --------: | ---------: | ------: | --------: | ------: | --: |
| B rectified | 87.7 | 78.7 | 82.7 | 81.7 | 64.0 | 91.0 | 80.9 | 0.122 |
| B + layout filter | 87.7 | 78.7 | 82.7 | 81.7 | 64.0 | 91.0 | 80.9 | 0.122 |
| D = B + CLAHE | 85.7 | 76.7 | 81.0 | 80.7 | 56.7 | 89.7 | 78.4 | 0.135 |

B → D by exposure, exact match over the six fields (ID number): unchanged exposure (n = 259)
83.0 → 80.0 % (91 → 90 %); dark, level 1 (n = 4) 91.7 → 87.5 % (100 → 100 %), level 2 (n = 7)
78.6 → 73.8 % (100 → 86 %), level 3 (n = 8) 85.4 → 89.6 % (100 → 100 %); bright, levels 1–3
(n = 11, 6, 5) 81.8 → 81.8, 27.8 → 36.1, 23.3 → 20.0 %. Applying D only when the image's mean grey
level is below a threshold (70, 90, 110 or 130; the gate rejects below 50) never beat B on those
frames' ID number (89 vs 89, 87 vs 93, 83 vs 94, 87 vs 96 %) and raised their error rate at
every threshold; its only gain was exact match over the six fields below 70 (64.8 vs 61.1 %,
n = 9).

- **Layout filter**: no change on these variants (no line dropped); see
  [Card layout](#card-layout) for why it still runs and why after recognition.
- **CLAHE** does not clearly help dark frames and hurts the others (address 64.0 → 56.7 %), so it
  is not in the app; the decision rule was to enable it only if it helped dark frames without
  hurting the rest. The synthetic dark variants are darkened copies of a clean scan; real low-light
  frames (noise, motion blur) are not covered.

## ID card parsing

```mermaid
flowchart TD
    L["TextLines"] --> R["Group into rows by box y-centre"]
    R --> ID["ID number first, by content (no label needed):<br/>bottom-most run of 15 or more digit-like characters,<br/>OCR look-alikes (O→0, I→1, …) repaired only if the GB 11643 checksum then passes"]
    ID --> LB{"Row has a label?<br/>姓名 性别 民族 出生 住址"}
    LB -- yes --> F["Value = rest of the label box<br/>or the next box in the row"]
    LB -- no --> G["Fallbacks: the row above the gender row as the name,<br/>the text after 族 on the gender row as the ethnicity"]
    F --> ADDR["Address = up to 4 rows from 住址 down to the ID number row<br/>(or the 公民身份号码 label), left of the photo"]
    G --> ADDR
    ADDR --> X["Cross-checks: birth date and gender<br/>from the number vs printed fields → warnings"]
    X --> OUT["IdCardFront"]
```

`FrameVoter` keeps the last M parsed results (default 5) and treats a field as stable when the
same value appears in N of them (default 3). A scan is complete when the name, ethnicity,
address and a checksum-valid ID number are all stable. Each frame carries a weight in 0..1, the
`FrameQuality.sharpness` from the quality gate: a value is stable when the weights of the frames
that read it add up to N, so with all weights at 1.0 this is plain N of M, and since no weight
exceeds 1.0 a value always needs at least N frames. Focus-weighted integration of per-frame
results lowered the mean error on MIDV-500 from 0.0634 (unweighted) to 0.0510 (Petrova, Bulatov,
Arlazarov, ICMV 2019, arXiv 1911.12028). The OpenCV quality gate supplies the sharpness.

While scanning, `VoteResult.partial` (a `PartialResult`) gives the leading value of every field,
stable or not, with its vote share (its frames' weight over the window's weight), so the scan
screen shows what is being read: ✓ for a stable value, … for a leading one. An ID-like text that
fails validation is kept as `IdCardFront.invalidIdNumber` (`InvalidIdNumber`: the text and the
first failing check, `IdNumberError`) and competes with valid readings by weight, so the screen
can say "checksum mismatch" or "invalid date". If no complete result is found within 15 s of the
first accepted frame, `IdCardScanner` returns `TimedOut` with the partial result and the missing
fields, and the app shows the result screen as "Scan incomplete" with the reasons (an invalid ID
number and why, fields read inconsistently or not at all, no card, the last frame's rejection).
The time-out uses `System.nanoTime` in the scanner and an injected clock in the unit tests.

### Back side and scan modes

The back (national emblem side) carries 签发机关 (issuing authority) and 有效期限 (validity
period, two dates or a start date and 长期). `IdCardBackParser` reads each from the row with its
label, whether OCR returns the label and the value as one box or two, falls back to an unlabelled
row that looks like the value (an authority ending in 公安局 or 分局, a date range), and
tolerates misread date separators. It checks the period against the Resident Identity Card Law,
art. 5 (5, 10 or 20 years, or long-term) and reports `BackWarning`s for a period of another length,
a start before 1984 (the first issue year) or in the future, and an expired card; it never drops
a field because of a warning. `BackFrameVoter` votes on the back with the same rules as
`FrameVoter` on the front (it uses the internal `VoteWindow`; `FrameVoter` keeps its own
equivalent window).

`IdCardScanner` takes a `ScanMode`: `FRONT` (the default), `BACK` or `BOTH`. Each frame goes to
the side `CardSideDetector` finds by counting each side's printed labels; a frame without labels
counts for the side still needed (front first), and a frame showing a side that is done or not
wanted is rejected with `FrameHint.TURN_CARD`. In `BOTH` mode, `ScanProgress.SideComplete` comes
between the sides, the time-out restarts for the second side, and `Complete` carries a
`ScanResult` with both. The app scans in `BOTH` mode, front and back in either order.

### Card layout

After rectification the card layout is fixed, so `CardLayout` (`:idcard-core`) assigns each line
to a field area by the centre of its box, in fractions of the card's width and height, and
`IdCardScanner` drops the lines outside every area of the side the frame counts for (background
pattern, photo, emblem) before parsing. It does so only when the rectifier found the card
(`RectifiedCard.corners` set); a crop passed on by the fallback is parsed whole. The side detector
still sees every line.

| Side | Area (left, top, right, bottom) |
| ---- | ------------------------------- |
| Front | name 0.02, 0.05, 0.64, 0.22; sex and ethnicity …, 0.34; birth …, 0.47; address …, 0.77 (all left of the photo); ID number 0.02, 0.77, 0.98, 0.97 |
| Back | title (中华人民共和国, 居民身份证) 0.28, 0.03, 0.98, 0.45; issuing authority 0.18, 0.62, 0.98, 0.785; validity …, 0.97 |

The areas were measured on the boxes PP-OCRv5 detects on both sides of the demo card at
856 × 540 (`tools/eval/run.sh layout.py`): box centres of the front's rows at y ≈ 0.16, 0.28,
0.40, 0.53 and 0.62 (a third address line would be near 0.71), the ID number row at 0.85; labels
centred at x ≈ 0.13, values at most 0.40, the photo from x ≈ 0.65 (y ≈ 0.13–0.71); the back's
title at y ≈ 0.13 and 0.33 right of the emblem (x ≈ 0.05–0.22), authority 0.72, validity 0.85.
Rows are split half-way between their centres, and the outer edges lie at least 0.1 of the width
and height beyond the outermost centres, more than the rectifier's tolerated corner error (3 % of
the diagonal). One fictional card only: the layout of real cards is checked by the maintainer.

Effect, in the [evaluation](#evaluation) (front end B_layout; limited evidence: one fictional
card, synthetic variants): on the 217 of 300 front variants where the rectifier found a card, the
filter dropped no line, so exact match per field was the same as B's. Recognising only the boxes
inside an area of either side, which is all a filter before recognition could do (the side is
known only from the recognised labels), would have skipped no box either (9.5 boxes per variant in
both), so it would save no recognition time. The filter therefore runs after recognition, which
needs no change to the `OcrEngine` port. The demo card yields no false detections in its photo or
pattern; the filter is a guard for cards and lighting that do, covered by unit tests with
hand-written lines (for example, photo noise that merged into the name and address rows when the
ID number row was unreadable, so the parser could not locate the photo by itself).

A card rectified upside down yields nothing useful: there is no text-line orientation model, so
its lines are not read as text, and the filter keeps only the few that happen to fall into an
area. The voter simply waits for an upright frame.

### Frame quality

`OpenCvQualityGate` checks the rectified card, in this order:

| Check | Method | Default (tune on real devices) | Evidence |
| ----- | ------ | ------------------------------ | -------- |
| Too dark | mean grey level | reject below 50 of 255 | none needed |
| Glare | share of pixels with R, G and B all ≥ 250, over the whole card; ask the user to tilt the card | reject above 2 % (≈ 96 × 96 px on 856 × 540) | no published evaluation found; to be tuned on local images |
| Sharpness | variance of the 3 × 3 Laplacian on the grey card | reject below 25; vote weight = variance / 150, at most 1 | Pech-Pacheco et al., ICPR 2000; Pertuz et al., Pattern Recognition 2013; [evaluation](#evaluation) |
| Resolution | the app requests 1280 × 720 for `ImageAnalysis` (closest lower, then higher, if unavailable) instead of CameraX's 640 × 480 default | card ≈ 650 px wide in portrait | [evaluation](#evaluation): degraded below ≈ 420 px, fine from 600 px |
| Low-light contrast (CLAHE) | not used | — | [evaluation](#evaluation): CLAHE on the L channel (clip 2.0, 8 × 8 tiles) lowered exact match over the six fields from 80.9 % to 78.4 %; on dark frames it helped only the darkest level (n = 8) and hurt the others. Gamma correction was not evaluated |
| Motion | `MotionGate` port, asked before the rectifier; the app's `MotionMonitor` reads the gyroscope (accelerometer without one) at `SENSOR_DELAY_GAME`, no permission, registered only while the scan screen is started; a frame is skipped with "hold still" if the angular speed exceeded 0.35 rad/s (accelerometer: 0.8 m/s² of linear acceleration) in the last 150 ms | 0.35 rad/s (≈ 20°/s) or 0.8 m/s², 150 ms; untuned | [evaluation](#evaluation): motion blur raised the character error rate to 0.36–0.75 at severity 2–3 |
| Exposure and stabilisation | Camera2 interop on preview and analysis: a fixed 30 fps `CONTROL_AE_TARGET_FPS_RANGE` from the camera's ranges when offered (else the lowest fixed range above 30, else the range with the highest lower bound up to 30) (caps the exposure at about 33 ms; "too dark" suggests the torch), optical stabilisation when the camera lists it. Video stabilisation stays off: it crops and shifts frames, so the analysis frame would no longer match the guide | — | — |
| Focus and metering | `FocusMeteringAction` (AF + AE, no auto-cancel) on the guide's region in the analysis frame, repeated every 5 s and on a tap | — | — |

Why the motion check is a port of the scanner and not a check in the app before `process`: the
skipped frame then goes through the same `Rejected(HOLD_STILL)` path as a blurred one, it still
counts for the time-out, other users of the library get the same seam, and the sensor code stays
in the app (the scanner knows only `isSteady()`).

The thresholds are constructor parameters. The sharpness defaults come from the
[evaluation](#evaluation); the dark and glare defaults are untuned starting values. The Laplacian
variance depends on the image size, the content and the camera's processing, so all of them must
be recalibrated on a real device. When the fallback passes the unrectified crop on, the gate
measures that crop, whose scale differs from the 856 × 540 card the sharpness values were
measured on.

## Privacy and security controls

| Risk | Control |
| ---- | ------- |
| Data sent off the device | No `INTERNET` permission; no analytics or crash-reporting SDKs |
| Images or text left on storage | No storage permissions; nothing recognised is written to files or preferences; bitmaps recycled after each frame. The only stored data is one UI setting, whether "Debug info" is on (private `SharedPreferences`, not backed up) |
| Text in logcat | Recognised text, ID numbers, names and addresses are never logged, including in debug builds |
| Debug overlay | "Debug info" on the scan screen (all build types, off by default) shows the raw OCR lines of the last read frame, stage timings, counts and the motion state on screen only (`FLAG_SECURE`); the lines are kept in memory only while it is on and are dropped with the scan |
| Backups | `android:allowBackup="false"` |
| Screenshots and recents | `FLAG_SECURE` on the whole window for the app's lifetime: the camera preview shows the card, so every screen is covered, not only the result |
| Shoulder surfing | ID number masked by default (`110101********1234`); "Scan again" and Back clear the data |
| Data left in memory | Results (and partial votes) are cleared when the app goes to the background, though not on a configuration change such as rotation |
| Tampered model or library | Model URLs pinned to a commit and checked by SHA-256 at build time; Gradle dependency verification pins the SHA-256 of ONNX Runtime, OpenCV and the JavaCPP test libraries; other Maven artifacts are trusted by version ([dependency-verification.md](dependency-verification.md)) |
| Telemetry in a dependency | ONNX Runtime's telemetry provider and its network permissions are removed from the merged manifest, and its telemetry events are disabled at run time (see [OCR engine](#ocr-engine)) |
| A dependency adds network access or a background component | `check` runs `checkDebugMergedManifest` and `checkReleaseMergedManifest` in `:app`: the build fails if the merged manifest requests any permission other than `CAMERA` and the app's own `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` (from androidx.core), or declares a provider, service or receiver outside the app's package that is not on an explicit allow-list (`androidx.startup.InitializationProvider`, `androidx.camera.core.impl.MetadataHolderService`, `androidx.profileinstaller.ProfileInstallReceiver`), or an App Startup initialiser not on its allow-list (lifecycle `ProcessLifecycleInitializer`, `ProfileInstallerInitializer`; emoji2's `EmojiCompatInitializer` is removed in the app manifest so it cannot download fonts). The error names each offending entry |

### Legacy app (v0.2.0-alpha and earlier)

The old Paddle-Lite demo wrote every processed frame, with its recognition boxes, to
`DCIM/result.jpg` on shared storage, and logged the recognised text to logcat. Both are removed
in 1.0. The v0.2.0-alpha release has been withdrawn. If you installed it, uninstall it and delete
`DCIM/result.jpg`.

## Model supply chain

```mermaid
flowchart LR
    HF["Hugging Face<br/>PaddlePaddle/*_onnx<br/>URL pinned to commit"] -->|download once| T["Gradle task<br/>fetchOcrModels"]
    T --> S{"SHA-256 matches<br/>value in build script?"}
    S -- no --> FAIL["Build fails"]
    S -- yes --> CACHE["~/.gradle/caches/idcard-ocr-models<br/>(checked again on every use)"] --> GEN["idcard-ppocr/build/generated/ocr-models"] --> AS["Merged into APK assets"]
```

Models are not committed to git, so a model update does not add 20 MB to the history each time.
Updating a model means changing its URL and SHA-256 in one reviewed commit. Details, the
dictionary cross-check and the update steps are in [models.md](models.md).

| File | Source (pinned revision) | Licence |
| ---- | ------------------------ | ------- |
| det `inference.onnx` | `PaddlePaddle/PP-OCRv5_mobile_det_onnx@e6f4fa8` | Apache-2.0 |
| rec `inference.onnx` | `PaddlePaddle/PP-OCRv5_mobile_rec_onnx@ed152b8` | Apache-2.0 |
| `ppocrv5_dict.txt` | `PaddlePaddle/PaddleOCR@v3.8.0` | Apache-2.0 |
| ONNX Runtime | `com.microsoft.onnxruntime:onnxruntime-android:1.32.0` (Maven Central) | MIT |
| OpenCV | `org.opencv:opencv:4.14.0` (Maven Central) | Apache-2.0 |

The licence texts of ONNX Runtime, OpenCV and the PaddleOCR models are assets of
`:idcard-ppocr` (`assets/ppocr/licenses/`); the app shows them, with the AndroidX and Kotlin
notice, on its "Open-source licences" screen, reachable from the scan screen. ONNX Runtime's
`ThirdPartyNotices.txt` (about 330 KB) is vendored unchanged as
`onnxruntime-ThirdPartyNotices.txt`, copied from the `v1.32.0` tag (commit `fab30a4`); its
SHA-256, `d8696258afcf9df7827a5e01d6b6d55ee9b461b4e82020f5f48242deb9cc2270`, is recorded in
`onnxruntime.txt` so the copy can be checked. It is vendored rather than downloaded like the
models because it is text that belongs with the source (anyone redistributing the source gets it
too) and it changes only with an ONNX Runtime upgrade.

## Release build

Release builds of `:app` are shrunk with R8 (`isMinifyEnabled`, `isShrinkResources`). The keep
rules for ONNX Runtime (its JNI code creates Java objects by name, so its small Java API is kept
whole) and OpenCV (classes with native methods, `CvException`) come with `:idcard-ppocr` as
consumer rules. The release is signed with the key given by `KEYSTORE_PATH`,
`KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD` (environment variables or Gradle
properties) when all four are set, otherwise with the debug key; the release workflow checks the
certificate fingerprint, so a debug-signed build cannot be published by mistake.

## Testing

- **JVM unit tests** cover `:idcard-core` (parsing, ID numbers, weighted voting, the layout
  filter with noise lines in the photo, emblem and pattern) and the
  scanner's per-frame logic in `:idcard-scanner`, with hand-written, clearly fictional text (names
  such as 张三, ID numbers with the unassigned region code 99xxxx and a valid checksum). The
  scanner is tested through fake ports: a fake engine returns hand-written `TextLine`s. Its frame
  logic is generic over the image type internally (`ScanPipeline<I>`), because `Bitmap` cannot be
  created in a plain JVM test; `IdCardScanner` instantiates it with `Bitmap`, so no Robolectric is
  needed. `:app` has JVM tests for its pure logic (guide geometry, camera tuning, motion window,
  frame probe, incomplete-scan reasons, the remembered engine factory).
- **JVM unit tests of `:idcard-ppocr`** run the real OpenCV and ONNX Runtime code: the Android
  AARs are replaced on the unit-test classpath by the same releases built for linux-x86_64
  (OpenCV 4.14.0 from JavaCPP Presets, which contains the official `org.opencv` Java API, and the
  desktop `com.microsoft.onnxruntime:onnxruntime:1.32.0`). They cover CTC decoding and the pure
  geometry (corner order, box sorting, resize rounding, batch widths), the DB post-processing
  against PaddleOCR's Python output on synthetic probability maps, the rectifier on generated
  quadrilaterals in perspective on noise, the quality measures on generated bar patterns (sharp,
  blurred, saturated patch, darkened), and an end-to-end run with the real models on rendered
  plain text lines (`tools/render_text_sample.py`). The highgui module of that OpenCV build needs
  GTK, so the tests load `libopencv_java.so` and its dependencies directly, without highgui.
- **End-to-end tests** (`DemoCardEndToEndTest`, instrumented) run the app's pipeline (PP-OCRv5
  engine, OpenCV rectifier with fallback, OpenCV quality gate, `IdCardScanner`) on frames generated
  from both sides of the demo card (dark background, small random rotation and scale, fixed seed):
  the front shows every printed field and flags the invalid ID number but never completes; the back
  completes with its three warnings; `BOTH` mode asks to turn the card after the first side; the
  wrong side is rejected with `TURN_CARD`. Ground truth: `testdata/demo-card/front.json` and
  `back.json`.
- **Instrumented tests** (`:idcard-ppocr:connectedDebugAndroidTest`, run on an arm64 device, not
  in CI) cover what only a device has: `Bitmap` conversion, the native libraries in the APK and
  the assets, with drawn text and a drawn quadrilateral. `DemoCardBenchmarkTest` runs the whole
  engine on the demo card at its source size and at 856 × 540, checks every printed field
  against `testdata/demo-card/front.json` (the ID number must come back as invalid with a
  checksum error), and logs per-stage median and 90th-percentile times for several ONNX Runtime
  settings, line counts on variants generated at test time, and the rec time over 60 runs in a
  row, numbers only (logcat tag `DemoCardBenchmark`). It runs in a blank activity of the test
  APK so the process is in the foreground; on a locked phone the numbers are still much higher
  than in the app, so compare settings, not absolute times.
- The only ID card images in the repository are the two sides of the maintainer-approved
  fictional demo card, `testdata/demo-card/front.png` and `back.png` (see its README), wired into
  the androidTest assets of `:idcard-ppocr` in place, and the screenshots in `docs/images/`. Other test images are generated shapes, probability maps and plain
  text.
- **On-device checks** are done by the maintainer with their own card and images that stay on
  their machine.
