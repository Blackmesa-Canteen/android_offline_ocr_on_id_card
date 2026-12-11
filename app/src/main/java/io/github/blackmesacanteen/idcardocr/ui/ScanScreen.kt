package io.github.blackmesacanteen.idcardocr.ui

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.Range
import android.util.Rational
import android.util.Size
import android.view.Surface
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.camera2.interop.cameraCharacteristics
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExtendableBuilder
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.blackmesacanteen.idcardocr.BuildConfig
import io.github.blackmesacanteen.idcardocr.R
import io.github.blackmesacanteen.idcardocr.core.idcard.CardSide
import io.github.blackmesacanteen.idcardocr.scan.CameraTuning
import io.github.blackmesacanteen.idcardocr.scan.CardGuide
import io.github.blackmesacanteen.idcardocr.scan.FrameDiagnostics
import io.github.blackmesacanteen.idcardocr.scan.MotionMonitor
import io.github.blackmesacanteen.idcardocr.scan.MotionSnapshot
import io.github.blackmesacanteen.idcardocr.scan.PixelRect
import io.github.blackmesacanteen.idcardocr.scan.ScanUiState
import io.github.blackmesacanteen.idcardocr.scanner.FrameHint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import java.util.concurrent.Executor

/**
 * Analysis resolution, 1280 × 720 (or the closest the camera offers). In portrait the guide is
 * 90 % of the 720 px width, so the card is about 650 px wide in the frame. In a local evaluation
 * (`tools/eval`, limited evidence) recognition degraded when the card was narrower than about
 * 420 px and was fine from 600 px; the rectified card is 856 px wide either way. A smaller frame
 * also makes the conversion, crop and rectification cheaper than at 1920 × 1080.
 *
 * 分析分辨率为 1280 × 720（或相机提供的最接近值）。竖屏时取景框占 720 px 宽度的 90%，因此卡片在帧中
 * 约 650 px 宽。本地评估（`tools/eval`，证据有限）中，卡片窄于约 420 px 时识别变差，600 px 起没有问题；
 * 矫正后的卡片无论如何都是 856 px 宽。较小的帧也使转换、裁剪和矫正比 1920 × 1080 时更省时。
 */
private val ANALYSIS_RESOLUTION = Size(1280, 720)

/**
 * Preview resolution: only for what the user sees, so it stays at 1920 × 1080.
 *
 * 预览分辨率：只影响用户看到的画面，因此保持 1920 × 1080。
 */
private val PREVIEW_RESOLUTION = Size(1920, 1080)

/**
 * A 16:9 selector for [target], falling back to the closest lower, then higher, size.
 *
 * 面向 [target] 的 16:9 选择器，找不到时依次退而选择最接近的较小、较大尺寸。
 */
private fun resolutionSelector(target: Size): ResolutionSelector = ResolutionSelector.Builder()
    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
    .setResolutionStrategy(
        ResolutionStrategy(target, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER),
    )
    .build()

/**
 * Capture settings against motion blur, read from the camera's characteristics.
 *
 * 根据相机特性得出的、用于减少运动模糊的拍摄参数。
 *
 * @property fpsRange the fixed auto-exposure frame-rate range ([CameraTuning.chooseFpsRange]), or
 *   null to leave it to the camera. / 固定的自动曝光帧率范围（[CameraTuning.chooseFpsRange]）；为
 *   null 时交由相机决定。
 * @property ois whether optical stabilisation is available and turned on. / 光学防抖是否可用并开启。
 */
private data class CaptureTuning(val fpsRange: Range<Int>?, val ois: Boolean)

/**
 * Reads the frame-rate ranges and optical stabilisation modes of [info] through Camera2 interop.
 *
 * 通过 Camera2 interop 读取 [info] 的帧率范围和光学防抖模式。
 */
@OptIn(ExperimentalCamera2Interop::class)
private fun captureTuning(info: CameraInfo): CaptureTuning {
    val characteristics = info.cameraCharacteristics
    val ranges = characteristics.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
        .orEmpty().map { it.lower to it.upper }
    val chosen = CameraTuning.chooseFpsRange(ranges)?.let { Range(it.first, it.second) }
    val ois = CameraTuning.supportsOis(
        characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION),
    )
    if (BuildConfig.DEBUG) {
        // Camera capabilities only; no frame data.
        // 只有相机能力参数；不含任何画面数据。
        Log.d("ScanCamera", "aeTargetFpsRange=$chosen of $ranges ois=$ois")
    }
    return CaptureTuning(chosen, ois)
}

