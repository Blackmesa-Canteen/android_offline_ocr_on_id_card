package io.github.blackmesacanteen.idcardocr.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.blackmesacanteen.idcardocr.scan.ScanUiState
import io.github.blackmesacanteen.idcardocr.scan.ScanViewModel

/**
 * Scan → result, plus the open-source licences screen reachable from the scan screen. The scan
 * and result screens share the data only through [ScanViewModel] (memory); there is no navigation
 * back stack or saved state that could hold it. The data is also dropped when the app goes to the
 * background (but not when the activity is only recreated, e.g. on rotation).
 *
 * 扫描 → 结果，另有可从扫描界面打开的开源许可界面。扫描和结果两个界面只通过 [ScanViewModel]
 * （内存）共享数据；没有可能保存数据的导航返回栈或 saved state。应用进入后台时数据也会被丢弃
 * （仅重建 activity 时不会，例如旋转屏幕）。
 */
@Composable
fun IdCardOcrApp(viewModel: ScanViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val debugOverlay by viewModel.debugOverlay.collectAsStateWithLifecycle()
    val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()
    val motionSnapshot by viewModel.motionSnapshot.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (activity?.isChangingConfigurations != true) viewModel.scanAgain()
    }
    // Whether the licences screen is open; holds no scan data, so it may be saved.
    // 是否打开了开源许可界面；不含扫描数据，因此可以保存。
    var showLicenses by rememberSaveable { mutableStateOf(false) }
    when (val current = state) {
        is ScanUiState.Scanning -> if (showLicenses) {
            // The camera is unbound while this is shown (ScanScreen leaves the composition).
            // 显示此界面时相机已解绑（ScanScreen 离开了组合）。
            LicensesScreen(onBack = { showLicenses = false })
        } else {
            CameraPermissionGate {
                ScanScreen(
                    state = current,
                    analyzer = viewModel.analyzer,
                    analysisExecutor = viewModel.analysisExecutor,
                    onShowLicenses = { showLicenses = true },
                    motion = viewModel.motion,
                    debugOverlay = debugOverlay,
                    onDebugOverlayChange = viewModel::setDebugOverlay,
                    diagnostics = diagnostics,
                    motionSnapshot = motionSnapshot,
                )
            }
        }
        is ScanUiState.Result -> ResultScreen(
            card = current.card,
            onScanAgain = viewModel::scanAgain,
            incomplete = current.incomplete,
            back = current.back,
        )
        ScanUiState.EngineUnavailable -> EngineErrorScreen(onRetry = viewModel::retryEngine)
    }
}
