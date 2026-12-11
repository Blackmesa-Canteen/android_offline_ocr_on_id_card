package io.github.blackmesacanteen.idcardocr.scanner

import android.graphics.Bitmap
import java.util.Collections
import java.util.IdentityHashMap

/**
 * A [CardRectifier] decorator: asks [primary] first and, if it finds no card, asks [fallback]
 * (by default [PassThroughRectifier], which returns the frame unchanged).
 *
 * Why: rectifying the card (for example with an outline-based rectifier) makes OCR robust to
 * in-plane rotation, but finding the outline fails often on light backgrounds. Reading the
 * uncorrected frame is then better than rejecting it: the frame is usually already cropped to a
 * card-sized guide, and a roughly upright card reads about as well unrectified. In a local
 * evaluation (`tools/eval`, limited evidence) rectified and unrectified frames read about equally
 * well overall, while only rectified frames survived rotations of 12–35°.
 *
 * With a fallback that always returns a result, [IdCardScanner] never reports
 * [FrameHint.NO_CARD]; that hint remains for rectifiers used on their own.
 *
 * Ownership follows [CardRectifier]: the result is either a new bitmap made by [primary] or
 * [fallback], which the scanner owns and recycles, or the frame itself (from
 * [PassThroughRectifier]), which stays the caller's and is never recycled by the scanner (it
 * compares by identity). This class creates no bitmap of its own.
 *
 * Threading and privacy: as for [CardRectifier]. [close] closes [primary] and [fallback] if they
 * implement [AutoCloseable] (each once), so [IdCardScanner.close] reaches them through this
 * decorator.
 *
 * 一个 [CardRectifier] 装饰器：先询问 [primary]，若它找不到卡片，再询问 [fallback]（默认为
 * [PassThroughRectifier]，原样返回帧）。
 *
 * 原因：摆正卡片（例如用基于轮廓的矫正器）能使 OCR 不受平面内旋转影响，但在浅色背景上经常找不到
 * 轮廓。此时识别未矫正的帧比拒绝它更好：帧通常已裁剪到卡片大小的取景框，大致摆正的卡片不矫正也能
 * 识别得差不多。在本地评估（`tools/eval`，证据有限）中，矫正与未矫正的帧总体识别效果相当，但只有
 * 矫正后的帧能应对 12–35° 的旋转。
 *
 * 若 fallback 总是返回结果，[IdCardScanner] 就不会报告 [FrameHint.NO_CARD]；该提示仍用于单独使用的
 * 矫正器。
 *
 * 所有权遵循 [CardRectifier]：结果要么是 [primary] 或 [fallback] 新建的 bitmap，由扫描器拥有并
 * recycle；要么是帧本身（来自 [PassThroughRectifier]），仍归调用方所有，扫描器绝不会 recycle 它
 * （按引用比较）。本类自身不创建任何 bitmap。
 *
 * 线程和隐私：与 [CardRectifier] 相同。若 [primary] 和 [fallback] 实现了 [AutoCloseable]，[close]
 * 会关闭它们（各一次），因此 [IdCardScanner.close] 能经由本装饰器关闭它们。
 *
 * @param primary the rectifier to try first. / 首先尝试的矫正器。
 * @param fallback used when [primary] returns null. / [primary] 返回 null 时使用。
 */
public class FallbackCardRectifier(
    private val primary: CardRectifier,
    private val fallback: CardRectifier = PassThroughRectifier,
) : CardRectifier, AutoCloseable {
    /**
     * [primary]'s result, or [fallback]'s if [primary] found no card.
     *
     * 返回 [primary] 的结果；若 [primary] 找不到卡片，则返回 [fallback] 的结果。
     *
     * @param frame the camera frame; owned by the caller, read-only for this call. / 相机帧；归
     *   调用方所有，本次调用中只读。
     */
    override fun rectify(frame: Bitmap): RectifiedCard? = primary.rectify(frame) ?: fallback.rectify(frame)

    /**
     * Closes [primary] and [fallback] if they are [AutoCloseable], each once even if they are the
     * same object; the second is closed even if the first fails, and the first failure is
     * rethrown.
     *
     * 若 [primary] 和 [fallback] 是 [AutoCloseable]，则关闭它们；即使是同一个对象也只关闭一次；第一个
     * 关闭失败时仍会关闭第二个，并重新抛出第一个异常。
     */
    override fun close() {
        val seen = Collections.newSetFromMap(IdentityHashMap<AutoCloseable, Boolean>())
        var failure: Exception? = null
        for (closeable in listOf(primary, fallback).filterIsInstance<AutoCloseable>()) {
            if (!seen.add(closeable)) continue
            try {
                closeable.close()
            } catch (e: Exception) {
                failure?.addSuppressed(e) ?: run { failure = e }
            }
        }
        failure?.let { throw it }
    }
}
