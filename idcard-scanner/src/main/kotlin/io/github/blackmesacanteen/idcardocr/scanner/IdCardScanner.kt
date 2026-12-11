package io.github.blackmesacanteen.idcardocr.scanner

import android.graphics.Bitmap
import io.github.blackmesacanteen.idcardocr.core.idcard.BackFrameVoter
import io.github.blackmesacanteen.idcardocr.core.idcard.FrameVoter
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardBackParser
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardFrontParser

/**
 * The scan use case: turns a stream of camera frames into one [ScanProgress.Complete] result, or
 * [ScanProgress.TimedOut] with what was read if no complete result is found within [timeoutMillis]
 * of the first accepted frame.
 * For each frame: [MotionGate] → [CardRectifier] → [FrameQualityGate] → [OcrEngine] →
 * [IdCardFrontParser] → [FrameVoter], with the gate's [FrameQuality.sharpness] as the frame's vote
 * weight. If the rectifier found the card ([RectifiedCard.corners] not null), OCR lines outside
 * the field areas of the side shown are dropped before parsing
 * ([io.github.blackmesacanteen.idcardocr.core.idcard.CardLayout]).
 *
 * Threading: single-threaded by contract. Call [process], [reset] and [close] from one thread at
 * a time (in practice the camera analysis thread); the scanner does no locking, and it calls the
 * ports only on the calling thread. The returned [ScanProgress] values are immutable and may be
 * handed to other threads.
 *
 * Bitmap ownership:
 * - The frame passed to [process] stays the caller's; the scanner never recycles it and keeps no
 *   reference to it after the call.
 * - A bitmap returned by the [CardRectifier] that is not the frame itself is owned by the scanner,
 *   which recycles it before [process] returns, also when a port throws.
 * - The gate and the engine only read the card image during their call.
 *
 * Port ownership: the scanner owns the ports. [close] closes the [OcrEngine], and the
 * [CardRectifier], [FrameQualityGate] and [MotionGate] too if they implement [AutoCloseable].
 *
 * Privacy: the scanner keeps recognised data only in memory, for at most the vote window, and
 * never logs it or writes it anywhere.
 *
 * 扫描用例：把相机帧序列转换为一个 [ScanProgress.Complete] 结果；若从第一帧被接受起
 * [timeoutMillis] 内仍未得到完整结果，则返回带有已读内容的 [ScanProgress.TimedOut]。每一帧依次经过 [MotionGate] →
 * [CardRectifier] → [FrameQualityGate] → [OcrEngine] → [IdCardFrontParser] → [FrameVoter]，并以质量门的
 * [FrameQuality.sharpness] 作为该帧的投票权重。若矫正器找到了卡片（[RectifiedCard.corners] 不为
 * null），所示那一面字段区域之外的 OCR 文本行在解析前被丢弃
 * （[io.github.blackmesacanteen.idcardocr.core.idcard.CardLayout]）。
 *
 * 线程：约定为单线程使用。[process]、[reset] 和 [close] 同一时间只能由一个线程调用（实际中是相机
 * 分析线程）；扫描器不加锁，且只在调用线程上调用各端口。返回的 [ScanProgress] 不可变，可以交给
 * 其他线程。
 *
 * Bitmap 所有权：
 * - 传给 [process] 的帧仍归调用方所有；扫描器从不 recycle 它，调用结束后也不保留其引用。
 * - [CardRectifier] 返回的 bitmap 若不是帧本身，则归扫描器所有，扫描器会在 [process] 返回前将其
 *   recycle，端口抛出异常时也是如此。
 * - 质量门和引擎只在各自调用期间读取卡片图像。
 *
 * 端口所有权：扫描器拥有各端口。[close] 会关闭 [OcrEngine]；若 [CardRectifier]、[FrameQualityGate]
 * 和 [MotionGate] 实现了 [AutoCloseable]，也会一并关闭。
 *
 * 隐私：扫描器只在内存中保存识别出的数据，最多保存一个投票窗口，从不写入日志或任何其他地方。
 *
 * @param engine the OCR adapter; closed by [close]. / OCR 适配器；由 [close] 关闭。
 * @param rectifier finds and straightens the card; by default the frame is used as is. / 查找并
 *   摆正卡片；默认直接使用帧本身。
 * @param qualityGate accepts or rejects each card image and weights its vote; by default every
 *   image is accepted at full weight. / 接受或拒绝每张卡片图像并给出投票权重；默认以满权重接受
 *   所有图像。
 * @param motionGate asked first for every frame; a frame taken while the device moves is skipped
 *   with [FrameHint.HOLD_STILL]. By default every frame is read. / 对每一帧最先询问；设备移动时
 *   拍到的帧会被跳过，并给出 [FrameHint.HOLD_STILL]。默认识别每一帧。
 * @param parser turns OCR lines of the front into fields. / 把正面的 OCR 文本行解析为字段。
 * @param requiredVotes the total vote weight a field value needs to be stable. / 字段值稳定所需的
 *   投票权重总和。
 * @param voteWindow how many recent accepted frames are voted on. / 参与投票的最近已接受帧数。
 * @param timeoutMillis how long each side may take, counted from its first accepted frame (one
 *   that passed the quality gate and was read); [Long.MAX_VALUE] for no time-out. Measured with
 *   [System.nanoTime]. / 每一面可用的时长，从该面第一帧被接受（通过质量门并完成识别）起计算；
 *   [Long.MAX_VALUE] 表示不超时。用 [System.nanoTime] 计时。
 * @param mode which sides to read; [ScanMode.BOTH] reads both in either order and reports
 *   [ScanProgress.SideComplete] in between. / 读取哪几面；[ScanMode.BOTH] 以任意顺序读取两面，并在
 *   中间报告 [ScanProgress.SideComplete]。
 * @param backParser turns OCR lines of the back into fields. / 把背面的 OCR 文本行解析为字段。
 * @throws IllegalArgumentException unless 1 <= [requiredVotes] <= [voteWindow] and
 *   [timeoutMillis] > 0. / 不满足 1 <= [requiredVotes] <= [voteWindow] 且 [timeoutMillis] > 0 时
 *   抛出。
 */
