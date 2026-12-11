package io.github.blackmesacanteen.idcardocr.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.blackmesacanteen.idcardocr.scan.ScanUiState
import io.github.blackmesacanteen.idcardocr.scan.ScanViewModel

/**
 * Scan → result. The two screens share the data only through [ScanViewModel] (memory); there is
 * no navigation back stack or saved state that could hold it. The data is also dropped when the
 * app goes to the background (but not when the activity is only recreated, e.g. on rotation).
 */
@Composable
fun IdCardOcrApp(viewModel: ScanViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (activity?.isChangingConfigurations != true) viewModel.scanAgain()
    }
    when (val current = state) {
        is ScanUiState.Scanning -> CameraPermissionGate {
            ScanScreen(
                state = current,
                analyzer = viewModel.analyzer,
                analysisExecutor = viewModel.analysisExecutor,
            )
        }
        is ScanUiState.Result -> ResultScreen(card = current.card, onScanAgain = viewModel::scanAgain)
    }
}
