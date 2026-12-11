package io.github.blackmesacanteen.idcardocr.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.blackmesacanteen.idcardocr.R

/**
 * One bundled component and the asset that holds its licence text.
 *
 * 一个随附组件，以及保存其许可证文本的 asset。
 */
private data class LicenseEntry(val name: String, @StringRes val description: Int, val asset: String)

/**
 * The licence texts shipped in the APK: those of :idcard-ppocr's components come with that
 * library (assets under `ppocr/licenses/`), the AndroidX/Kotlin notice with the app.
 *
 * APK 中随附的许可证文本：:idcard-ppocr 各组件的许可证随该库提供（assets 下的
 * `ppocr/licenses/`），AndroidX/Kotlin 的声明随应用提供。
 */
private val LICENSES = listOf(
    LicenseEntry("ONNX Runtime 1.32.0", R.string.license_onnxruntime, "ppocr/licenses/onnxruntime.txt"),
    LicenseEntry(
        "ONNX Runtime 1.32.0: third-party notices",
        R.string.license_onnxruntime_notices,
        "ppocr/licenses/onnxruntime-ThirdPartyNotices.txt",
    ),
    LicenseEntry("OpenCV 4.14.0", R.string.license_opencv, "ppocr/licenses/opencv.txt"),
    LicenseEntry("PaddleOCR PP-OCRv5", R.string.license_paddleocr, "ppocr/licenses/paddleocr.txt"),
    LicenseEntry("AndroidX, Jetpack Compose, Kotlin", R.string.license_androidx, "licenses/androidx-kotlin.txt"),
)

/**
 * Lists the open-source components with their licences; tapping one shows its full licence text.
 * Back returns to the scan screen. Shows no personal data. A lazy list, because ONNX Runtime's
 * third-party notices alone are about 330 KB of text: an open licence is shown in chunks of lines,
 * and only the visible chunks are laid out.
 *
 * 列出开源组件及其许可证；点按某项可查看完整许可证文本。返回键回到扫描界面。不显示任何个人数据。
 * 使用惰性列表，因为仅 ONNX Runtime 的第三方声明就有约 330 KB 文本：打开的许可证按若干行分块显示，
 * 只对可见的块进行布局。
 */
@Composable
fun LicensesScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val chunks = remember(expanded) {
        expanded?.let { asset ->
            context.assets.open(asset).use { it.readBytes().toString(Charsets.UTF_8) }
                .lines()
                .chunked(LINES_PER_CHUNK) { it.joinToString("\n") }
        }.orEmpty()
    }
    Surface(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                TextButton(onClick = onBack) {
                    Text(stringResource(R.string.licenses_back))
                }
            }
            item {
                Text(text = stringResource(R.string.licenses_title), style = MaterialTheme.typography.headlineSmall)
            }
            item {
                Text(text = stringResource(R.string.licenses_intro), style = MaterialTheme.typography.bodyMedium)
            }
            LICENSES.forEach { entry ->
                val open = expanded == entry.asset
                item(key = entry.asset) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) { expanded = if (open) null else entry.asset },
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(text = entry.name, style = MaterialTheme.typography.titleMedium)
                            Text(text = stringResource(entry.description), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (open) {
                    items(chunks.size) { index ->
                        Text(
                            text = chunks[index],
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Lines per text item of an open licence.
 *
 * 打开的许可证中每个文本项的行数。
 */
private const val LINES_PER_CHUNK = 40
