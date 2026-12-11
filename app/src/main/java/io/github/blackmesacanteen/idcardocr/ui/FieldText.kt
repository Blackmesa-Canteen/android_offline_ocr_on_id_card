package io.github.blackmesacanteen.idcardocr.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.blackmesacanteen.idcardocr.R
import io.github.blackmesacanteen.idcardocr.core.idcard.CardField
import io.github.blackmesacanteen.idcardocr.core.idcard.FieldVote
import io.github.blackmesacanteen.idcardocr.core.idcard.Gender
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardFront
import io.github.blackmesacanteen.idcardocr.core.idcard.IdNumberError
import io.github.blackmesacanteen.idcardocr.core.idcard.PartialResult
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

/**
 * The label of a field.
 *
 * 字段的标签。
 */
@StringRes
internal fun CardField.labelRes(): Int = when (this) {
    CardField.NAME -> R.string.field_name
    CardField.GENDER -> R.string.field_gender
    CardField.ETHNICITY -> R.string.field_ethnicity
    CardField.BIRTH_DATE -> R.string.field_birth_date
    CardField.ADDRESS -> R.string.field_address
    CardField.ID_NUMBER -> R.string.field_id_number
}

/**
 * The words for an ID number validation error.
 *
 * 身份号码校验错误对应的文字。
 */
@StringRes
internal fun IdNumberError.messageRes(): Int = when (this) {
    IdNumberError.CHECKSUM -> R.string.id_error_checksum
    IdNumberError.INVALID_DATE -> R.string.id_error_invalid_date
    IdNumberError.FUTURE_DATE -> R.string.id_error_future_date
    IdNumberError.FORMAT -> R.string.id_error_format
}

/**
 * The text shown for [field] of [card], or null if it was not read. The ID number (valid or not)
 * is masked unless [revealId].
 *
 * [card] 中 [field] 的显示文本；未读出时为 null。身份号码（无论是否有效）除非 [revealId] 否则打码。
 */
@Composable
internal fun fieldText(card: IdCardFront, field: CardField, revealId: Boolean = false): String? = when (field) {
    CardField.NAME -> card.name
    CardField.GENDER -> card.gender?.let {
        stringResource(if (it == Gender.MALE) R.string.gender_male else R.string.gender_female)
    }
    CardField.ETHNICITY -> card.ethnicity
    CardField.BIRTH_DATE -> card.birthDate?.let { DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).format(it) }
    CardField.ADDRESS -> card.address
    CardField.ID_NUMBER -> card.idNumber?.let { if (revealId) it.value else it.masked() }
        ?: card.invalidIdNumber?.let { if (revealId) it.text else it.masked() }
}

/**
 * "✓" for a confirmed value, "…" for a leading one, with a spoken description.
 *
 * 已确认的值显示 "✓"，领先的值显示 "…"，并带有朗读描述。
 */
@Composable
internal fun VoteMark(vote: FieldVote?, color: Color) {
    if (vote == null) return
    val description = if (vote.isStable) {
        stringResource(R.string.field_confirmed)
    } else {
        stringResource(R.string.field_reading, (vote.share * 100).roundToInt())
    }
    Text(
        text = if (vote.isStable) "✓" else "…",
        color = color,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.semantics { contentDescription = description },
    )
}

/**
 * The fields read so far, shown over the camera preview while scanning: the leading value of each
 * field with ✓ (confirmed) or … (still reading), the ID number masked, and what is wrong with an
 * invalid ID number. Rendered on screen only.
 *
 * 扫描时显示在相机预览上的目前已读出的字段：每个字段领先的值，并标注 ✓（已确认）或 …（识别中），
 * 身份号码打码显示，无效身份号码的问题也会说明。只渲染在屏幕上。
 */
@Composable
internal fun LiveFields(partial: PartialResult?, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for (field in CardField.entries) {
            val card = partial?.card
            val value = card?.let { fieldText(it, field) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(field.labelRes()),
                    color = Color.White.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.width(88.dp),
                )
                Text(
                    text = value ?: stringResource(R.string.field_not_read_yet),
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = if (field == CardField.ID_NUMBER) FontFamily.Monospace else null,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                VoteMark(partial?.votes?.get(field), Color(0xFF81C784))
            }
            if (field == CardField.ID_NUMBER && card?.idNumber == null) {
                card?.invalidIdNumber?.let {
                    Text(
                        text = stringResource(it.error.messageRes()),
                        color = Color(0xFFFFB74D),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 96.dp),
                    )
                }
            }
        }
    }
}
