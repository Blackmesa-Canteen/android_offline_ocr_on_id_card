package io.github.blackmesacanteen.idcardocr.scan

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import io.github.blackmesacanteen.idcardocr.scanner.MotionGate
import kotlin.math.sqrt

/**
 * The sensor a [MotionMonitor] reads.
 *
 * [MotionMonitor] 读取的传感器。
 */
enum class MotionSensor {
    /**
     * Gyroscope: angular speed in rad/s.
     *
     * 陀螺仪：角速度，单位 rad/s。
     */
    GYROSCOPE,

    /**
     * Accelerometer, when there is no gyroscope: linear acceleration (gravity removed) in m/s².
     *
     * 没有陀螺仪时使用加速度计：线性加速度（已去除重力），单位 m/s²。
     */
    ACCELEROMETER,

    /**
     * Neither sensor: every frame counts as steady.
     *
     * 两种传感器都没有：每一帧都视为稳定。
     */
    NONE,
}

/**
 * What the debug overlay shows about motion. Numbers only. Immutable.
 *
 * 调试信息浮层显示的运动状态。只有数字。不可变。
 *
 * @property sensor which sensor is read. / 读取的传感器。
 * @property magnitude the latest sample (rad/s for the gyroscope, m/s² for the accelerometer), or
 *   0 when the monitor is stopped. / 最新的样本（陀螺仪为 rad/s，加速度计为 m/s²）；监测停止时为 0。
 * @property skipping whether the last frame was skipped for motion. / 上一帧是否因运动而被跳过。
 */
data class MotionSnapshot(val sensor: MotionSensor, val magnitude: Float, val skipping: Boolean)

/**
 * The windowing logic of [MotionMonitor], free of Android so it is unit-tested with a fake clock:
 * the device is moving if a sample above [threshold] arrived within the last [windowNanos].
 * Samples are timed by [nowNanos] when they arrive (not by the sensor's own timestamp, whose time
 * base is not guaranteed to match). Thread-safe: samples may arrive on one thread while another
 * asks [isSteady].
 *
 * [MotionMonitor] 的时间窗口逻辑，不依赖 Android，因此可以用假时钟做单元测试：若最近 [windowNanos]
 * 内收到过超过 [threshold] 的样本，则设备处于移动状态。样本按到达时的 [nowNanos] 计时（而不是传感器
 * 自带的时间戳，其时间基准不保证一致）。线程安全：样本可以在一个线程到达，同时另一个线程查询
 * [isSteady]。
 */
class MotionWindow(
    private val threshold: Float,
    private val windowNanos: Long,
    private val nowNanos: () -> Long,
) {
    @Volatile
    private var lastAboveNanos: Long? = null

    @Volatile
    private var lastSkipNanos: Long? = null

    /**
     * The latest sample's magnitude.
     *
     * 最新样本的大小。
     */
    @Volatile
    var latest: Float = 0f
        private set

    /**
     * Records one sample's magnitude (rad/s or m/s²).
     *
     * 记录一个样本的大小（rad/s 或 m/s²）。
     */
    fun onSample(magnitude: Float) {
        latest = magnitude
        if (magnitude > threshold) lastAboveNanos = nowNanos()
    }

    /**
     * True unless a sample above the threshold arrived within the window. Remembers a false
     * answer for [isSkipping].
     *
     * 除非窗口内收到过超过阈值的样本，否则返回 true。返回 false 时会记录下来，供 [isSkipping] 使用。
     */
    fun isSteady(): Boolean {
        val now = nowNanos()
        val above = lastAboveNanos
        val steady = above == null || now - above > windowNanos
        if (!steady) lastSkipNanos = now
        return steady
    }

    /**
     * Whether [isSteady] returned false within the last [SKIP_DISPLAY_NANOS] (for the overlay).
     *
     * [isSteady] 是否在最近 [SKIP_DISPLAY_NANOS] 内返回过 false（供浮层使用）。
     */
    fun isSkipping(): Boolean {
        val skip = lastSkipNanos ?: return false
        return nowNanos() - skip <= SKIP_DISPLAY_NANOS
    }

    /**
     * Forgets all samples, for example when the sensor is unregistered.
     *
     * 清除所有样本，例如注销传感器时。
     */
    fun clear() {
        lastAboveNanos = null
        lastSkipNanos = null
        latest = 0f
    }

    private companion object {
        const val SKIP_DISPLAY_NANOS = 500_000_000L
    }
}

