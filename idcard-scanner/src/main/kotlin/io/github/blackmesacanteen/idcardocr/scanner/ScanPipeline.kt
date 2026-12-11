package io.github.blackmesacanteen.idcardocr.scanner

import io.github.blackmesacanteen.idcardocr.core.idcard.BackField
import io.github.blackmesacanteen.idcardocr.core.idcard.BackFrameVoter
import io.github.blackmesacanteen.idcardocr.core.idcard.BackVoteResult
import io.github.blackmesacanteen.idcardocr.core.idcard.CardLayout
import io.github.blackmesacanteen.idcardocr.core.idcard.CardSide
import io.github.blackmesacanteen.idcardocr.core.idcard.CardSideDetector
import io.github.blackmesacanteen.idcardocr.core.idcard.FrameVoter
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardBackParser
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardFront
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardFrontParser
import io.github.blackmesacanteen.idcardocr.core.idcard.PartialResult
import io.github.blackmesacanteen.idcardocr.core.idcard.VoteResult
import io.github.blackmesacanteen.idcardocr.core.ocr.TextLine
import java.util.Collections
import java.util.IdentityHashMap

/**
 * The per-frame logic of [IdCardScanner], generic over the image type [I] so that it runs in
 * plain JVM unit tests: `android.graphics.Bitmap` cannot be created or recycled there (the
 * unit-test android.jar only has stubs). [IdCardScanner] instantiates it with `Bitmap`.
 *
 * Same contracts as [IdCardScanner]: single-threaded, never logs, and releases only the images it
 * owns (a rectified image that is not the input frame).
 *
 * [IdCardScanner] 的逐帧逻辑，对图像类型 [I] 泛型化，以便在普通 JVM 单元测试中运行：在那里无法
 * 创建或 recycle `android.graphics.Bitmap`（单元测试用的 android.jar 只有桩实现）。[IdCardScanner]
 * 以 `Bitmap` 实例化它。
 *
 * 约定与 [IdCardScanner] 相同：单线程使用，从不写日志，只释放自己拥有的图像（不是输入帧的矫正
 * 图像）。
 *
 * With [ScanMode.BOTH] each frame goes to the parser and voter of the side it shows (told by
 * [CardSideDetector]; a frame without labels counts for the side still needed, front first). A
 * frame showing a side that is already done, or not wanted, is rejected with
 * [FrameHint.TURN_CARD].
 *
 * When the rectifier found the card ([CardImage.rectified]), lines outside every field area of
 * that side are dropped before parsing ([CardLayout]); a frame passed on unrectified is parsed
 * whole, since the areas would not fit it.
 *
 * 在 [ScanMode.BOTH] 下，每一帧交给它所显示那一面的解析器和投票器（由 [CardSideDetector] 判断；
 * 没有标签的帧计入仍需读取的那一面，正面优先）。显示已完成或不需要那一面的帧以
 * [FrameHint.TURN_CARD] 拒绝。
 *
 * 若矫正器找到了卡片（[CardImage.rectified]），该面所有字段区域之外的文本行在解析前被丢弃
 * （[CardLayout]）；未经矫正直接传下来的帧整体解析，因为这些区域与它对不上。
 *
 * @param timeoutNanos how long one side may take from its first accepted frame; see
 *   [IdCardScanner]. / 每一面从第一帧被接受起可用的时长；见 [IdCardScanner]。
 * @param nanoTime a monotonic clock in nanoseconds; injectable for tests. / 以纳秒为单位的单调
 *   时钟；可在测试中注入。
 */
