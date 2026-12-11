package io.github.blackmesacanteen.idcardocr.ui

import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.Rational
import android.util.Size
import android.view.Surface
import androidx.annotation.StringRes
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.blackmesacanteen.idcardocr.R
import io.github.blackmesacanteen.idcardocr.scan.CardGuide
import io.github.blackmesacanteen.idcardocr.scan.ScanUiState
import io.github.blackmesacanteen.idcardocr.scanner.FrameHint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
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
 * frame was rejected, and the general instruction otherwise.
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
 */
@Composable
fun ScanScreen(
    state: ScanUiState.Scanning,
    analyzer: ImageAnalysis.Analyzer,
    analysisExecutor: Executor,
    onShowLicenses: () -> Unit,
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
        val preview = Preview.Builder()
            .setResolutionSelector(resolutionSelector(PREVIEW_RESOLUTION))
            .setTargetRotation(bindRotation)
            .build()
            .apply { setSurfaceProvider { request -> surfaceRequest = request } }
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(resolutionSelector(ANALYSIS_RESOLUTION))
            .setTargetRotation(bindRotation)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { viewSize = it },
    ) {
        surfaceRequest?.let { request ->
            CameraXViewfinder(surfaceRequest = request, modifier = Modifier.fillMaxSize())
        }
        GuideOverlay(modifier = Modifier.fillMaxSize())

        TextButton(
            onClick = onShowLicenses,
            modifier = Modifier
                .align(Alignment.TopStart)
                .safeDrawingPadding()
                .padding(8.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
        ) {
            Text(stringResource(R.string.licenses_open))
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
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(
                    if (cameraFailed) R.string.scan_camera_unavailable else state.hint.messageRes(),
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
private fun FrameHint.messageRes(): Int = when (this) {
    FrameHint.NONE -> R.string.scan_hint
    FrameHint.NO_CARD -> R.string.scan_hint_no_card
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
