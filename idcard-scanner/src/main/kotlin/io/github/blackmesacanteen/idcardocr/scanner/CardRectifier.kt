package io.github.blackmesacanteen.idcardocr.scanner

import android.graphics.Bitmap
import io.github.blackmesacanteen.idcardocr.core.geometry.Quad

/**
 * Port: finds the card in a frame and returns it upright, in the ISO/IEC 7810 ID-1 aspect ratio
 * (85.6 × 54 mm), for example by fitting the card's corners and applying a perspective transform.
 *
 * Contract for implementations:
 * - Threading: called on the thread that drives [IdCardScanner], one call at a time.
 * - Ownership: the frame belongs to the caller; do not recycle it or keep a reference to it.
 *   Return either the frame itself (then it stays the caller's) or a new bitmap, which the
 *   scanner then owns and recycles once it is done with it.
 * - Privacy: memory only, as for [OcrEngine].
 * - If the implementation holds resources, also implement [AutoCloseable]: [IdCardScanner.close]
 *   then closes it.
 *
 * 端口：在一帧中找到卡片，并以 ISO/IEC 7810 ID-1 宽高比（85.6 × 54 mm）摆正后返回，例如通过拟合
 * 卡片四角并做透视变换。
 *
 * 实现须遵守的约定：
 * - 线程：在驱动 [IdCardScanner] 的线程上调用，每次只有一个调用。
 * - 所有权：帧归调用方所有；不要 recycle 它或保留它的引用。要么返回帧本身（此时仍归调用方），要么
 *   返回新的 bitmap，由扫描器拥有并在用完后 recycle。
 * - 隐私：只在内存中处理，与 [OcrEngine] 相同。
 * - 若实现持有资源，请同时实现 [AutoCloseable]：[IdCardScanner.close] 会关闭它。
 */
public interface CardRectifier {
    /**
     * Returns the upright card found in [frame], or null if there is no card in it.
     *
     * 返回在 [frame] 中找到并摆正的卡片；若其中没有卡片则返回 null。
     *
     * @param frame the camera frame; owned by the caller, read-only for this call. / 相机帧；归
     *   调用方所有，本次调用中只读。
     */
    public fun rectify(frame: Bitmap): RectifiedCard?
}

/**
 * An upright card image produced by a [CardRectifier].
 *
 * Ownership: if [bitmap] is not the frame that was passed to [CardRectifier.rectify], it is a new
 * bitmap that the receiver ([IdCardScanner]) owns and recycles.
 *
 * [CardRectifier] 生成的摆正后的卡片图像。
 *
 * 所有权：若 [bitmap] 不是传给 [CardRectifier.rectify] 的那一帧，它就是新的 bitmap，由接收方
 * （[IdCardScanner]）拥有并负责 recycle。
 *
 * @property bitmap the upright card, ID-1 aspect ratio. / 摆正后的卡片，ID-1 宽高比。
 * @property corners where the card was found, in the frame's pixel coordinates; null if the
 *   rectifier does not know (for example [PassThroughRectifier]). When it is set, [bitmap] must be
 *   exactly the upright card, edge to edge: [IdCardScanner] then drops OCR lines outside the
 *   card's field areas ([io.github.blackmesacanteen.idcardocr.core.idcard.CardLayout]). / 卡片在帧
 *   中的位置（帧的像素坐标）；矫正器不知道时为 null（例如 [PassThroughRectifier]）。设置了该值时，
 *   [bitmap] 必须恰好是摆正的整张卡片（边缘对齐）：[IdCardScanner] 随后会丢弃卡片字段区域之外的
 *   OCR 文本行（[io.github.blackmesacanteen.idcardocr.core.idcard.CardLayout]）。
 */
public class RectifiedCard(
    public val bitmap: Bitmap,
    public val corners: Quad? = null,
)

/**
 * The default [CardRectifier]: assumes the frame already is the upright card (for example a crop
 * to an on-screen guide) and returns it unchanged. Stateless and thread-safe.
 *
 * 默认的 [CardRectifier]：假定帧本身已是摆正的卡片（例如按屏幕取景框裁剪的结果），原样返回。无状态，
 * 线程安全。
 */
public object PassThroughRectifier : CardRectifier {
    /**
     * Returns [frame] itself, which stays owned by the caller.
     *
     * 返回 [frame] 本身，仍归调用方所有。
     */
    override fun rectify(frame: Bitmap): RectifiedCard = RectifiedCard(frame)
}
