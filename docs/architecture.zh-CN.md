# 架构

[English](architecture.md) | 简体中文

app 如何把相机画面变成中国居民身份证两面的字段，而画面和文字始终不离开手机内存。

> 状态：本文描述 1.1.1。标为 *（计划中）* 的部分尚未实现。识别效果只在一部手机（Pixel 10a，
> Android 17）上用虚构演示证件检查过；真实证件上的准确率尚未测量。

<a id="principles"></a>
## 原则

1. **只离线。** app 没有 `INTERNET` 权限。模型打包在 APK 内。
2. **只在内存。** 画面、识别出的文字和解析出的字段从不写入存储、日志、备份、截图或最近任务
   界面。
3. **只读不写。** app 读取用户手持的证件，不生成、编辑或渲染证件图片，也不做人脸比对或活体
   检测。
4. **供应链可验证。** 每个模型文件和依赖都按版本锁定；模型和处理图像的原生库（ONNX Runtime、
   OpenCV）还按校验和锁定，不匹配则构建失败。

<a id="techniques-used-no-llm"></a>
## 使用的技术（不用大模型）

app 不使用大语言模型、视觉语言模型或其他生成式 AI，也不调用任何云端 AI 服务。每一步都是确定性
算法或小型专用模型：

| 步骤 | 技术 | 类型 |
| ---- | ---- | ---- |
| 查找、矫正并检查证件 | OpenCV：边缘检测、轮廓、多边形拟合、透视变换、Laplacian 清晰度 | 经典计算机视觉，无学习模型 |
| 查找文本行 | PP-OCRv5 mobile 检测（DBNet 类，4.8 MB）+ OpenCV 后处理 | 输出文字概率图的小型卷积网络 |
| 逐行识别 | PP-OCRv5 mobile 识别（16.5 MB），基于固定字符字典做 CTC 解码 | 输出逐字符概率的小型网络；只转写印刷内容，不会添加文字 |
| 文字转为字段 | 手写规则：标签、证件版式、GB 11643 校验位、多帧投票 | 不用机器学习 |

全部在手机上用 ONNX Runtime 和 OpenCV 运行；数据不离开设备。

这与 README 中"源代码借助 AI 编写"的说明是两回事：那说的是代码如何开发，而不是 app 运行什么。

<a id="overview"></a>
## 概览

```mermaid
flowchart LR
    subgraph Device["Android 设备（无网络）"]
        direction LR
        CAM["CameraX<br/>Preview + ImageAnalysis"] --> CROP["裁剪到取景框"]
        CROP --> STEADY{"手机稳定？"}
        STEADY -- "否：提示用户" --> CAM
        STEADY -- 是 --> QUAD["查找证件四角<br/>+ 单应变换到 ID-1 比例<br/>（app：找不到时直接用裁剪图）"]
        QUAD --> GATE{"足够清晰？<br/>字段无反光？"}
        GATE -- "否：提示用户" --> CAM
        GATE -- 是 --> ENG
        subgraph ENG["OcrEngine（ONNX Runtime）"]
            direction TB
            DET["文字检测<br/>PP-OCRv5 mobile det"] --> POST["DB 后处理<br/>（OpenCV）"]
            POST --> WARP["逐行透视裁剪<br/>OpenCV warpPerspective"]
            WARP --> REC["文字识别<br/>PP-OCRv5 mobile rec + CTC"]
        end
        ENG -- "TextLines<br/>文字、置信度、框" --> SIDE["CardSideDetector<br/>+ 丢弃字段区域之外的行"]
        SIDE --> PARSE["IdCardFrontParser<br/>或 IdCardBackParser"]
        PARSE --> VOTE["FrameVoter 或 BackFrameVoter<br/>最近 M 帧中的 N 帧"]
        VOTE -- "完成" --> UI["结果界面<br/>号码打码，FLAG_SECURE"]
    end
    APK[("APK assets<br/>*.onnx + 字典")] -.加载一次.-> ENG
```

<a id="modules-and-packages"></a>
## 模块和包

四个 Gradle 模块，按端口/适配器组织：中间的领域层和用例不知道相机、UI 和 OCR 运行时的存在，
外层模块接入它们的接口。

```mermaid
flowchart BT
    CORE[":idcard-core<br/>Kotlin/JVM，不依赖 Android"]
    SCAN[":idcard-scanner<br/>Android 库：端口 + 用例"]
    PP[":idcard-ppocr<br/>ONNX Runtime + OpenCV 适配器"]
    APP[":app<br/>Compose + CameraX 示例 app"]
    SCAN --> CORE
    PP --> SCAN
    APP --> SCAN
    APP -.-> PP
```

箭头从模块指向它的依赖。每个模块只依赖其下方的模块，因此领域规则不需要 Android 就能测试和复用，
替换 OCR 运行时也不必改动扫描器或解析器。

| 模块 | 类型 | 包 `io.github.blackmesacanteen.idcardocr.` | 公开 API（使用方用到的） |
| ---- | ---- | ------------------------------------------ | ------------------------ |
| `:idcard-core` | Kotlin/JVM 库 | `core.geometry`、`core.ocr`、`core.idcard` | `Point`、`Quad`、`TextLine`；`CardLayout`；`IdNumber`（+ `IdNumberResult`、`IdNumberError`、`InvalidIdNumber`）、`Gender`、`IdCardFront`（+ `ParseWarning`）、`IdCardFrontParser`、`FrameVoter`（+ `VoteResult`、`PartialResult`、`FieldVote`、`CardField`）；国徽面：`IdCardBack`（+ `ValidityPeriod`、`ValidityEnd`、`BackWarning`、`BackField`）、`IdCardBackParser`、`BackFrameVoter`（+ `BackVoteResult`、`BackPartialResult`）；`CardSide`、`CardSideDetector` |
| `:idcard-scanner` | Android 库 | `scanner` | 端口 `OcrEngine`、`CardRectifier`、`FrameQualityGate`、`MotionGate`；默认实现 `PassThroughRectifier`、`AcceptAllGate`、`AlwaysSteady`；装饰器 `FallbackCardRectifier`；用例 `IdCardScanner`，以及 `ScanMode`、`ScanResult`、`ScanProgress`、`FrameQuality`、`FrameHint`、`RectifiedCard` |
| `:idcard-ppocr` | Android 库 | `ppocr` | `PpOcrEngine`（一个 `OcrEngine`：基于 ONNX Runtime 的 PP-OCRv5，另有 `OcrStageTimings`）、`OpenCvCardRectifier`（一个 `CardRectifier`）和 `OpenCvQualityGate`（一个 `FrameQualityGate`） |
| `:app` | Android 应用 | 根包、`scan`、`ui`、`ocr` | 无：这是示例 app。Compose 界面、CameraX 绑定、裁剪到屏幕上的取景框、`ScanViewModel`、引擎工厂（`createOcrEngine`）、开源许可界面 |

- **`:idcard-core`** 只用 Kotlin 标准库和 `java.time`。其中的一切都不可变，或注明为单线程
  （`FrameVoter`、`BackFrameVoter`）；每个值类型都在 `toString()` 中对个人数据打码。`Ethnicity` 和解析器的辅助
  代码是 `internal`。
