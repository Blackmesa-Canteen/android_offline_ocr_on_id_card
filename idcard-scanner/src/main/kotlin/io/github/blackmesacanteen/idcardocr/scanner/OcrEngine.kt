package io.github.blackmesacanteen.idcardocr.scanner

import android.graphics.Bitmap
import io.github.blackmesacanteen.idcardocr.core.ocr.TextLine

/**
 * Port: text detection and recognition on one image. Implement it to plug your own OCR into
 * [IdCardScanner].
 *
 * Contract for implementations:
 * - Threading: [recognize] and [close] are called on the thread that drives the scanner (never
 *   the main thread in the sample app), one call at a time; [close] comes after the last
 *   [recognize]. An implementation needs no locking of its own.
 * - Ownership: the image passed to [recognize] belongs to the caller. Read it during the call
 *   only; do not recycle it, modify it or keep a reference to it.
 * - Privacy: work in memory only. Do not write the image or the recognised text to storage, do not
 *   log the text, and do not send anything over the network.
 *
 * 端口：对一张图像进行文字检测与识别。实现此接口即可把自己的 OCR 接入 [IdCardScanner]。
 *
 * 实现须遵守的约定：
 * - 线程：[recognize] 和 [close] 在驱动扫描器的线程上调用（示例应用中从不在主线程），每次只有一个
 *   调用；[close] 在最后一次 [recognize] 之后调用。实现本身无需加锁。
 * - 所有权：传给 [recognize] 的图像归调用方所有。只能在调用期间读取；不要 recycle、修改或保留它的
 *   引用。
 * - 隐私：只在内存中处理。不要把图像或识别出的文本写入存储，不要把文本写入日志，也不要通过网络发送
 *   任何内容。
 */
public interface OcrEngine : AutoCloseable {
    /**
     * Returns the text lines found in [image], with boxes in [image]'s pixel coordinates. An
     * empty list means no text was found.
     *
     * 返回在 [image] 中找到的文本行，框使用 [image] 的像素坐标。空列表表示未找到文字。
     *
     * @param image an upright card image; owned by the caller, read-only for this call. / 摆正的
     *   卡片图像；归调用方所有，本次调用中只读。
     */
    public fun recognize(image: Bitmap): List<TextLine>
}