public class IdCardScanner(
    engine: OcrEngine,
    rectifier: CardRectifier = PassThroughRectifier,
    qualityGate: FrameQualityGate = AcceptAllGate,
    parser: IdCardFrontParser = IdCardFrontParser(),
    requiredVotes: Int = FrameVoter.DEFAULT_REQUIRED,
    voteWindow: Int = FrameVoter.DEFAULT_WINDOW,
    timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
    motionGate: MotionGate = AlwaysSteady,
    mode: ScanMode = ScanMode.FRONT,
    backParser: IdCardBackParser = IdCardBackParser(),
) : AutoCloseable {
    init {
        require(timeoutMillis > 0) { "timeoutMillis must be positive" }
    }

    private val pipeline = ScanPipeline<Bitmap>(
        isSteady = motionGate::isSteady,
        rectify = { frame ->
            rectifier.rectify(frame)?.let { CardImage(it.bitmap, it.corners != null, it.bitmap.width, it.bitmap.height) }
        },
        checkQuality = qualityGate::check,
        recognize = engine::recognize,
        release = Bitmap::recycle,
        parser = parser,
        voter = FrameVoter(requiredVotes, voteWindow),
        closeables = listOf(engine, rectifier, qualityGate, motionGate).filterIsInstance<AutoCloseable>(),
        timeoutNanos = if (timeoutMillis >= Long.MAX_VALUE / NANOS_PER_MILLI) Long.MAX_VALUE else timeoutMillis * NANOS_PER_MILLI,
        mode = mode,
        backParser = backParser,
        backVoter = BackFrameVoter(requiredVotes, voteWindow),
    )

    /**
     * Reads one frame and adds it to the vote. After [ScanProgress.Complete] or
     * [ScanProgress.TimedOut] the vote starts over. The time-out is checked on every call, also
     * for a rejected frame, once the first frame has been accepted.
     * If a port throws, the exception propagates, the frame is not counted, and the scanner stays
     * usable.
     *
     * 识别一帧并加入投票。返回 [ScanProgress.Complete] 或 [ScanProgress.TimedOut] 后投票重新开始。
     * 第一帧被接受后，每次调用都会检查是否超时，帧被拒绝时也是如此。若某个端口抛出异常，异常会
     * 向上传递，该帧不计入投票，扫描器仍可继续使用。
     *
     * @param frame a camera frame, ideally already cropped to the card; owned by the caller and
     *   not recycled. / 相机帧，最好已裁剪到卡片区域；归调用方所有，扫描器不会 recycle 它。
     * @throws IllegalStateException after [close]. / 在 [close] 之后调用时抛出。
     * @throws IllegalArgumentException if [frame] is already recycled. / [frame] 已被 recycle 时
     *   抛出。
     */
    public fun process(frame: Bitmap): ScanProgress {
        require(!frame.isRecycled) { "frame is recycled" }
        return pipeline.process(frame)
    }

    /**
     * Forgets all frames voted on so far and stops the time-out clock, for example when the user
     * starts a new scan.
     *
     * 清除目前已投票的所有帧并停止超时计时，例如用户开始新的扫描时。
     */
    public fun reset() {
        pipeline.reset()
    }

    /**
     * Forgets all frames and closes the ports (see the class documentation). Idempotent; call it
     * on the thread that called [process]. If closing a port fails, the others are still closed
     * and the first exception is rethrown.
     *
     * 清除所有帧并关闭各端口（见类说明）。可重复调用；请在调用 [process] 的线程上调用。若关闭某个
     * 端口失败，其余端口仍会被关闭，并重新抛出第一个异常。
     */
    override fun close() {
        pipeline.close()
    }

    /**
     * Defaults.
     *
     * 默认值。
     */
    public companion object {
        /**
         * Default time-out of one scan: 15 seconds from the first accepted frame.
         *
         * 一次扫描的默认超时：从第一帧被接受起 15 秒。
         */
        public const val DEFAULT_TIMEOUT_MILLIS: Long = 15_000L

        private const val NANOS_PER_MILLI = 1_000_000L
    }
}