- **`:idcard-scanner`** 依赖 `:idcard-core`（以 `api` 方式，因为其签名用到核心类型），并因
  `Bitmap` 依赖 Android SDK；不依赖 AndroidX、CameraX、Compose、ONNX Runtime 或 OpenCV。
  `IdCardScanner.process(frame)` 让一帧依次经过运动门 → 矫正 → 质量门 → OCR → 判断卡面 →
  字段区域过滤 → 人像面或国徽面解析器 → 加权投票，返回 `Rejected(hint)`、`InProgress`、
  `SideComplete`（`ScanMode.BOTH` 下读完第一面后）、`Complete(result)`，或在某一面第一个被接受的帧
  之后 15 s（`DEFAULT_TIMEOUT_MILLIS`，构造参数）返回 `TimedOut`。按约定它是单线程的，从不写日志；它拥有自己创建的
  bitmap（矫正后的证件），但从不拥有调用方的帧；KDoc 写明了这些约定。
- **`:idcard-ppocr`** 依赖 `:idcard-scanner`（以 `api` 方式）、ONNX Runtime
  （`com.microsoft.onnxruntime:onnxruntime-android:1.32.0`）和 OpenCV（`org.opencv:opencv:4.14.0`）。
  它自身没有 C++ 代码。流水线本身处理 OpenCV `Mat`，与很薄的 `Bitmap` 适配层分开，因此全部可在
  JVM 单元测试中运行（见[测试](#testing)）。
- **`:app`** 保留所有依赖相机或屏幕的部分：取景框几何（`CardGuide`）和对它的裁剪留在这里，因为
  它们描述的是用户看到的内容。矫正器随后在裁剪图中查找证件。

<a id="plugging-in-your-own-ocr-engine"></a>
### 接入自己的 OCR 引擎

实现端口并交给用例，其余不变：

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

引擎须遵守 `OcrEngine` 约定：在同一个后台线程上被调用，只在调用期间读取图像（不回收、不保留
引用），返回的框使用图像的像素坐标，帧和文字只留在内存中（不存储、不写日志、不联网）。
`CardRectifier`、`FrameQualityGate` 或 `MotionGate` 同样通过构造函数接入。

<a id="public-api-discipline"></a>
### 公开 API 约束

三个库模块都用 `explicitApi()` 编译：除非使用方需要，声明一律为 `internal`；每个公开声明都有
KDoc，包括其线程和所有权约定。公开 API 导出到已提交的文件 `idcard-core/api/idcard-core.api` 和
`idcard-scanner/api/idcard-scanner.api`，编译出的 API 与之不符时 `./gradlew check` 失败
（`checkKotlinAbi`）。有意修改 API 后，运行 `./gradlew updateKotlinAbi`，把更新后的导出文件和
改动一起提交，让审查能看到。

`:idcard-core` 使用 Kotlin 内置的 ABI 校验（`kotlin { abiValidation() }`）。使用 AGP 内置的
Kotlin 时，Kotlin 2.4.21 会为 Android 库注册这些任务，却不把编译出的类交给它们，因此
`:idcard-scanner` 和 `:idcard-ppocr` 改为在 release 类上注册独立 binary-compatibility-validator
的公开任务类型，任务名和导出格式相同（详见 `idcard-scanner/build.gradle.kts`）。`:idcard-ppocr`
的导出文件是 `idcard-ppocr/api/idcard-ppocr.api`。

以下规则保证后续版本二进制兼容，依据 Kotlin 的
[库作者向后兼容指南](https://kotlinlang.org/docs/api-guidelines-backward-compatibility.html)：

- **公开 API 中不用 data class**（"Avoid using data classes in your API"）：增加属性会改变构造
  函数和 `copy`，调整顺序会改变 `componentN`。值类型是普通类，手写 `equals`、`hashCode` 和
  `toString`（凡可能出现识别数据的地方都打码）；没有 `copy`，也不能解构。
- **已发布的函数和构造函数不加新参数**（"Avoid adding arguments to existing API functions"）。
  要增加可选参数，保留旧签名作为重载，或使用 `@IntroducedAt`（Kotlin 2.4 起为实验特性）。不用
  `@JvmOverloads`：这些库以 Kotlin 为主，生成的每个重载都会成为需要维护的 API，而且指南指出它
  不能为 Kotlin 调用方保持兼容（它也不能与 `@IntroducedAt` 同时使用）。Java 调用方需传入全部参数。
- **调优用的默认值不是公开常量。** 公开的 `const val` 会被复制进调用方的字节码，重新调整的默认值
  到不了之前编译的代码。`PpOcrEngine`、`OpenCvCardRectifier` 和 `OpenCvQualityGate` 的默认值是
  `internal`，并写在参数说明中；`FrameVoter.DEFAULT_REQUIRED`/`DEFAULT_WINDOW` 和
  `IdCardScanner.DEFAULT_TIMEOUT_MILLIS` 仍为公开，因为其他模块和 app 用到它们。

<a id="publishing"></a>
### 发布

三个库按发布标签在 [JitPack](https://docs.jitpack.io/building/) 上发布（`jitpack.yml` 用 JDK 21
运行 `./gradlew publishToMavenLocal`）。坐标：
`com.github.Blackmesa-Canteen.android_offline_ocr_on_id_card:<module>:<tag>`；JitPack 的多模块
约定是 `com.github.User.Repo:Module:Tag`。在 JitPack 上版本号就是标签（`VERSION`），其他情况下为
`VERSION_NAME`。`:idcard-core` 发布 jar 和源码 jar（其 javadoc jar 为空：KDoc 在源码 jar 中）；两个 Android 模块发布 release
AAR 和源码。每个 POM 把内层的下一个模块列为 compile 依赖，ONNX Runtime 和 OpenCV 是
`:idcard-ppocr` 的 runtime 依赖。`:idcard-ppocr` 的 AAR 包含模型、`consumer-rules.pro`（ONNX
Runtime 和 OpenCV 的 R8 keep 规则）以及移除 ONNX Runtime 遥测 provider 和网络权限的 manifest，
依赖它的 app 会继承这三者。

<a id="conventions"></a>
### 约定

代码注释和 KDoc 双语：先英文，后含义相同的简体中文。

<a id="one-frame-step-by-step"></a>
## 一帧的处理过程

```mermaid
sequenceDiagram
    autonumber
    participant C as CameraX 分析线程（ScanViewModel）
    participant S as IdCardScanner
    participant G as MotionGate、CardRectifier、FrameQualityGate
    participant E as OcrEngine
    participant P as CardSideDetector、解析器、投票器
    participant UI as Compose UI

    C->>C: ImageProxy → Bitmap，旋转，裁剪到取景框，imageProxy.close()
    C->>S: process(crop)
    S->>G: isSteady(), rectify(crop), check(card)
    opt 手机在移动、无证件，或帧被拒
        S-->>C: Rejected(hint)
        C->>UI: 显示提示（保持稳定、倾斜以避免反光）
    end
    S->>E: recognize(card)
    E->>E: det → 框 → 排序 → 裁剪 → rec
    E-->>S: 文本行（TextLine）
    S->>S: 矫正后的证件若是新 bitmap 则回收
    S->>P: 由标签判断卡面
    opt 所示卡面已经读完
        S-->>C: Rejected(TURN_CARD)
        C->>UI: 显示提示（翻转证件）
    end
    S->>S: 若已矫正，丢弃该卡面字段区域之外的行
    S->>P: 人像面或国徽面解析器，再交给对应的投票器（weight = sharpness）
    S-->>C: InProgress、SideComplete、Complete 或 TimedOut
    C->>C: crop.recycle()
    alt Complete 或 TimedOut
        C->>UI: 显示结果（仅在内存中），身份号码在点按前打码
        Note over C,UI: 显示结果期间相机解除绑定
    else SideComplete
        C->>UI: 提示扫描另一面
    else InProgress
        C->>UI: 更新进度
    end
```

第一帧被接受后，每次调用还会检查是否超时（默认每面 15 秒，帧被拒绝时也检查），超时则返回
`TimedOut` 及目前已读到的内容。

`ImageAnalysis` 使用 `STRATEGY_KEEP_ONLY_LATEST`，慢手机会丢帧而不是排队。扫描器（连同引擎）在
分析线程上创建一次，ViewModel 被清除时在该线程上关闭。

<a id="ocr-engine"></a>
## OCR 引擎

`PpOcrEngine` 逐步遵循 PaddleOCR v3.8.0 的推理流水线（`tools/infer/predict_system.py`），使用
ONNX Runtime 和 OpenCV 的 Java API。每一步的 KDoc 都注明了它移植的 PaddleOCR（或 PaddleX v3.8.0）
文件和函数。

| 阶段 | 模型/代码 | 参数 | PaddleOCR 出处 |
| ---- | --------- | ---- | -------------- |
| Bitmap → 图像 | OpenCV `bitmapToMat`，RGBA → BGR | BGR，因为模型是用 `cv2.imread` 读入的图像训练的（`inference.yml` 中的 `img_mode: BGR`） | — |
| 检测输入 | OpenCV `resize`（双线性） | `limit_type` max，`limit_side_len` 960；边长取整到 32 的倍数（与 Python 一样，.5 向偶数取整）；`x / 255`，按 BGR 通道做 ImageNet 均值/标准差归一化，NCHW | `DetResizeForTest`、`NormalizeImage`、`ToCHWImage`（`ppocr/data/imaug/operators.py`），配置同 `tools/infer/predict_det.py` |
| 检测 | `PP-OCRv5_mobile_det`（4.8 MB） | — | — |
| DB 后处理 | OpenCV，`DbPostProcess` | `thresh` 0.3，`box_thresh` 0.6，`unclip_ratio` 1.5，`max_candidates` 1000，`min_size` 3，评分模式 fast，不膨胀 | `DBPostProcess.boxes_from_bitmap`、`get_mini_boxes`、`box_score_fast`、`unclip`（`ppocr/postprocess/db_postprocess.py`） |
| 框过滤 | `filter_tag_det_res` | 角点按顺时针排序，裁到图像范围内，丢弃有一边 ≤ 3 px 的框 | `tools/infer/predict_det.py` |
| 排序 | `sorted_boxes` | 按左上角 (y, x) 排序；垂直间距小于 10 px 的框从左到右排 | `tools/infer/predict_system.py` |
| 行裁剪 | OpenCV `getPerspectiveTransform` + `warpPerspective` | 双三次插值，边界复制；高/宽 ≥ 1.5 时逆时针旋转 90° | `get_rotate_crop_image`（`tools/infer/utility.py`） |
| 识别输入 | OpenCV `resize`（双线性） | 高 48，保持宽高比，`(x / 255 − 0.5) / 0.5`，右侧补零；行按宽高比排序，每批 6 行，补齐到 `int(48 × max(320 / 48, widest w/h))`，最多 3200（PaddleX `max_imgW`） | `TextRecognizer.__call__`、`resize_norm_img`（`tools/infer/predict_rec.py`）；`OCRReisizeNormImg`（PaddleX） |
| 识别 | `PP-OCRv5_mobile_rec`（16.5 MB） | — | — |
| CTC 解码 | `CtcDecoder` | 贪心：每步取 argmax，合并重复，丢弃 blank (0)；字典顺序，末尾追加空格；置信度 = 保留步最大概率的均值 | `BaseRecLabelDecode`、`CTCLabelDecode`（`ppocr/postprocess/rec_postprocess.py`） |
| 结果 | `TextLine` | 丢弃置信度 < 0.5（`drop_score`）或文字为空的行；框使用输入 bitmap 的像素坐标，从左上角起顺时针 | `TextSystem.__call__` |

ONNX Runtime 在 CPU 上运行：每个会话 4 个 intra-op 线程、1 个 inter-op 线程，顺序执行，开启全部
图优化（`ALL_OPT`）。创建引擎时（在分析线程上）两个模型都从 APK 的 assets 按字节读入，两个会话
都在 `close()` 中关闭。OpenCV 的原生库每个进程用 `OpenCVLoader.initLocal()` 加载一次。
`PpOcrEngine.lastTimings` 报告上一次调用的 det、后处理（含排序和逐行裁剪）和 rec 耗时，以及识别器的工作量（检测到和
返回的行数、批数、补齐后输入的总宽度），只有数字；app 的 debug 构建会把这些数字连同矫正、质量门和
解析耗时写入日志，每秒最多一次（日志标签 `ScanTimings`）。

**执行提供程序。** 未使用 XNNPACK（`SessionOptions.addXnnpack`，`onnxruntime-android` 1.32.0 中
已有；按 ONNX Runtime 的
[XNNPACK EP 页面](https://onnxruntime.ai/docs/execution-providers/Xnnpack-ExecutionProvider.html)
的建议配置：XNNPACK `intra_op_num_threads`、ORT 线程池 1、不自旋）。在 Pixel 10a（Android 17）上，
XNNPACK 下识别模型在 `OrtSession.run` 内触发 SIGSEGV，进程崩溃，输入全为零时也一样；原生崩溃无法
捕获，所以"添加提供程序抛异常就回退到 CPU"防不住它。检测能运行，但比 CPU 提供程序慢 1.1–2.5 倍
（`DemoCardBenchmarkTest` 和一个裸会话探测）。基准测试保留了一个内部的仅检测开关，以便升级
ONNX Runtime 后重新测量。

**识别开销。** 分批方式同 PaddleOCR：行按宽高比排序，每批 6 行，每批补齐到其中最宽的行，且至少
320 px。在演示证件（856 × 540）上，检测找到 12 行，没有一行被 `drop_score` 丢弃，因此这里没有背景
误检；共 2 批，补齐后总宽度约 4 900 px。识别器的输出是 批 × 步 × 18 385 类（满批约 1500 万个
float）；ONNX Runtime 的 `getFloatBuffer` 已经返回一份拷贝，而流水线原先在 CTC 解码前又把它拷进
一个新数组。第二次拷贝已去掉（解码直接读缓冲区的底层数组），但只省了约 6 %：在基准测试的可调试
进程中，拷贝和解码（每步在 18 385 类上做 argmax，Kotlin 实现）占 1.6–1.9 s 识别时间中的约
700 ms，模型本身 0.9–1.1 s。app 的 debug 构建同样可调试，所以其耗时高估了 Kotlin 步骤；release
构建中的"调试信息"也显示同样的耗时。对同一输入连续运行 60 次，识别和检测耗时都上升约 10 %
（发热），所以重复运行解释不了 app 中从 140 ms 升到 1 s；识别耗时取决于行的数量和宽度（耗时行中的
`recWidth`）。

**检测尺寸。** 矫正后的证件为 856 × 540，因此检测器输入为 864 × 544，证件不缩放。在 `max`/960
（`tools/infer/utility.py` 的默认值）下，直接传入的较大图像会被缩小，从而限制开销；PaddleX 流水线
的默认值（`min`/64）对矫正后的证件同样得到 864 × 544。

**Unclip。** PaddleOCR 用 pyclipper 的圆角连接多边形偏移来扩大每个框。对精确矩形而言，这等同于把
矩形每边扩大 D（偏移结果是圆角矩形，其最小面积外接矩形就是该矩形），最初的实现就是这样做的。但
pyclipper 用整数运算：它截断框的浮点角点，并对偏移后的顶点取整；在等价性测试的一个旋转框上，解析
版本与 PaddleOCR 的框只有 IoU 0.947。因此 `ClipperRoundOffset` 移植了 pyclipper 在这次调用中执行的
几个 Clipper 6.4.2 函数（Boost Software License，声明见源文件），作用于截断后的角点，再像
PaddleOCR 一样对结果取 OpenCV 的 `minAreaRect`。Clipper 最后的求并步骤被省略：它不会改变凸包，而
`minAreaRect` 只取决于凸包。

与 PaddleOCR 的差异及原因：

- 没有文本行方向分类器：证件已矫正，文本行是正的。
- `drop_score` 0.5 是 PaddleOCR `tools/infer` 的默认值；PaddleX 的 OCR 流水线保留所有行
  （`text_rec_score_thresh` 0.0）。两种情况下都丢弃文字为空的行，因为它们对解析器没有用。
- 识别批次按宽高比稳定排序组成（NumPy 的 `argsort` 不稳定；相等时只影响哪些行分在同一批）。
- PaddleX 的宽度上限 3200 按批应用；更宽的行会像 PaddleX 一样被压缩。在证件上从不会达到。

为什么选这套技术栈：ONNX Runtime（MIT）仍在维护并发布到 Maven Central，而旧 app 用的 Paddle-Lite
已不再维护。图像处理通过 Java API 使用 OpenCV 4.14.0（Apache-2.0，Maven Central 上的官方
`org.opencv:opencv`）。这样得到经过充分测试的实现，以及与 PaddleOCR 参考代码所调用的相同函数，
代价是 arm64 上约 26 MB 原生代码（OpenCV 含 `libc++_shared`）加 36 MB（ONNX Runtime），未计 APK
压缩。app 自身没有 C++ 代码，不需要 NDK。只发布 `arm64-v8a`。

**ONNX Runtime 遥测。** `onnxruntime-android` 1.32.0 声明了 `INTERNET` 和
`ACCESS_NETWORK_STATE` 权限，以及一个 content provider `ai.onnxruntime.TelemetryInitializer`，
它在 app 启动时启动 Microsoft 的遥测客户端（读取 `android_id` 等设备信息并通过 HTTP 发送）。遥测被
四层拦截：

1. `:idcard-ppocr` 的 manifest 移除该 provider 和这两项权限（`tools:node="remove"`），因此所有
   使用该库的 app 中都没有它们；`:app` 也移除了 `INTERNET`。
2. 没有 `INTERNET`，系统拒绝为 app 打开 socket。
3. `PpOcrPipeline` 调用 `OrtEnvironment.setTelemetry(false)`（ONNX Runtime 的
   `DisableTelemetryEvents`）；调用失败时忽略失败，只在日志中记录异常类名。
4. `:app` 的 `check` 校验每个变体合并后的 manifest（见
   [隐私和安全措施](#privacy-and-security-controls)）。

没有该 provider 时，原生库是否仍会尝试调用 Java 客户端，尚未在设备上检查；没有网络权限，它也无法
发送。

PP-OCRv6 small 是可直接替换进同一流水线的候选。切换之前会先在本地测试图像上评估。

检查：

- **等价性**（已完成）：在三张合成概率图上（证件大小的图上接近水平的行；旋转的行和椭圆；细线；
  均加噪声，并放大和缩小），Kotlin DB 后处理返回的框与 PaddleOCR Python 版 `DBPostProcess`
  （内置于 `tools/db_postprocess_reference.py`，用 OpenCV 4.14.0、pyclipper 1.4.0 运行）相同：
  61 个框，每个框 IoU 1.0、得分相同（`DbPostProcessEquivalenceTest`）。这些图是生成的图形，不是
  图片。
- **冒烟测试**（已完成，JVM）：使用真实模型的整条流水线能读出渲染的纯文本行
  （`PpOcrPipelineTest`）。中文与拉丁文字之间的空格不能可靠识别。
- **旧版预处理**：0.x app 在 OCR 前去除证件底纹（绿色通道、Otsu 阈值、开运算、膨胀后的文字掩码；
  见 git 历史中的 `pipeline.cc`）。1.0 不再使用。在 MIDV-500 证件上，Otsu 使 PP-OCRv2 的错误率在
  模板上从 0.052 升到 0.102，在质量好的视频帧上从 0.084 升到 0.286，作者建议不要对视频采集的证件
  使用 Otsu（Sánchez-Rivero et al., Computer Optics 47(4), 2023,
  DOI 10.18287/2412-6179-CO-1207，表 1 和表 4）。该研究测试的是 PP-OCRv2 而非 v5，所以在本地
  [评估](#evaluation)中把旧预处理作为对照运行（前端 C）：它让 PP-OCRv5 明显变差，因此继续弃用。
  它原本要达到的目的（忽略底纹）改由矫正证件、只保留已知字段区域内的框来实现。
- **手机上的速度和准确率**：`DemoCardBenchmarkTest`（插桩测试，`:idcard-ppocr`）在演示证件上运行
  引擎，并对照其真值核对印刷字段；见[测试](#testing)。真实证件上的准确率只由维护者检查。

<a id="card-rectification"></a>
## 证件矫正

`OpenCvCardRectifier` 用常见的文档扫描流程（例如 Rosebrock, PyImageSearch, 2014）在取景框裁剪图中
查找证件：灰度 → 5 × 5 高斯模糊 → Canny（50, 150；Canny, IEEE TPAMI 1986）→ 一次 3 × 3 膨胀 →
外轮廓（`findContours`，Suzuki and Abe, 1985）→ 取其凸包，最大的 5 个优先 → 对凸包做
`approxPolyDP`（Douglas–Peucker，ε = 周长的 2 %）→ 取第一个覆盖裁剪图至少 5 %、长边/短边在
1.25–2.0 之间（ID-1 为 85.6 : 54 ≈ 1.59）的凸四边形 → 角点按绕中心的角度排序，长边作宽 →
`warpPerspective`（双三次）到 856 × 540。边缘在长边不超过 960 px 的副本上查找。这些参数来自
[评估](#evaluation)（证据有限）。

在浅色背景上，按凸包面积排序很关键：浅色桌面上浅色证件的轮廓是断开的，它自身的轮廓面积很小，而
凸包才是整张证件。即便如此，浅色背景上找到证件的比例仍远低于深色背景。因此 app 用
`FallbackCardRectifier`（`:idcard-scanner`）包装矫正器：找不到证件轮廓时，直接读取取景框裁剪图
本身（`PassThroughRectifier`），识别效果与矫正后的证件相近，只是证件在平面内旋转时除外。不带回退
使用的矫正器仍会让扫描器报告"无证件"。

856 × 540 即证件每毫米 10 px：最小的字约 25–30 px，接近识别器 48 px 的输入高度，检测器输入保持
864 × 544。

证件四边必须在矫正器拿到的图像内可见。用户把证件正好对齐屏幕上的取景框时，证件边缘就落在取景框
边框上，所以 `ScanViewModel` 裁剪的是四边各外扩取景框宽、高 8 % 的区域（`CardGuide.CROP_MARGIN`，
限制在相机帧内）。这样证件约占裁剪图的 74 %。

如果引擎无法创建（模型或原生库加载失败），`ScanViewModel` 会记住这次失败，而不是每帧重试，并显示
"无法加载 OCR 模型。"和"重试"按钮。

<a id="evaluation"></a>
### 评估

本地评估（`tools/eval`，见 [tools/eval/README.md](../tools/eval/README.md)（英文））用 Python 运行
同一流水线，覆盖**一张**虚构演示证件的 300 个拍摄条件变体（位置、缩放、倾斜、旋转、背景、模糊、
噪声、曝光、色温、反光、JPEG）。证件文字从未被编辑。证据有限：只有一张源图、合成增强、没有真机。
前端：**A** 原始帧，**B** 矫正后的证件（856 × 540），**C** B 加上 0.x app 的二值化。

逐字段完全匹配，占变体的百分比：

| 前端 | 姓名 | 性别 | 民族 | 出生日期 | 住址 | 身份证号 |
| ---- | ---: | ---: | ---: | -------: | ---: | -------: |
| A 原始帧 | 86 | 73 | 79 | 82 | 52 | 90 |
| B 矫正 | 87 | 79 | 81 | 84 | 59 | 91 |
| C 矫正 + 旧版二值化 | 1 | 1 | 0 | 0 | 0 | 59 |

结论，以及代码如何应用：

- **矫正**总体与原始帧相当，证件在平面内旋转时好得多：12–35° 时原始帧的字符错误率为 0.34–0.42，
  矫正后为 0。因此能矫正就矫正。
- **查找证件**在深色背景上成功率为 83–91 %，在浅色背景上只有 34–39 %（边缘断开；最大轮廓不是
  证件）。改按凸包面积而非轮廓面积排序候选，总体成功率从 60 % 升到 68 %。因此采用凸包排序，并回退
  到未矫正的裁剪图（`FallbackCardRectifier`）。
- **矫正器参数**由参数扫描选出：工作长边 960，高斯 5 × 5，Canny 50/150，一次 3 × 3 膨胀，
  ε = 0.02 × 周长，按凸包面积排序，宽高比 1.25–2.0，最小面积为帧的 5 %。
- **清晰度**：856 × 540 灰度证件的 Laplacian 方差，在识别错误的帧上中位数为 14，在识别正确的帧上
  为 34；在 30 附近截断可保留 70 % 的帧，其中 96 % 识别正确。质量门低于 25 时拒绝，从 150 起给满
  投票权重。绝对值取决于源图尺度和相机，必须在设备上重新校准。
- **分辨率**：证件在帧中窄于约 420 px 时识别变差，从 600 px 起正常。竖屏 1280 × 720 下，取景框使
  证件约 650 px 宽，所以 app 分析 1280 × 720 的帧（预览保持 1920 × 1080）。
- **旧版二值化**（C，逐行移植自 0.x 的 `pipeline.cc`）危害很大：在其 Otsu 文字掩码之后，绿色通道上
  的固定阈值 100 会抹掉绿色通道值约 85–125 的字段文字。这与 Sánchez-Rivero et al.（Computer Optics
  47(4), 2023）的结论一致：他们发现 Otsu 二值化对视频采集的证件有害。不使用。

**版面过滤和 CLAHE**（同一工具、同一随机种子的后一次运行；B 与上表最多相差 5 个百分点，请在本表内
比较）。逐字段完全匹配，占 300 个变体的百分比，以及六个字段的平均字符错误率：

| 前端 | 姓名 | 性别 | 民族 | 出生日期 | 住址 | 身份证号 | 六项 | CER |
| ---- | ---: | ---: | ---: | -------: | ---: | -------: | ---: | --: |
| B 矫正 | 87.7 | 78.7 | 82.7 | 81.7 | 64.0 | 91.0 | 80.9 | 0.122 |
| B + 版面过滤 | 87.7 | 78.7 | 82.7 | 81.7 | 64.0 | 91.0 | 80.9 | 0.122 |
| D = B + CLAHE | 85.7 | 76.7 | 81.0 | 80.7 | 56.7 | 89.7 | 78.4 | 0.135 |

按曝光分组，B → D，六个字段的完全匹配率（身份证号）：曝光不变（n = 259）83.0 → 80.0 %
（91 → 90 %）；偏暗 1 级（n = 4）91.7 → 87.5 %（100 → 100 %），2 级（n = 7）78.6 → 73.8 %
（100 → 86 %），3 级（n = 8）85.4 → 89.6 %（100 → 100 %）；偏亮 1–3 级（n = 11、6、5）
81.8 → 81.8、27.8 → 36.1、23.3 → 20.0 %。只在图像平均灰度低于阈值（70、90、110 或 130；质量门在
50 以下拒绝）时使用 D，这些帧的身份证号从未好于 B（89 对 89、87 对 93、83 对 94、87 对 96 %），
且每个阈值下错误率都升高；唯一的提升是阈值 70 以下六个字段的完全匹配率（64.8 对 61.1 %，n = 9）。

- **版面过滤**：在这些变体上没有变化（没有丢弃任何行）；为何仍然使用、为何放在识别之后，见
  [证件版式](#card-layout)。
- **CLAHE** 对偏暗的帧没有明显帮助，对其他帧有害（住址 64.0 → 56.7 %），因此不放进 app；决策规则是
  只有在它帮助偏暗的帧且不损害其他帧时才启用。合成的偏暗变体是干净扫描图的调暗副本，未覆盖真实低光
  帧（噪声、运动模糊）。

<a id="id-card-parsing"></a>
## 身份证解析

```mermaid
flowchart TD
    L["TextLines"] --> R["按框的 y 中心分行"]
    R --> ID["先按内容找身份证号（不需要标签）：<br/>最下方连续 15 个及以上类似数字的字符，<br/>仅当修复后通过 GB 11643 校验位时才修复 OCR 形近字（O→0、I→1、…）"]
    ID --> LB{"该行有标签？<br/>姓名 性别 民族 出生 住址"}
    LB -- 是 --> F["值 = 标签框的其余部分<br/>或该行的下一个框"]
    LB -- 否 --> G["回退：性别行上方一行作为姓名，<br/>性别行上 族 之后的文字作为民族"]
    F --> ADDR["住址 = 从 住址 往下到身份证号行<br/>（或 公民身份号码 标签）之间、照片左侧最多 4 行"]
    G --> ADDR
    ADDR --> X["交叉校验：号码中的出生日期和性别<br/>与印刷字段对比 → 警告"]
    X --> OUT["IdCardFront"]
```

`FrameVoter` 保留最近 M 个解析结果（默认 5），同一值在其中 N 个（默认 3）出现时视该字段为稳定。
姓名、民族、住址和校验位正确的身份证号全部稳定时，扫描完成。每帧带一个 0..1 的权重，即质量门给出
的 `FrameQuality.sharpness`：读出某值的帧的权重之和达到 N 时该值稳定，因此权重全为 1.0 时就是普通
的 M 取 N；又因为权重不超过 1.0，一个值至少需要 N 帧。按对焦程度加权融合逐帧结果，使 MIDV-500 上的
平均误差从 0.0634（不加权）降到 0.0510（Petrova, Bulatov, Arlazarov, ICMV 2019,
arXiv 1911.12028）。清晰度由 OpenCV 质量门提供。

扫描过程中，`VoteResult.partial`（一个 `PartialResult`）给出每个字段当前领先的值，无论是否稳定，
并附其得票占比（读出它的帧的权重占窗口总权重的比例），因此扫描界面能显示正在读到的内容：稳定的值
标 ✓，领先的值标 …。未通过校验的类身份证号文字保存为 `IdCardFront.invalidIdNumber`
（`InvalidIdNumber`：文字和第一个失败的检查 `IdNumberError`），并按权重与有效读数竞争，因此界面能
显示"校验位不符"或"出生日期无效"。如果从第一个被接受的帧起 15 s 内没有得到完整结果，
`IdCardScanner` 返回 `TimedOut`，附部分结果和缺失的字段，app 以"扫描未完成"显示结果界面并列出原因
（无效的身份证号及原因、读数不一致或未读到的字段、无证件、最后一帧被拒的原因）。超时在扫描器中用
`System.nanoTime` 计时，在单元测试中用注入的时钟。

<a id="back-side-and-scan-modes"></a>
### 国徽面和扫描模式

国徽面印有签发机关和有效期限（两个日期，或起始日期加"长期"）。`IdCardBackParser` 从带相应标签的
行读取各字段，不论 OCR 把标签和值返回为一个框还是两个；找不到时回退到看起来像该值的无标签行（以
公安局或分局结尾的机关名、日期区间），并容忍识别错误的日期分隔符。它按《居民身份证法》第五条检查
有效期限（5、10 或 20 年，或长期），对其他时长、起始日期早于 1984 年（首次签发年份）或在未来、
以及已过期的证件报告 `BackWarning`；从不因警告丢弃字段。`BackFrameVoter` 对国徽面投票的规则与
`FrameVoter` 对人像面相同（它使用内部的 `VoteWindow`；`FrameVoter` 有自己等效的窗口）。

`IdCardScanner` 接受一个 `ScanMode`：`FRONT`（默认）、`BACK` 或 `BOTH`。每帧交给
`CardSideDetector` 判定的那一面，判定依据是统计每面印刷标签的数量；没有标签的帧算作仍需要的那一面
（人像面优先），显示已完成或不需要的一面的帧会被拒绝，提示 `FrameHint.TURN_CARD`。在 `BOTH` 模式
下，两面之间会返回 `ScanProgress.SideComplete`，超时对第二面重新计时，`Complete` 携带包含两面的
`ScanResult`。app 以 `BOTH` 模式扫描，人像面和国徽面顺序不限。

<a id="card-layout"></a>
### 证件版式

矫正后证件版式固定，因此 `CardLayout`（`:idcard-core`）按文本框中心（以证件宽高的比例表示）把每一行
分配到字段区域，`IdCardScanner` 在解析前丢弃该帧所计入那一面所有区域之外的行（底纹、照片、国徽）。
只有矫正器找到了证件（`RectifiedCard.corners` 不为空）时才这样做；回退传下来的裁剪图整体解析。
卡面判断仍使用所有行。

| 面 | 区域（左、上、右、下） |
| -- | ---------------------- |
| 人像面 | 姓名 0.02、0.05、0.64、0.22；性别和民族 …、0.34；出生 …、0.47；住址 …、0.77（均在照片左侧）；身份号码 0.02、0.77、0.98、0.97 |
| 国徽面 | 标题（中华人民共和国、居民身份证）0.28、0.03、0.98、0.45；签发机关 0.18、0.62、0.98、0.785；有效期限 …、0.97 |

这些区域是在 856 × 540 的演示证件两面上，根据 PP-OCRv5 检测到的框测得的
（`tools/eval/run.sh layout.py`）：人像面各行框中心的 y ≈ 0.16、0.28、0.40、0.53 和 0.62（第三行
住址约在 0.71），身份号码行 0.85；标签中心 x ≈ 0.13，值的中心最远到 0.40，照片从 x ≈ 0.65 起
（y ≈ 0.13–0.71）；国徽面标题位于 y ≈ 0.13 和 0.33，在国徽（x ≈ 0.05–0.22）右侧，签发机关 0.72，
有效期限 0.85。相邻行在两行中心的中点处分界；外边缘距最外侧的中心至少为宽度和高度的 0.1，大于
矫正器允许的角点误差（对角线的 3 %）。只有一张虚构证件：真实证件的版式由维护者检查。

效果见[评估](#evaluation)（前端 B_layout；证据有限：一张虚构证件、合成变体）：在 300 个人像面
变体中矫正器找到证件的 217 个上，过滤没有丢弃任何行，因此逐字段完全匹配率与 B 相同。只识别中心落在
任一面某个区域内的框——这是识别前过滤所能做的全部（卡面要从识别出的标签才能得知）——也不会跳过
任何框（两者每个变体都是 9.5 个框），所以不会节省识别时间。因此过滤放在识别之后，无需改动
`OcrEngine` 端口。演示证件的照片和底纹上没有误检；过滤是为会产生误检的证件和光照准备的防护，由使用
手写文本行的单元测试覆盖（例如身份号码行无法读取、解析器无法自行定位照片时，照片中的噪声并入姓名行和
住址行）。

被矫正成上下颠倒的证件读不出有用的内容：没有文本行方向模型，其文本行无法被识别为文字，过滤只会
保留碰巧落在区域内的少数几行。投票器只会等待正立的帧。

<a id="frame-quality"></a>
### 帧质量

`OpenCvQualityGate` 按以下顺序检查矫正后的证件：

| 检查 | 方法 | 默认值（需在真机上调整） | 依据 |
| ---- | ---- | ------------------------ | ---- |
| 太暗 | 平均灰度 | 低于 50/255 时拒绝 | 无需 |
| 反光 | 整张证件上 R、G、B 都 ≥ 250 的像素占比；提示用户倾斜证件 | 超过 2 % 时拒绝（在 856 × 540 上约 96 × 96 px） | 未找到已发表的评估；待在本地图像上调整 |
| 清晰度 | 灰度证件上 3 × 3 Laplacian 的方差 | 低于 25 时拒绝；投票权重 = 方差 / 150，最大 1 | Pech-Pacheco et al., ICPR 2000; Pertuz et al., Pattern Recognition 2013；[评估](#evaluation) |
| 分辨率 | app 为 `ImageAnalysis` 请求 1280 × 720（不可用时取最接近的较低分辨率，再取较高分辨率），而不是 CameraX 默认的 640 × 480 | 竖屏时证件约 650 px 宽 | [评估](#evaluation)：低于约 420 px 时变差，从 600 px 起正常 |
| 低光对比度（CLAHE） | 不使用 | — | [评估](#evaluation)：对 L 通道做 CLAHE（clip 2.0，8 × 8 分块）使六个字段的完全匹配率从 80.9 % 降到 78.4 %；在偏暗的帧上只对最暗一级（n = 8）有帮助，对其余各级有害。未评估 gamma 校正 |
| 运动 | `MotionGate` 端口，在矫正器之前询问；app 的 `MotionMonitor` 以 `SENSOR_DELAY_GAME` 读取陀螺仪（没有陀螺仪时用加速度计），无需权限，只在扫描界面启动期间注册；若最近 150 ms 内角速度超过 0.35 rad/s（加速度计：线加速度超过 0.8 m/s²），就跳过该帧并提示"保持稳定" | 0.35 rad/s（约 20°/s）或 0.8 m/s²，150 ms；未调整 | [评估](#evaluation)：运动模糊在严重度 2–3 时使字符错误率升到 0.36–0.75 |
| 曝光和防抖 | 在预览和分析上用 Camera2 互操作：从相机支持的范围中选固定 30 fps 的 `CONTROL_AE_TARGET_FPS_RANGE`（没有时选高于 30 的最低固定范围，再没有则选下限不超过 30 且最高的范围）（曝光上限约 33 ms；"太暗"时建议打开手电筒），相机列出光学防抖时启用。视频防抖保持关闭：它会裁剪和平移帧，分析帧就不再与取景框对应 | — | — |
| 对焦和测光 | 对分析帧中的取景框区域执行 `FocusMeteringAction`（AF + AE，不自动取消），每 5 s 及点按时重复 | — | — |

为什么运动检查是扫描器的端口，而不是 app 在 `process` 之前做的检查：这样被跳过的帧和模糊帧走同一条
`Rejected(HOLD_STILL)` 路径，仍计入超时，库的其他使用者也有同样的接入点，传感器代码留在 app 中
（扫描器只知道 `isSteady()`）。

阈值是构造参数。清晰度默认值来自[评估](#evaluation)；太暗和反光的默认值是未经调整的初始值。
Laplacian 方差取决于图像尺寸、内容和相机的图像处理，所以全部阈值都必须在真机上重新校准。回退把
未矫正的裁剪图传下去时，质量门测量的是这张裁剪图，其尺度与测定清晰度值所用的 856 × 540 证件不同。

<a id="privacy-and-security-controls"></a>
## 隐私和安全措施

| 风险 | 措施 |
| ---- | ---- |
| 数据发出设备 | 无 `INTERNET` 权限；无统计或崩溃上报 SDK |
| 图像或文字留在存储中 | 无存储权限；识别内容不写入文件或偏好设置；每帧处理后回收 bitmap。唯一保存的数据是一项界面设置：是否打开"调试信息"（私有 `SharedPreferences`，不备份） |
| logcat 中的文字 | 识别出的文字、身份证号、姓名和住址从不写入日志，debug 构建也一样 |
| 调试叠加层 | 扫描界面的"调试信息"（所有构建类型，默认关闭）只在屏幕上（`FLAG_SECURE`）显示最近一次识别帧的原始 OCR 行、各阶段耗时、计数和运动状态；这些行只在开启时保存在内存中，随扫描一起丢弃 |
| 备份 | `android:allowBackup="false"` |
| 截图和最近任务 | app 整个生命周期内整个窗口都设置 `FLAG_SECURE`：相机预览会显示证件，所以覆盖所有界面，而不只是结果界面 |
| 旁人窥视 | 身份证号默认打码（`110101********1234`）；"重新扫描"和返回会清除数据 |
| 数据留在内存中 | app 转到后台时清除结果（及部分投票），但旋转等配置变更时不清除 |
| 模型或库被篡改 | 模型 URL 锁定到 commit，构建时校验 SHA-256；Gradle 依赖校验锁定 ONNX Runtime、OpenCV 和测试用 JavaCPP 库的 SHA-256；其他 Maven 构件只按版本信任（[dependency-verification.zh-CN.md](dependency-verification.zh-CN.md)） |
| 依赖中的遥测 | ONNX Runtime 的遥测 provider 及其网络权限从合并后的 manifest 中移除，其遥测事件在运行时禁用（见 [OCR 引擎](#ocr-engine)） |
| 依赖引入网络访问或后台组件 | `check` 在 `:app` 中运行 `checkDebugMergedManifest` 和 `checkReleaseMergedManifest`：若合并后的 manifest 请求 `CAMERA` 和 app 自己的 `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`（来自 androidx.core）以外的任何权限，或声明 app 包之外、且不在显式允许列表（`androidx.startup.InitializationProvider`、`androidx.camera.core.impl.MetadataHolderService`、`androidx.profileinstaller.ProfileInstallReceiver`）中的 provider、service 或 receiver，或声明不在其允许列表（lifecycle `ProcessLifecycleInitializer`、`ProfileInstallerInitializer`；emoji2 的 `EmojiCompatInitializer` 已在 app manifest 中移除，使其无法下载字体）中的 App Startup 初始化器，构建即失败。错误信息列出每个违规条目 |

<a id="legacy-app-v020-alpha-and-earlier"></a>
### 旧版 app（v0.2.0-alpha 及更早）

旧的 Paddle-Lite 演示把每一帧处理结果连同识别框写入公共存储的 `DCIM/result.jpg`，并把识别文字记录
到 logcat。1.0 中两者都已移除。v0.2.0-alpha 发布已撤下。如果装过，请卸载并删除 `DCIM/result.jpg`。

<a id="model-supply-chain"></a>
## 模型供应链

```mermaid
flowchart LR
    HF["Hugging Face<br/>PaddlePaddle/*_onnx<br/>URL 锁定到 commit"] -->|下载一次| T["Gradle 任务<br/>fetchOcrModels"]
    T --> S{"SHA-256 与构建脚本<br/>中的值一致？"}
    S -- 否 --> FAIL["构建失败"]
    S -- 是 --> CACHE["~/.gradle/caches/idcard-ocr-models<br/>（每次使用都重新校验）"] --> GEN["idcard-ppocr/build/generated/ocr-models"] --> AS["合并进 APK assets"]
```

模型不提交到 git，这样每次更新模型不会给历史增加 20 MB。更新模型就是在一个经过审查的 commit 中修改
其 URL 和 SHA-256。详细说明、字典交叉核对和更新步骤见 [models.md](models.md)（英文）。

| 文件 | 来源（锁定版本） | 许可证 |
| ---- | ---------------- | ------ |
| det `inference.onnx` | `PaddlePaddle/PP-OCRv5_mobile_det_onnx@e6f4fa8` | Apache-2.0 |
| rec `inference.onnx` | `PaddlePaddle/PP-OCRv5_mobile_rec_onnx@ed152b8` | Apache-2.0 |
| `ppocrv5_dict.txt` | `PaddlePaddle/PaddleOCR@v3.8.0` | Apache-2.0 |
| ONNX Runtime | `com.microsoft.onnxruntime:onnxruntime-android:1.32.0`（Maven Central） | MIT |
| OpenCV | `org.opencv:opencv:4.14.0`（Maven Central） | Apache-2.0 |

ONNX Runtime、OpenCV 和 PaddleOCR 模型的许可证文本是 `:idcard-ppocr` 的 assets
（`assets/ppocr/licenses/`）；app 在"开源许可"界面上显示它们以及 AndroidX 和 Kotlin 的声明，该界面
可从扫描界面进入。ONNX Runtime 的 `ThirdPartyNotices.txt`（约 330 KB）原样内置为
`onnxruntime-ThirdPartyNotices.txt`，复制自 `v1.32.0` 标签（commit `fab30a4`）；其 SHA-256
`d8696258afcf9df7827a5e01d6b6d55ee9b461b4e82020f5f48242deb9cc2270` 记录在 `onnxruntime.txt` 中，
以便核对副本。它不像模型那样下载而是内置，是因为它是应随源码一起的文本（再分发源码的人也会一并
得到），且只在升级 ONNX Runtime 时才变化。

<a id="release-build"></a>
## Release 构建

`:app` 的 release 构建用 R8 压缩（`isMinifyEnabled`、`isShrinkResources`）。ONNX Runtime（其 JNI
代码按名称创建 Java 对象，所以其小巧的 Java API 整体保留）和 OpenCV（含 native 方法的类、
`CvException`）的 keep 规则作为 consumer 规则随 `:idcard-ppocr` 提供。`KEYSTORE_PATH`、
`KEYSTORE_PASSWORD`、`KEY_ALIAS` 和 `KEY_PASSWORD`（环境变量或 Gradle 属性）四项都设置时，release
用它们指定的密钥签名，否则用 debug 密钥；发布工作流会检查证书指纹，因此不会误发布 debug 签名的
构建。

<a id="testing"></a>
## 测试

- **JVM 单元测试**覆盖 `:idcard-core`（解析、身份证号、加权投票、带照片/国徽/底纹噪声行的版面过滤）和 `:idcard-scanner` 中扫描器的
  逐帧逻辑，使用手写的、明显虚构的文字（张三这样的名字，身份证号用未分配的地区码 99xxxx 并带正确的
  校验位）。扫描器通过假端口测试：假引擎返回手写的 `TextLine`。其帧逻辑在内部对图像类型泛型化
  （`ScanPipeline<I>`），因为纯 JVM 测试中无法创建 `Bitmap`；`IdCardScanner` 用 `Bitmap` 实例化它，
  所以不需要 Robolectric。`:app` 也有针对其纯逻辑的 JVM 测试（取景框几何、相机调校、运动窗口、帧探针、扫描未完成原因、可记忆的引擎工厂）。
- **`:idcard-ppocr` 的 JVM 单元测试**运行真实的 OpenCV 和 ONNX Runtime 代码：单元测试 classpath
  上的 Android AAR 被替换为为 linux-x86_64 构建的相同版本（JavaCPP Presets 的 OpenCV 4.14.0，包含
  官方 `org.opencv` Java API；以及桌面版 `com.microsoft.onnxruntime:onnxruntime:1.32.0`）。它们覆盖
  CTC 解码和纯几何计算（角点顺序、框排序、缩放取整、批宽度）、在合成概率图上与 PaddleOCR Python
  输出对比的 DB 后处理、在噪声背景上生成的透视四边形上的矫正器、在生成的条纹图案（清晰、模糊、
  饱和色块、变暗）上的质量度量，以及用真实模型在渲染的纯文本行（`tools/render_text_sample.py`）上
  的端到端运行。该 OpenCV 构建的 highgui 模块需要 GTK，所以测试直接加载 `libopencv_java.so` 及其
  依赖，不加载 highgui。
- **端到端测试**（`DemoCardEndToEndTest`，插桩测试）在由演示证件两面生成的帧上（深色背景，小幅随机
  旋转和缩放，固定种子）运行 app 的流水线（PP-OCRv5 引擎、带回退的 OpenCV 矫正器、OpenCV 质量门、
  `IdCardScanner`）：人像面显示所有印刷字段并标出无效身份证号，但永远不会完成；国徽面带着三条警告
  完成；`BOTH` 模式在第一面之后提示翻面；错误的一面以 `TURN_CARD` 被拒。真值：
  `testdata/demo-card/front.json` 和 `back.json`。
- **插桩测试**（`:idcard-ppocr:connectedDebugAndroidTest`，在 arm64 设备上运行，不在 CI 中）覆盖
  只有设备才有的部分：`Bitmap` 转换、APK 中的原生库和 assets，使用绘制的文字和绘制的四边形。
  `DemoCardBenchmarkTest` 在演示证件的原始尺寸和 856 × 540 上运行整个引擎，对照
  `testdata/demo-card/front.json` 核对每个印刷字段（身份证号必须作为无效返回，错误为校验位错误），
  并记录多种 ONNX Runtime 设置下各阶段耗时的中位数和第 90 百分位数、测试时生成的变体上的行数，以及
  连续 60 次运行的 rec 耗时，只有数字（logcat 标签 `DemoCardBenchmark`）。它在测试 APK 的空白
  activity 中运行，使进程处于前台；在锁屏的手机上数字仍远高于 app 中，所以应比较不同设置，而不是
  绝对耗时。
- 仓库中仅有的身份证图片是维护者批准的虚构演示证件的两面 `testdata/demo-card/front.png` 和
  `back.png`（见其 README），原地接入 `:idcard-ppocr` 的 androidTest assets，以及 `docs/images/`
  中的截图。其他测试图像都是生成的图形、概率图和纯文本。
- **设备上的检查**由维护者用自己的证件和只留在其电脑上的图像完成。
