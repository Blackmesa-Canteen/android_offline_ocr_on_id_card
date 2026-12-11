package io.github.blackmesacanteen.idcardocr.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import io.github.blackmesacanteen.idcardocr.core.idcard.BackField
import io.github.blackmesacanteen.idcardocr.core.idcard.CardField
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardBack
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardFront
import io.github.blackmesacanteen.idcardocr.core.idcard.ParseWarning
import io.github.blackmesacanteen.idcardocr.scan.IncompleteReason
import io.github.blackmesacanteen.idcardocr.scan.IncompleteScan

/**
 * The recognised fields. The ID number (also an invalid one) is masked until tapped; the reveal
 * state is not saved anywhere. "Scan again" and Back drop the data. (The whole window is
 * FLAG_SECURE, see MainActivity.)
 *
 * With [incomplete] (the scan timed out) the title says so, each value is marked ✓ (confirmed) or
 * … (leading but not confirmed), an invalid ID number is shown with its problem, and the reasons
 * the scan did not complete are listed.
 *
 * 显示识别出的各字段。身份号码（包括无效号码）在点按之前保持打码；显示状态不会保存到任何地方。
 * "重新扫描"和返回键会丢弃数据。（整个窗口都设置了 FLAG_SECURE，见 MainActivity。）
 *
 * 有 [incomplete]（扫描超时）时，标题会说明，每个值标注 ✓（已确认）或 …（领先但未确认），无效身份
 * 号码会连同其问题一起显示，并列出扫描未完成的原因。
 */
@Composable
fun ResultScreen(
    card: IdCardFront?,
    onScanAgain: () -> Unit,
    incomplete: IncompleteScan? = null,
    back: IdCardBack? = null,
) {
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
                text = stringResource(if (incomplete == null) R.string.result_title else R.string.result_incomplete_title),
                style = MaterialTheme.typography.headlineSmall,
            )
            if (incomplete != null) {
                Reasons(incomplete.reasons)
                Text(
                    text = stringResource(R.string.result_incomplete_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (card != null) {
                SideTitle(R.string.result_front_title)
                for (field in CardField.entries.filter { it != CardField.ID_NUMBER }) {
                    Field(stringResource(field.labelRes()), fieldText(card, field), mark = incomplete?.let { { VoteMark(it.votes[field], MaterialTheme.colorScheme.primary) } })
                }

                val hasId = card.idNumber != null || card.invalidIdNumber != null
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            enabled = hasId,
                            onClickLabel = stringResource(
                                if (revealed) R.string.id_number_hide else R.string.id_number_show,
                            ),
                            role = Role.Button,
                        ) { revealed = !revealed },
                ) {
                    Field(
                        stringResource(R.string.field_id_number),
                        fieldText(card, CardField.ID_NUMBER, revealId = revealed),
                        monospace = true,
                        mark = incomplete?.let { { VoteMark(it.votes[CardField.ID_NUMBER], MaterialTheme.colorScheme.primary) } },
                    )
                    if (card.idNumber == null) {
                        card.invalidIdNumber?.let {
                            Text(
                                text = stringResource(it.error.messageRes()),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    if (hasId) {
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

            }
            if (back != null) {
                SideTitle(R.string.result_back_title)
                for (field in BackField.entries) {
                    Field(
                        stringResource(field.labelRes()),
                        backFieldText(back, field),
                        mark = incomplete?.let { { VoteMark(it.backVotes[field], MaterialTheme.colorScheme.primary) } },
                    )
                }
                if (back.warnings.isNotEmpty()) {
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
                            back.warnings.sorted().forEach { warning ->
                                Text("• " + stringResource(warning.messageRes()))
                            }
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
private fun Field(
    label: String,
    value: String?,
    monospace: Boolean = false,
    mark: (@Composable () -> Unit)? = null,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = value ?: stringResource(R.string.field_missing),
                style = MaterialTheme.typography.bodyLarge,
                fontFamily = if (monospace) FontFamily.Monospace else null,
                color = if (value == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (value != null) mark?.invoke()
        }
        HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
    }
}

/**
 * The reasons a scan did not complete, in words.
 *
 * 扫描未完成的原因（文字）。
 */
@Composable
private fun Reasons(reasons: List<IncompleteReason>) {
    if (reasons.isEmpty()) return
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
                text = stringResource(R.string.result_reasons_title),
                style = MaterialTheme.typography.titleSmall,
            )
            for (reason in reasons) {
                val text = when (reason) {
                    IncompleteReason.NoCard -> stringResource(R.string.reason_no_card)
                    is IncompleteReason.LastFrame -> stringResource(reason.hint.messageRes())
                    is IncompleteReason.IdNumberInvalid ->
                        stringResource(R.string.reason_id_invalid, stringResource(reason.error.messageRes()))
                    is IncompleteReason.NotStable ->
                        stringResource(R.string.reason_not_stable, stringResource(reason.field.labelRes()))
                    is IncompleteReason.NotFound ->
                        stringResource(R.string.reason_not_found, stringResource(reason.field.labelRes()))
                    is IncompleteReason.BackNotStable ->
                        stringResource(R.string.reason_not_stable, stringResource(reason.field.labelRes()))
                    is IncompleteReason.BackNotFound ->
                        stringResource(R.string.reason_not_found, stringResource(reason.field.labelRes()))
                }
                Text("• $text")
            }
        }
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

/**
 * The heading of one side's section.
 *
 * 某一面区块的标题。
 */
@Composable
private fun SideTitle(@StringRes title: Int) {
    Text(
        text = stringResource(title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp),
    )
}
