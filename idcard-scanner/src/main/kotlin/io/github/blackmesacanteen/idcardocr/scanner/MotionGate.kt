package io.github.blackmesacanteen.idcardocr.scanner

/**
 * Port: tells whether the device is steady enough right now for a sharp frame, for example from
 * a gyroscope. [IdCardScanner] asks it first for every frame, before the [CardRectifier], so a
 * frame taken while the phone moves costs almost nothing and is reported as
 * [FrameHint.HOLD_STILL].
 *
 * Contract for implementations: [isSteady] is called on the thread that drives [IdCardScanner];
 * sensor data usually arrives on another thread, so the implementation must be thread-safe
 * itself. It must return quickly (no waiting for a sensor). Memory only; no sensor value is logged
 * or stored by the scanner. If it holds resources, also implement [AutoCloseable]:
 * [IdCardScanner.close] then closes it.
 *
 * 端口：判断设备此刻是否足够稳定、能拍出清晰的画面，例如依据陀螺仪。[IdCardScanner] 对每一帧都先
 * 询问它（在 [CardRectifier] 之前），因此手机移动时拍到的帧几乎没有开销，并报告为
 * [FrameHint.HOLD_STILL]。
 *
 * 实现须遵守的约定：[isSteady] 在驱动 [IdCardScanner] 的线程上调用；传感器数据通常来自另一个线程，
 * 因此实现本身必须线程安全。它必须快速返回（不等待传感器）。只在内存中处理；扫描器不记录也不存储任何
 * 传感器数值。若实现持有资源，请同时实现 [AutoCloseable]：[IdCardScanner.close] 会关闭它。
 */
public fun interface MotionGate {
    /**
     * True if a frame taken now is worth reading; false while the device moves too fast.
     *
     * 此刻拍到的帧值得识别时返回 true；设备移动过快时返回 false。
     */
    public fun isSteady(): Boolean
}

/**
 * The default [MotionGate]: always steady, so every frame goes on to the rectifier. Stateless and
 * thread-safe.
 *
 * 默认的 [MotionGate]：始终稳定，每一帧都交给矫正器。无状态，线程安全。
 */
public object AlwaysSteady : MotionGate {
    /**
     * Always true.
     *
     * 总是返回 true。
     */
    override fun isSteady(): Boolean = true
}
