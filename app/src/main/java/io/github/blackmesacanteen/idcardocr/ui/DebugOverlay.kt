package io.github.blackmesacanteen.idcardocr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.blackmesacanteen.idcardocr.R
import io.github.blackmesacanteen.idcardocr.scan.FrameDiagnostics
import io.github.blackmesacanteen.idcardocr.scan.MotionSensor
import io.github.blackmesacanteen.idcardocr.scan.MotionSnapshot
import java.util.Locale

/**
 * The debug overlay, shown on the scan screen while "Debug info" is on (in every build type):
 * the last frame's stage timings, line count and recogniser input width, the motion sensor
 * value and whether frames are skipped for motion, and the raw OCR lines of the last read frame
 * with their confidence. Collapsible. Rendered on screen only (the window is FLAG_SECURE); nothing
 * here is logged or stored.
 *
 * 调试信息浮层，在"调试信息"打开时显示在扫描界面上（所有构建类型）：上一帧各阶段耗时、行数和识别
 * 输入宽度，运动传感器数值以及是否因运动跳过帧，以及最近一次识别帧的原始 OCR 文本行及其置信度。可
 * 折叠。只渲染在屏幕上（窗口设置了 FLAG_SECURE）；这里的内容从不写入日志或存储。
 */
@Composable
internal fun DebugOverlay(
    diagnostics: FrameDiagnostics?,
    motion: MotionSnapshot?,
    modifier: Modifier = Modifier,
) {
    // Whether it is expanded: a UI flag without data, so it may be saved.
    // 是否展开：不含数据的界面标志，因此可以保存。
    var expanded by rememberSaveable { mutableStateOf(true) }
    val textStyle = MaterialTheme.typography.bodySmall
    Column(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = (if (expanded) "▾ " else "▸ ") + stringResource(R.string.debug_title),
            color = Color(0xFFFFD54F),
            style = textStyle,
            modifier = Modifier.clickable(
                onClickLabel = stringResource(if (expanded) R.string.debug_collapse else R.string.debug_expand),
                role = Role.Button,
            ) { expanded = !expanded },
        )
        if (!expanded) return@Column
        motion?.let {
            val unit = if (it.sensor == MotionSensor.ACCELEROMETER) "m/s²" else "rad/s"
            val state = stringResource(if (it.skipping) R.string.debug_motion_skipping else R.string.debug_motion_steady)
            Text(
                text = String.format(Locale.ROOT, "motion %s %.2f %s · ", it.sensor, it.magnitude, unit) + state,
                color = if (it.skipping) Color(0xFFFFB74D) else Color.White,
                style = textStyle,
                fontFamily = FontFamily.Monospace,
            )
        }
        if (diagnostics == null) {
            Text(stringResource(R.string.debug_no_frame), color = Color.White, style = textStyle)
            return@Column
        }
        Text(
            text = diagnostics.timings.logLine(),
            color = Color.White,
            style = textStyle,
            fontFamily = FontFamily.Monospace,
        )
        val ocr = diagnostics.lastOcr
        if (ocr != null) {
            Text(
                text = stringResource(R.string.debug_lines, diagnostics.lines.size, ocr.detectedLines),
                color = Color.White.copy(alpha = 0.8f),
                style = textStyle,
            )
        }
        Column(
            modifier = Modifier
                .heightIn(max = 220.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            for (line in diagnostics.lines) {
                Text(
                    text = String.format(Locale.ROOT, "%.2f  ", line.confidence) + line.text,
                    color = if (line.confidence < LOW_CONFIDENCE) Color(0xFFFFB74D) else Color.White,
                    style = textStyle,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

/**
 * Lines below this confidence are highlighted in the overlay.
 *
 * 置信度低于此值的行在浮层中高亮显示。
 */
private const val LOW_CONFIDENCE = 0.8f
