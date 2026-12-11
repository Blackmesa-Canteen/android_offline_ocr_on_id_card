package io.github.blackmesacanteen.idcardocr.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.blackmesacanteen.idcardocr.R

/**
 * Shows [content] only while the CAMERA permission is granted, so the camera is never opened
 * without it. Otherwise explains why it is needed, asks for it, and after a permanent denial
 * offers the app's system settings. The state is re-checked on every resume, for example after
 * returning from the settings.
 *
 * 仅在已授予 CAMERA 权限时显示 [content]，因此没有该权限时绝不会打开相机。否则说明为何需要该权限
 * 并请求授权；在被永久拒绝后，提供打开本应用系统设置的入口。每次 resume 时（例如从设置返回后）都会
 * 重新检查权限状态。
 */
@Composable
fun CameraPermissionGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    fun isGranted() = context.checkSelfPermission(Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED

    var granted by remember { mutableStateOf(isGranted()) }
    // Only whether the dialog was answered; no personal data.
    // 只记录对话框是否已被回应；不含个人数据。
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { result ->
        granted = result
        asked = true
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = isGranted() }

    if (granted) {
        content()
        return
    }
    // After a denial the system shows the rationale flag; once it is false again after asking,
    // the dialog will not be shown any more ("don't ask again" or a second denial).
    // 被拒绝一次后，系统会设置 rationale 标志；如果请求之后它又变回 false，说明对话框不会再显示
    // （"不再询问"或第二次拒绝）。
    val showRationale =
        activity?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == true
    val permanentlyDenied = asked && !showRationale

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.permission_title),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(
                    if (permanentlyDenied) R.string.permission_denied else R.string.permission_rationale,
                ),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
            if (permanentlyDenied) {
                Button(onClick = {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        ),
                    )
                }) {
                    Text(stringResource(R.string.permission_open_settings))
                }
            } else {
                Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) {
                    Text(stringResource(R.string.permission_grant))
                }
            }
        }
    }
}
