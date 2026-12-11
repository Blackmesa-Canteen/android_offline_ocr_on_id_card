package io.github.blackmesacanteen.idcardocr.scan

/**
 * Creates a value on first use and remembers a failure: once [create] has failed, [get] returns
 * the failure without calling [create] again, until [retry]. Used for the scanner, whose creation
 * loads the OCR models and native libraries; retrying that on every camera frame would only fail
 * again, many times a second.
 *
 * Failures caught: [Exception] and [LinkageError] (a native library that cannot be loaded throws
 * `UnsatisfiedLinkError`). Not thread-safe: use it on one thread (the analysis thread).
 *
 * 首次使用时创建值，并记住失败：一旦 [create] 失败，在调用 [retry] 之前 [get] 都直接返回该失败，
 * 不再调用 [create]。用于扫描器，其创建过程会加载 OCR 模型和原生库；在每个相机帧上重试只会每秒
 * 失败多次。
 *
 * 捕获的失败：[Exception] 和 [LinkageError]（无法加载原生库时会抛出 `UnsatisfiedLinkError`）。
 * 非线程安全：只在一个线程（分析线程）上使用。
 */
internal class RememberedFactory<T : Any>(private val create: () -> T) {
    private var value: T? = null
    private var failure: Throwable? = null

    /**
     * The result of [get].
     *
     * [get] 的结果。
     */
    sealed interface Outcome<out T> {
        /**
         * The value is available.
         *
         * 值可用。
         */
        data class Ready<T>(val value: T) : Outcome<T>

        /**
         * Creation failed; [isNew] is true only on the call where it failed.
         *
         * 创建失败；只有在失败发生的那次调用中 [isNew] 为 true。
         */
        data class Failed(val error: Throwable, val isNew: Boolean) : Outcome<Nothing>
    }

    /**
     * The value, created now if needed, or the remembered failure.
     *
     * 返回值（必要时现在创建），或记住的失败。
     */
    fun get(): Outcome<T> {
        value?.let { return Outcome.Ready(it) }
        failure?.let { return Outcome.Failed(it, isNew = false) }
        return try {
            Outcome.Ready(create().also { value = it })
        } catch (e: Exception) {
            failure = e
            Outcome.Failed(e, isNew = true)
        } catch (e: LinkageError) {
            failure = e
            Outcome.Failed(e, isNew = true)
        }
    }

    /**
     * Forgets the failure, so the next [get] tries again.
     *
     * 忘记失败，使下一次 [get] 重新尝试。
     */
    fun retry() {
        failure = null
    }

    /**
     * Removes and returns the value, if any (for closing it).
     *
     * 移除并返回已有的值（用于关闭它）。
     */
    fun take(): T? = value.also { value = null }
}
