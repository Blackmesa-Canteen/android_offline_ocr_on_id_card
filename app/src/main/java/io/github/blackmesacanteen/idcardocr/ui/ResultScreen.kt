package io.github.blackmesacanteen.idcardocr.ui

import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.blackmesacanteen.idcardocr.R
import io.github.blackmesacanteen.idcardocr.core.idcard.Gender
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardFront
import io.github.blackmesacanteen.idcardocr.core.idcard.ParseWarning
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * The recognised fields. The ID number is masked until tapped; the reveal state is not saved
 * anywhere. "Scan again" and Back drop the data. (The whole window is FLAG_SECURE, see
 * MainActivity.)
 *
 * 显示识别出的各字段。身份号码在点按之前保持打码；显示状态不会保存到任何地方。"重新扫描"和返回键会
 * 丢弃数据。（整个窗口都设置了 FLAG_SECURE，见 MainActivity。）
 */
@Composable
fun ResultScreen(card: IdCardFront, onScanAgain: () -> Unit) {
    BackHandler(onBack = onScanAgain)
    var revealed by remember { mutableStateOf(false) }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.result_title),
                style = MaterialTheme.typography.headlineSmall,
            )
            Field(stringResource(R.string.field_name), card.name)
            Field(
                stringResource(R.string.field_gender),
                card.gender?.let {
                    stringResource(if (it == Gender.MALE) R.string.gender_male else R.string.gender_female)
                },
            )
            Field(stringResource(R.string.field_ethnicity), card.ethnicity)
            Field(
                stringResource(R.string.field_birth_date),
                card.birthDate?.let { DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).format(it) },
            )
            Field(stringResource(R.string.field_address), card.address)

            val idNumber = card.idNumber
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        enabled = idNumber != null,
                        onClickLabel = stringResource(
                            if (revealed) R.string.id_number_hide else R.string.id_number_show,
                        ),
                        role = Role.Button,
                    ) { revealed = !revealed },
            ) {
                Field(
                    stringResource(R.string.field_id_number),
                    idNumber?.let { if (revealed) it.value else it.masked() },
                    monospace = true,
                )
                if (idNumber != null) {
                    Text(
                        text = stringResource(
                            if (revealed) R.string.id_number_tap_to_hide else R.string.id_number_tap_to_show,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (card.warnings.isNotEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.warnings_title),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        card.warnings.sorted().forEach { warning ->
                            Text("• " + stringResource(warning.messageRes()))
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Button(onClick = onScanAgain, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.scan_again))
            }
        }
    }
}

@Composable
private fun Field(label: String, value: String?, monospace: Boolean = false) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value ?: stringResource(R.string.field_missing),
            style = MaterialTheme.typography.bodyLarge,
            fontFamily = if (monospace) FontFamily.Monospace else null,
            color = if (value == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
    }
}

@StringRes
private fun ParseWarning.messageRes(): Int = when (this) {
    ParseWarning.GENDER_MISMATCH -> R.string.warning_gender_mismatch
    ParseWarning.BIRTH_DATE_MISMATCH -> R.string.warning_birth_date_mismatch
    ParseWarning.ID_NUMBER_INVALID -> R.string.warning_id_number_invalid
    ParseWarning.ID_NUMBER_CORRECTED -> R.string.warning_id_number_corrected
    ParseWarning.ETHNICITY_UNRECOGNIZED -> R.string.warning_ethnicity_unrecognized
}