/**
 * A [MotionGate] from the gyroscope (or, without one, the accelerometer; without either, always
 * steady). Registered only while the scan screen is started ([start]/[stop], called by the
 * screen's lifecycle), at [SensorManager.SENSOR_DELAY_GAME] (about 50 Hz), which needs no
 * permission (only rates above 200 Hz need `HIGH_SAMPLING_RATE_SENSORS`). Samples arrive on the
 * main thread; [isSteady] is called on the analysis thread ([MotionWindow] is thread-safe).
 * Sensor values stay in memory and are never logged.
 *
 * 基于陀螺仪的 [MotionGate]（没有陀螺仪时用加速度计；两者都没有时始终稳定）。只在扫描界面处于
 * started 状态时注册（[start]/[stop] 由界面的生命周期调用），采样速率为
 * [SensorManager.SENSOR_DELAY_GAME]（约 50 Hz），不需要任何权限（只有高于 200 Hz 的速率才需要
 * `HIGH_SAMPLING_RATE_SENSORS`）。样本在主线程到达；[isSteady] 在分析线程上调用（[MotionWindow]
 * 线程安全）。传感器数值只保存在内存中，从不写入日志。
 */
class MotionMonitor(context: Context) : MotionGate, SensorEventListener {
    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val gyroscope = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val accelerometer = if (gyroscope == null) sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) else null

    /**
     * Which sensor is used.
     *
     * 使用的传感器。
     */
    val sensor: MotionSensor = when {
        gyroscope != null -> MotionSensor.GYROSCOPE
        accelerometer != null -> MotionSensor.ACCELEROMETER
        else -> MotionSensor.NONE
    }

    private val window = MotionWindow(
        threshold = if (sensor == MotionSensor.ACCELEROMETER) ACCELERATION_THRESHOLD else ANGULAR_SPEED_THRESHOLD,
        windowNanos = WINDOW_NANOS,
        nowNanos = SystemClock::elapsedRealtimeNanos,
    )

    /**
     * Low-pass estimate of gravity, for the accelerometer fallback (main thread only).
     *
     * 重力的低通估计，用于加速度计回退方案（只在主线程使用）。
     */
    private val gravity = FloatArray(3)
    private var hasGravity = false
    private var registered = false

    /**
     * Registers the sensor listener; idempotent. Main thread.
     *
     * 注册传感器监听器；可重复调用。主线程。
     */
    fun start() {
        if (registered) return
        val chosen = gyroscope ?: accelerometer ?: return
        registered = sensorManager?.registerListener(this, chosen, SensorManager.SENSOR_DELAY_GAME) == true
    }

    /**
     * Unregisters the listener and forgets the samples; idempotent. Main thread.
     *
     * 注销监听器并清除样本；可重复调用。主线程。
     */
    fun stop() {
        if (!registered) return
        sensorManager?.unregisterListener(this)
        registered = false
        hasGravity = false
        window.clear()
    }

    override fun isSteady(): Boolean = window.isSteady()

    /**
     * The current values for the debug overlay.
     *
     * 供调试浮层使用的当前数值。
     */
    fun snapshot(): MotionSnapshot = MotionSnapshot(sensor, window.latest, window.isSkipping())

    override fun onSensorChanged(event: SensorEvent) {
        val v = event.values
        when (event.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> window.onSample(sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]))
            Sensor.TYPE_ACCELEROMETER -> {
                if (!hasGravity) {
                    v.copyInto(gravity, endIndex = 3)
                    hasGravity = true
                }
                var sum = 0f
                for (i in 0 until 3) {
                    gravity[i] = GRAVITY_ALPHA * gravity[i] + (1 - GRAVITY_ALPHA) * v[i]
                    val linear = v[i] - gravity[i]
                    sum += linear * linear
                }
                window.onSample(sqrt(sum))
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        /**
         * Angular speed above which a frame is skipped, in rad/s. A starting value (about 20°/s):
         * it needs tuning on real devices, since what blurs a frame depends on the exposure time,
         * the focal length and the camera's own stabilisation.
         *
         * 超过此角速度（rad/s）的帧会被跳过。这是初始值（约 20°/s），需要在真机上调整：导致画面
         * 模糊的程度取决于曝光时间、焦距和相机自身的防抖。
         */
        const val ANGULAR_SPEED_THRESHOLD: Float = 0.35f

        /**
         * Linear acceleration above which a frame is skipped, in m/s² (accelerometer fallback).
         * Untuned starting value; needs tuning on a device without a gyroscope.
         *
         * 超过此线性加速度（m/s²）的帧会被跳过（加速度计回退方案）。未经调整的初始值；需要在没有
         * 陀螺仪的设备上调整。
         */
        const val ACCELERATION_THRESHOLD: Float = 0.8f

        /**
         * A frame is skipped if the threshold was exceeded within this time (150 ms, a few frame
         * intervals), since the motion that blurred a frame may already have stopped when the
         * frame is analysed.
         *
         * 若在这段时间（150 ms，几个帧间隔）内超过过阈值，则跳过该帧，因为导致画面模糊的运动在分析
         * 该帧时可能已经停止。
         */
        const val WINDOW_NANOS: Long = 150_000_000L

        private const val GRAVITY_ALPHA = 0.8f
    }
}