internal class ScanPipeline<I : Any>(
    private val isSteady: () -> Boolean = { true },
    private val rectify: (I) -> CardImage<I>?,
    private val checkQuality: (I) -> FrameQuality,
    private val recognize: (I) -> List<TextLine>,
    private val release: (I) -> Unit,
    private val parser: IdCardFrontParser,
    private val voter: FrameVoter,
    closeables: List<AutoCloseable>,
    private val timeoutNanos: Long = Long.MAX_VALUE,
    private val nanoTime: () -> Long = System::nanoTime,
    private val mode: ScanMode = ScanMode.FRONT,
    private val backParser: IdCardBackParser = IdCardBackParser(),
    private val backVoter: BackFrameVoter = BackFrameVoter(),
) : AutoCloseable {
    init {
        require(timeoutNanos > 0) { "timeout must be positive" }
    }

    /**
     * When the first accepted frame of the current side was read ([nanoTime]), or null before it.
     *
     * 当前这一面第一帧被接受的时间（[nanoTime]）；在此之前为 null。
     */
    private var startedAt: Long? = null

    /**
     * The last front and back votes of the current side, kept for live feedback and
     * [ScanProgress.TimedOut]; memory only.
     *
     * 当前这一面最后一次的正面和背面投票，用于实时反馈和 [ScanProgress.TimedOut]；只在内存中。
     */
    private var lastFront: VoteResult? = null
    private var lastBack: BackVoteResult? = null

    /**
     * The sides completed in the current scan; memory only.
     *
     * 当前扫描中已完成的面；只在内存中。
     */
    private var completed = ScanResult()

    /**
     * The ports to close, each once even if it fills several roles.
     *
     * 需要关闭的端口；即使一个对象承担多个角色，也只关闭一次。
     */
    private val closeables: List<AutoCloseable> =
        Collections.newSetFromMap(IdentityHashMap<AutoCloseable, Boolean>())
            .let { seen -> closeables.filter { seen.add(it) } }

    private var closed = false

    /**
     * See [IdCardScanner.process].
     *
     * 见 [IdCardScanner.process]。
     */
    fun process(frame: I): ScanProgress {
        check(!closed) { "scanner is closed" }
        // Cheapest check first: a frame taken while the phone moves is blurred.
        // 最便宜的检查放在最前：手机移动时拍到的帧是模糊的。
        if (!isSteady()) return rejected(FrameHint.HOLD_STILL)
        val card = rectify(frame) ?: return rejected(FrameHint.NO_CARD)
        val (weight, recognized) = try {
            val quality = checkQuality(card.image)
            if (!quality.accepted) return rejected(quality.hint)
            quality.sharpness to recognize(card.image)
        } finally {
            if (card.image !== frame) release(card.image)
        }
        val side = sideFor(CardSideDetector.detect(recognized)) ?: return rejected(FrameHint.TURN_CARD)
        // The layout fits only a card the rectifier found; the side detector sees every line.
        // 版面只适用于矫正器找到的卡片；卡面判断使用所有文本行。
        val lines = if (card.rectified) CardLayout.filter(recognized, side, card.width, card.height) else recognized
        if (startedAt == null) startedAt = nanoTime()
        when (side) {
            CardSide.FRONT -> {
                val vote = voter.add(parser.parse(lines), weight)
                lastFront = vote
                if (vote.isComplete) return sideComplete(ScanResult(front = vote.card, back = completed.back), side)
            }
            CardSide.BACK -> {
                val vote = backVoter.add(backParser.parse(lines), weight)
                lastBack = vote
                if (vote.isComplete) return sideComplete(ScanResult(front = completed.front, back = vote.card), side)
            }
        }
        return timedOut(FrameHint.NONE) ?: inProgress(side)
    }

    /**
     * The side a frame counts for: the detected side if it is still needed, the side still needed
     * (front first) if none was detected, or null if the frame shows a side that is not needed.
     *
     * 一帧计入的那一面：若检测到的那一面仍需读取则为该面；未检测到时为仍需读取的那一面（正面优先）；
     * 若该帧显示的是不需要的那一面则为 null。
     */
    private fun sideFor(detected: CardSide?): CardSide? = when (detected) {
        null -> currentSide()
        in pending() -> detected
        else -> null
    }

    private fun pending(): Set<CardSide> = mode.sides - completed.sides

    private fun currentSide(): CardSide = if (CardSide.FRONT in pending()) CardSide.FRONT else CardSide.BACK

    private fun sideComplete(result: ScanResult, side: CardSide): ScanProgress {
        completed = result
        resetSide()
        val next = pending().firstOrNull()
        if (next == null) {
            reset()
            return ScanProgress.Complete(result)
        }
        return ScanProgress.SideComplete(side, next, result)
    }

    private fun inProgress(side: CardSide): ScanProgress.InProgress = ScanProgress.InProgress(
        side = side,
        stableFields = lastFront?.stableFields.orEmpty(),
        required = VoteResult.REQUIRED_FIELDS,
        partial = lastFront?.partial ?: EMPTY_PARTIAL,
        backStableFields = lastBack?.stableFields.orEmpty(),
        backPartial = lastBack?.partial,
        completed = completed,
    )

    private fun rejected(hint: FrameHint): ScanProgress = timedOut(hint) ?: ScanProgress.Rejected(hint)

    private fun timedOut(lastHint: FrameHint): ScanProgress.TimedOut? {
        val start = startedAt ?: return null
        if (nanoTime() - start < timeoutNanos) return null
        val pending = pending()
        val result = ScanProgress.TimedOut(
            side = currentSide(),
            partial = lastFront?.partial ?: EMPTY_PARTIAL,
            missing = if (CardSide.FRONT in pending) {
                VoteResult.REQUIRED_FIELDS - lastFront?.stableFields.orEmpty()
            } else {
                emptySet()
            },
            lastHint = lastHint,
            backPartial = lastBack?.partial,
            missingBack = if (CardSide.BACK in pending) {
                BackField.entries.toSet() - lastBack?.stableFields.orEmpty()
            } else {
                emptySet()
            },
            completed = completed,
        )
        reset()
        return result
    }

    /**
     * Forgets the frames of the side being read and restarts its time-out.
     *
     * 清除正在读取那一面的帧，并重新开始计时。
     */
    private fun resetSide() {
        voter.reset()
        backVoter.reset()
        startedAt = null
        lastFront = null
        lastBack = null
    }

    /**
     * See [IdCardScanner.reset]: forgets everything, including completed sides.
     *
     * 见 [IdCardScanner.reset]：清除所有内容，包括已完成的面。
     */
    fun reset() {
        resetSide()
        completed = ScanResult()
    }

    override fun close() {
        if (closed) return
        closed = true
        reset()
        var failure: Exception? = null
        for (closeable in closeables) {
            try {
                closeable.close()
            } catch (e: Exception) {
                failure?.addSuppressed(e) ?: run { failure = e }
            }
        }
        failure?.let { throw it }
    }

    private companion object {
        val EMPTY_PARTIAL = PartialResult(IdCardFront(), emptyMap())
    }
}

/**
 * The image a [ScanPipeline] reads, as its rectify step returns it.
 *
 * [ScanPipeline] 读取的图像，即其矫正步骤的返回值。
 *
 * @property image the image to check and recognise; released after the frame if it is not the
 *   frame itself. / 要检查和识别的图像；若不是帧本身，在该帧处理完后释放。
 * @property rectified true if the rectifier found the card and [image] is the upright card edge
 *   to edge, so the [CardLayout] filter applies; false for a frame passed on as it is. / 若矫正器
 *   找到了卡片且 [image] 恰好是摆正的整张卡片，则为 true，此时使用 [CardLayout] 过滤；原样传下来的
 *   帧为 false。
 * @property width width of [image] in pixels; used only when [rectified]. / [image] 的宽度（像素）；
 *   只在 [rectified] 时使用。
 * @property height height of [image] in pixels; used only when [rectified]. / [image] 的高度
 *   （像素）；只在 [rectified] 时使用。
 */
internal class CardImage<I : Any>(
    val image: I,
    val rectified: Boolean,
    val width: Int,
    val height: Int,
)