/**
 * Applies [tuning] to a use case builder through Camera2 interop: the fixed frame-rate range caps the exposure at about
 * 33 ms, and optical stabilisation steadies the lens. Video stabilisation
 * (`CONTROL_VIDEO_STABILIZATION_MODE`) is left off on purpose: electronic stabilisation crops and
 * shifts each frame, so the analysis frame would no longer match the preview and the on-screen
 * guide, and it adds latency.
 *
 * 通过 Camera2 interop 把 [tuning] 应用到用例的 builder：固定的帧率范围把曝光时间限制在约 33 ms 以内，光学防抖使镜头
 * 保持稳定。故意不开启视频防抖（`CONTROL_VIDEO_STABILIZATION_MODE`）：电子防抖会裁剪并平移每一帧，
 * 使分析帧不再与预览和屏幕上的取景框对应，而且会增加延迟。
 */
// Camera2Interop.Extender is deprecated in CameraX 1.7 in favour of capture request options on a
// SessionConfig; this screen binds a UseCaseGroup, and the extender still applies the options.
// CameraX 1.7 弃用了 Camera2Interop.Extender，改为在 SessionConfig 上设置拍摄请求参数；本界面绑定的
// 是 UseCaseGroup，extender 仍会应用这些参数。
@Suppress("DEPRECATION")
@OptIn(ExperimentalCamera2Interop::class)
private fun <T> ExtendableBuilder<T>.withTuning(tuning: CaptureTuning): ExtendableBuilder<T> {
    val extender = Camera2Interop.Extender(this)
    tuning.fpsRange?.let { extender.setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
    if (tuning.ois) {
        extender.setCaptureRequestOption(
            CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
            CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON,
        )
    }
    return this
}

/**
 * Starts auto-focus and auto-exposure metering on the card guide: the guide's region in the
 * analysis buffer ([CardGuide.regionInBuffer]) as a metering point of the analysis use case.
 * Auto-cancel is off, so focus stays on the card until the next trigger; the caller re-triggers
 * it every [FOCUS_REFRESH_MS] and on a tap, so a card moved closer or further is refocused.
 * Failures (for example a fixed-focus camera) are ignored. Returns false if the analysis stream
 * has no resolution yet (right after binding), so the caller can try again soon.
 *
 * 在卡片取景框上启动自动对焦和自动曝光测光：把取景框在分析缓冲区中的区域
 * （[CardGuide.regionInBuffer]）作为分析用例的测光点。关闭自动取消，使对焦保持在卡片上直到下次
 * 触发；调用方每 [FOCUS_REFRESH_MS] 以及点按屏幕时重新触发，使移近或移远的卡片重新对焦。失败（例如
 * 定焦相机）会被忽略。若分析流尚无分辨率信息（刚绑定后），返回 false，以便调用方稍后很快重试。
 */
private fun meterOnGuide(camera: Camera, analysis: ImageAnalysis): Boolean {
    val info = analysis.resolutionInfo ?: return false
    val crop = info.cropRect
    val region = CardGuide.regionInBuffer(PixelRect(crop.left, crop.top, crop.right, crop.bottom), info.rotationDegrees)
    val (x, y, size) = CameraTuning.guideMeteringPoint(region, info.resolution.width, info.resolution.height)
    val point = SurfaceOrientedMeteringPointFactory(1f, 1f, analysis).createPoint(x, y, size)
    val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
        .disableAutoCancel()
        .build()
    try {
        camera.cameraControl.startFocusAndMetering(action)
    } catch (e: IllegalArgumentException) {
        // The camera supports neither AF nor AE regions.
        // 相机既不支持对焦区域也不支持测光区域。
    }
    return true
}

/**
 * How often focus and metering on the guide are triggered again.
 *
 * 重新触发取景框对焦和测光的间隔。
 */
private const val FOCUS_REFRESH_MS = 5_000L

/**
 * Retry interval while the analysis stream has no resolution yet.
 *
 * 分析流尚无分辨率信息时的重试间隔。
 */
private const val FOCUS_RETRY_MS = 300L

/**
 * Camera preview with the card guide. Preview and analysis are bound in one [UseCaseGroup] with
 * a [ViewPort] of this composable's size, so the analysis frame's crop rect is exactly what is on
 * screen and the guide maps onto it (see [CardGuide.regionInBuffer]). The camera is unbound when
 * this composable leaves the composition (for example when the result is shown).
 *
 * A 90° rotation recreates the activity and changes the size, which rebinds. A 180° flip changes
 * neither, so the display rotation is observed separately and only the target rotation of the
 * bound use cases is updated (the centred ViewPort crop is the same after a 180° turn).
 *
 * A button at the top opens the open-source licences ([onShowLicenses]).
 *
 * The text under the guide is the scanner's hint ([ScanUiState.Scanning.hint]) when the last
 * frame was rejected, and the general instruction otherwise. Above it, the fields read so far
 * ([ScanUiState.Scanning.partial]) with ✓ or …; the ID number is masked.
 *
 * [motion] is registered while this screen is started (lifecycle-aware) and unregistered on stop.
 * Capture settings: a fixed 30 fps auto-exposure range and optical stabilisation where available;
 * focus and metering on the guide, refreshed periodically and on a tap.
 *
 * "Debug info" (all build types, off by default, [debugOverlay]) shows [DebugOverlay].
 *
 * 带卡片取景框的相机预览。预览和分析绑定在同一个 [UseCaseGroup] 中，并使用与本 composable 尺寸相同
 * 的 [ViewPort]，因此分析帧的 crop rect 正好是屏幕上显示的内容，取景框可以映射到其上（见
 * [CardGuide.regionInBuffer]）。本 composable 离开组合时（例如显示结果时）相机会被解绑。
 *
 * 旋转 90° 会重建 activity 并改变尺寸，从而重新绑定。旋转 180° 两者都不改变，因此单独监听显示方向，
 * 只更新已绑定用例的目标方向（旋转 180° 后居中的 ViewPort 裁剪不变）。
 *
 * 顶部的按钮打开开源许可界面（[onShowLicenses]）。
 *
 * 上一帧被拒绝时，取景框下方显示扫描器的提示（[ScanUiState.Scanning.hint]），否则显示通用说明。
 * 其上方显示目前已读出的字段（[ScanUiState.Scanning.partial]），并标注 ✓ 或 …；身份号码打码显示。
 *
 * [motion] 在本界面处于 started 状态时注册（感知生命周期），stop 时注销。拍摄参数：固定 30 fps 的
 * 自动曝光范围，以及可用时开启光学防抖；对焦和测光针对取景框，定期以及点按时刷新。
 *
 * "调试信息"（所有构建类型，默认关闭，[debugOverlay]）显示 [DebugOverlay]。
 */
@Composable
fun ScanScreen(
    state: ScanUiState.Scanning,
    analyzer: ImageAnalysis.Analyzer,
    analysisExecutor: Executor,
    onShowLicenses: () -> Unit,
    motion: MotionMonitor,
    debugOverlay: Boolean,
    onDebugOverlayChange: (Boolean) -> Unit,
    diagnostics: FrameDiagnostics?,
    motionSnapshot: MotionSnapshot?,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val rotation = rememberDisplayRotation()
    val currentRotation by rememberUpdatedState(rotation)
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var surfaceRequest by remember { mutableStateOf<SurfaceRequest?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var boundUseCases by remember { mutableStateOf<Pair<Preview, ImageAnalysis>?>(null) }
    var cameraFailed by remember { mutableStateOf(false) }
    var torchOn by remember { mutableStateOf(false) }
    var focusRequests by remember { mutableIntStateOf(0) }

    // The motion sensor listens only while this screen is started.
    // 运动传感器只在本界面处于 started 状态时监听。
    DisposableEffect(lifecycleOwner, motion) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> motion.start()
                Lifecycle.Event.ON_STOP -> motion.stop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            motion.stop()
        }
    }

    LaunchedEffect(lifecycleOwner, viewSize) {
        if (viewSize.width == 0 || viewSize.height == 0) return@LaunchedEffect
        val provider = try {
            ProcessCameraProvider.awaitInstance(context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // CameraX could not be initialised (for example no usable camera service).
            // CameraX 无法初始化（例如没有可用的相机服务）。
            cameraFailed = true
            return@LaunchedEffect
        }
        val bindRotation = currentRotation
        val tuning = try {
            captureTuning(provider.getCameraInfo(CameraSelector.DEFAULT_BACK_CAMERA))
        } catch (e: IllegalArgumentException) {
            // No back camera: binding below fails and reports it.
            // 没有后置相机：下面的绑定会失败并报告。
            CaptureTuning(fpsRange = null, ois = false)
        }
        val previewBuilder = Preview.Builder()
            .setResolutionSelector(resolutionSelector(PREVIEW_RESOLUTION))
            .setTargetRotation(bindRotation)
        previewBuilder.withTuning(tuning)
        val preview = previewBuilder.build()
            .apply { setSurfaceProvider { request -> surfaceRequest = request } }
        val analysisBuilder = ImageAnalysis.Builder()
            .setResolutionSelector(resolutionSelector(ANALYSIS_RESOLUTION))
            .setTargetRotation(bindRotation)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
        analysisBuilder.withTuning(tuning)
        val analysis = analysisBuilder.build()
            .apply { setAnalyzer(analysisExecutor, analyzer) }
        val viewPort = ViewPort.Builder(Rational(viewSize.width, viewSize.height), bindRotation)
            .setScaleType(ViewPort.FILL_CENTER)
            .build()
        val useCases = UseCaseGroup.Builder()
            .setViewPort(viewPort)
            .addUseCase(preview)
            .addUseCase(analysis)
            .build()
        try {
            // Nothing in this block suspends, so it cannot see a CancellationException (which is an
            // IllegalStateException); cancellation only arrives in awaitCancellation() below.
            // 此代码块中没有挂起点，因此不会遇到 CancellationException（它是一种
            // IllegalStateException）；取消只会在下面的 awaitCancellation() 中到达。
            try {
                provider.unbindAll()
                camera = provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    useCases,
                )
                boundUseCases = preview to analysis
                cameraFailed = false
            } catch (e: IllegalArgumentException) {
                // No back camera, or the use case combination is not supported.
                // 没有后置相机，或不支持该用例组合。
                cameraFailed = true
            } catch (e: IllegalStateException) {
                cameraFailed = true
            }
            awaitCancellation()
        } finally {
            analysis.clearAnalyzer()
            provider.unbind(preview, analysis)
            boundUseCases = null
            camera = null
            surfaceRequest = null
        }
    }

    LaunchedEffect(boundUseCases, rotation) {
        boundUseCases?.let { (preview, analysis) ->
            preview.setTargetRotation(rotation)
            analysis.setTargetRotation(rotation)
        }
    }

    LaunchedEffect(camera, torchOn) {
        camera?.cameraControl?.enableTorch(torchOn)
    }

    // Focus and meter on the guide after binding, then every FOCUS_REFRESH_MS and on each tap.
    // 绑定后在取景框上对焦和测光，之后每 FOCUS_REFRESH_MS 以及每次点按时重新触发。
    LaunchedEffect(camera, boundUseCases, focusRequests) {
        val bound = camera ?: return@LaunchedEffect
        val analysis = boundUseCases?.second ?: return@LaunchedEffect
        while (true) {
            delay(if (meterOnGuide(bound, analysis)) FOCUS_REFRESH_MS else FOCUS_RETRY_MS)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { viewSize = it }
            .pointerInput(Unit) { detectTapGestures { focusRequests++ } },
    ) {
        surfaceRequest?.let { request ->
            CameraXViewfinder(surfaceRequest = request, modifier = Modifier.fillMaxSize())
        }
        GuideOverlay(modifier = Modifier.fillMaxSize())

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .safeDrawingPadding()
                .padding(8.dp)
                .padding(end = 56.dp),
        ) {
            Row {
                TextButton(
                    onClick = onShowLicenses,
                    colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
                ) {
                    Text(stringResource(R.string.licenses_open))
                }
                val debugState = stringResource(if (debugOverlay) R.string.scan_debug_on else R.string.scan_debug_off)
                TextButton(
                    onClick = { onDebugOverlayChange(!debugOverlay) },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = if (debugOverlay) Color(0xFFFFD54F) else Color.White,
                    ),
                    modifier = Modifier.semantics { stateDescription = debugState },
                ) {
                    Text((if (debugOverlay) "✓ " else "") + stringResource(R.string.scan_debug_toggle))
                }
            }
            if (debugOverlay) {
                DebugOverlay(diagnostics = diagnostics, motion = motionSnapshot)
            }
        }

        if (camera?.cameraInfo?.hasFlashUnit() == true) {
            IconToggleButton(
                checked = torchOn,
                onCheckedChange = { torchOn = it },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .safeDrawingPadding()
                    .padding(8.dp),
                colors = IconButtonDefaults.iconToggleButtonColors(
                    contentColor = Color.White,
                    checkedContentColor = Color(0xFFFFD54F),
                ),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_torch),
                    contentDescription = stringResource(
                        if (torchOn) R.string.torch_turn_off else R.string.torch_turn_on,
                    ),
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!cameraFailed) {
                if (state.side == CardSide.BACK) {
                    LiveBackFields(
                        partial = state.backPartial,
                        frontDone = state.frontDone,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LiveFields(partial = state.partial, modifier = Modifier.fillMaxWidth())
                }
            }
            Text(
                text = stringResource(
                    if (cameraFailed) R.string.scan_camera_unavailable else state.hint.messageRes(state.side),
                ),
                color = Color.White,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
            if (!cameraFailed) {
                Text(
                    text = stringResource(
                        R.string.scan_progress,
                        state.stableFields,
                        state.requiredFields,
                    ),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                )
                LinearProgressIndicator(
                    progress = { state.stableFields.toFloat() / state.requiredFields },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * The display's rotation (Surface.ROTATION_*), updated when it changes, including 180° flips.
 *
 * 显示屏的方向（Surface.ROTATION_*），变化时更新，包括 180° 翻转。
 */
@Composable
private fun rememberDisplayRotation(): Int {
    val view = LocalView.current
    var rotation by remember { mutableIntStateOf(view.display?.rotation ?: Surface.ROTATION_0) }
    DisposableEffect(view) {
        val displayManager = view.context.getSystemService(DisplayManager::class.java)
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                val display = view.display ?: return
                if (display.displayId == displayId) rotation = display.rotation
            }
        }
        displayManager.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        view.display?.let { rotation = it.rotation }
        onDispose { displayManager.unregisterDisplayListener(listener) }
    }
    return rotation
}

/**
 * The instruction for a [FrameHint]; [FrameHint.NONE] gives the general one.
 *
 * [FrameHint] 对应的提示文字；[FrameHint.NONE] 对应通用说明。
 */
@StringRes
internal fun FrameHint.messageRes(side: CardSide = CardSide.FRONT): Int = when (this) {
    FrameHint.NONE -> if (side == CardSide.BACK) R.string.scan_hint_back else R.string.scan_hint
    FrameHint.NO_CARD -> if (side == CardSide.BACK) R.string.scan_hint_no_card_back else R.string.scan_hint_no_card
    FrameHint.TURN_CARD -> if (side == CardSide.BACK) R.string.scan_hint_turn_to_back else R.string.scan_hint_turn_to_front
    FrameHint.HOLD_STILL -> R.string.scan_hint_hold_still
    FrameHint.GLARE -> R.string.scan_hint_glare
    FrameHint.TOO_DARK -> R.string.scan_hint_too_dark
}

/**
 * Dims everything outside the card guide and outlines the guide.
 *
 * 将取景框外的区域调暗，并描出取景框轮廓。
 */
@Composable
private fun GuideOverlay(modifier: Modifier = Modifier) {
    val cornerRadius = with(LocalDensity.current) { 12.dp.toPx() }
    val strokeWidth = with(LocalDensity.current) { 3.dp.toPx() }
    Canvas(modifier = modifier) {
        val guide = CardGuide.rectIn(size.width, size.height)
        val guideRect = Rect(guide.left, guide.top, guide.right, guide.bottom)
        val corner = CornerRadius(cornerRadius, cornerRadius)
        val scrim = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(Rect(Offset.Zero, size))
            addRoundRect(RoundRect(guideRect, corner))
        }
        drawPath(scrim, Color.Black.copy(alpha = 0.55f))
        drawRoundRect(
            color = Color.White,
            topLeft = guideRect.topLeft,
            size = ComposeSize(guideRect.width, guideRect.height),
            cornerRadius = corner,
            style = Stroke(width = strokeWidth),
        )
    }
}
