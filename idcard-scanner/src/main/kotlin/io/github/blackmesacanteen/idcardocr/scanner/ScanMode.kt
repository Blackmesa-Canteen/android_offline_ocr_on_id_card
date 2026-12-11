package io.github.blackmesacanteen.idcardocr.scanner

import io.github.blackmesacanteen.idcardocr.core.idcard.CardSide
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardBack
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardFront

/**
 * Which sides of the card a scan reads.
 *
 * 一次扫描读取卡片的哪几面。
 */
public enum class ScanMode(internal val sides: Set<CardSide>) {
    /**
     * The photo side only.
     *
     * 只读人像面。
     */
    FRONT(setOf(CardSide.FRONT)),

    /**
     * The national emblem side only.
     *
     * 只读国徽面。
     */
    BACK(setOf(CardSide.BACK)),

    /**
     * Both sides, in either order; the scanner tells them apart by their labels.
     *
     * 两面都读，顺序不限；扫描器根据标签区分两面。
     */
    BOTH(setOf(CardSide.FRONT, CardSide.BACK)),
}

/**
 * The sides read so far. A side is null until it is complete.
 *
 * 目前已读完的面。某一面完成之前为 null。
 *
 * @property front the photo side; personal data that must stay in memory. / 人像面；属于个人数据，
 *   只能保存在内存中。
 * @property back the national emblem side. / 国徽面。
 */
public class ScanResult(
    public val front: IdCardFront? = null,
    public val back: IdCardBack? = null,
) {
    /**
     * The sides that are complete.
     *
     * 已完成的面。
     */
    public val sides: Set<CardSide>
        get() = buildSet {
            if (front != null) add(CardSide.FRONT)
            if (back != null) add(CardSide.BACK)
        }

    /**
     * Equal when [front] and [back] are equal.
     *
     * [front] 和 [back] 都相等时即相等。
     */
    override fun equals(other: Any?): Boolean =
        other is ScanResult && front == other.front && back == other.back

    /**
     * Hash of [front] and [back].
     *
     * [front] 与 [back] 的哈希值。
     */
    override fun hashCode(): Int = 31 * (front?.hashCode() ?: 0) + (back?.hashCode() ?: 0)

    /**
     * Masked through [IdCardFront.toString] and [IdCardBack.toString].
     *
     * 经由 [IdCardFront.toString] 和 [IdCardBack.toString] 脱敏。
     */
    override fun toString(): String = "ScanResult(front=$front, back=$back)"
}
