package io.github.blackmesacanteen.idcardocr.scan

/**
 * Pure choices for the camera's capture settings, kept free of Android types so they are unit
 * tested. The Camera2 calls that apply them are in the scan screen.
 *
 * 相机拍摄参数的纯逻辑选择，不依赖 Android 类型，以便做单元测试。应用这些参数的 Camera2 调用位于扫描
 * 界面中。
 */
object CameraTuning {
    /**
     * The frame rate we want: 30 fps caps the exposure at about 33 ms.
     *
     * 期望的帧率：30 fps 把曝光时间限制在约 33 ms 以内。
     */
    const val TARGET_FPS: Int = 30

    /**
     * The auto-exposure target frame-rate range to request, from the camera's
     * `CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES` (as (lower, upper) pairs): a fixed range
     * [TARGET_FPS]..[TARGET_FPS] if offered, otherwise the fixed range closest to it that is at
     * least [TARGET_FPS], otherwise the range whose lower bound is highest without going above
     * [TARGET_FPS] (in low light auto exposure may then still lengthen the exposure). Null if the
     * list is empty: then nothing is requested.
     *
     * A fixed range keeps auto exposure from lowering the frame rate in dim light to expose
     * longer, which blurs a hand-held card; the "too dark" hint then suggests the torch.
     *
     * 从相机的 `CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES`（(下限, 上限) 对）中选择要请求的自动曝光目标
     * 帧率范围：若提供固定范围 [TARGET_FPS]..[TARGET_FPS] 则选它，否则选不低于 [TARGET_FPS] 且最接近它
     * 的固定范围，否则选下限最高但不超过 [TARGET_FPS] 的范围（此时暗光下自动曝光仍可能延长曝光）。
     * 列表为空时返回 null：不请求任何范围。
     *
     * 固定范围使自动曝光不能在暗光下通过降低帧率来延长曝光，否则手持的卡片会变模糊；此时"太暗"
     * 提示会建议打开手电筒。
     */
    fun chooseFpsRange(available: List<Pair<Int, Int>>): Pair<Int, Int>? {
        if (available.isEmpty()) return null
        val fixed = available.filter { it.first == it.second && it.first >= TARGET_FPS }
        fixed.minByOrNull { it.first }?.let { return it }
        return available.filter { it.first <= TARGET_FPS }
            .maxWithOrNull(compareBy({ it.first }, { -it.second }))
            ?: available.minBy { it.first }
    }

    /**
     * Whether optical stabilisation can be turned on: the camera's
     * `LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION` lists `LENS_OPTICAL_STABILIZATION_MODE_ON` (1).
     *
     * 能否开启光学防抖：相机的 `LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION` 中列出了
     * `LENS_OPTICAL_STABILIZATION_MODE_ON`（1）。
     */
    fun supportsOis(availableModes: IntArray?): Boolean = availableModes?.contains(OIS_MODE_ON) == true

    /**
     * `CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON`.
     *
     * `CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON`。
     */
    const val OIS_MODE_ON: Int = 1

    /**
     * The metering point for the card guide, in normalised buffer coordinates: the centre of the
     * guide's region in the analysis buffer, and its size as a fraction of the buffer (the smaller
     * of the two sides, so the metering region stays on the card).
     *
     * 卡片取景框对应的测光点，使用归一化的缓冲区坐标：取景框在分析缓冲区中区域的中心，以及其占缓冲区
     * 的比例（取两边中较小者，使测光区域保持在卡片上）。
     *
     * @return (x, y, size), all in 0..1. / （x, y, size），均在 0..1 之内。
     */
    fun guideMeteringPoint(region: PixelRect, bufferWidth: Int, bufferHeight: Int): Triple<Float, Float, Float> {
        val x = (region.left + region.width / 2f) / bufferWidth
        val y = (region.top + region.height / 2f) / bufferHeight
        val size = minOf(region.width.toFloat() / bufferWidth, region.height.toFloat() / bufferHeight)
        return Triple(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f), size.coerceIn(0.05f, 1f))
    }
}
