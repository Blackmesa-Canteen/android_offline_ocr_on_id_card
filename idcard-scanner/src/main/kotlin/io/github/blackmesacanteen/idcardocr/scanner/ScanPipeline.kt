package io.github.blackmesacanteen.idcardocr.scanner

import io.github.blackmesacanteen.idcardocr.core.idcard.FrameVoter
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardFrontParser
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
 */
internal class ScanPipeline<I : Any>(
    private val rectify: (I) -> I?,
    private val checkQuality: (I) -> FrameQuality,
    private val recognize: (I) -> List<TextLine>,
    private val release: (I) -> Unit,
    private val parser: IdCardFrontParser,
    private val voter: FrameVoter,
    closeables: List<AutoCloseable>,
) : AutoCloseable {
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
        val card = rectify(frame) ?: return ScanProgress.Rejected(FrameHint.NO_CARD)
        val (weight, lines) = try {
            val quality = checkQuality(card)
            if (!quality.accepted) return ScanProgress.Rejected(quality.hint)
            quality.sharpness to recognize(card)
        } finally {
            // The frame stays the caller's; only a new image made by the rectifier is ours.
            // 帧仍归调用方所有；只有矫正器新建的图像归我们所有。
            if (card !== frame) release(card)
        }
        val vote = voter.add(parser.parse(lines), weight)
        if (vote.isComplete) {
            voter.reset()
            return ScanProgress.Complete(vote.card)
        }
        return ScanProgress.InProgress(vote.stableFields, VoteResult.REQUIRED_FIELDS)
    }

    /**
     * See [IdCardScanner.reset].
     *
     * 见 [IdCardScanner.reset]。
     */
    fun reset() {
        voter.reset()
    }

    /**
     * Closes every port, even if one fails; the first failure is rethrown with the others
     * suppressed. Idempotent.
     *
     * 关闭所有端口，即使其中某个失败；重新抛出第一个异常，其余作为 suppressed 附加。可重复调用。
     */
    override fun close() {
        if (closed) return
        closed = true
        voter.reset()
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
}
