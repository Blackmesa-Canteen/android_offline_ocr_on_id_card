package io.github.blackmesacanteen.idcardocr.ppocr

import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc
import java.io.File
import java.net.JarURLConnection
import java.nio.file.Files
import java.nio.file.Path

/**
 * Loads the linux-x86_64 build of OpenCV 4.14.0 from JavaCPP Presets, which contains the official
 * org.opencv Java API and its JNI library `libopencv_java.so`, for JVM unit tests.
 *
 * JavaCPP's own loader (`Loader.load(opencv_java)`) would also load the highgui module, which
 * needs GTK 2 and is not installed in the build container. `libopencv_java.so` itself does not
 * need highgui, so the native libraries are extracted from the jars and loaded directly, in
 * dependency order (a library whose dependencies are not loaded yet is retried in the next
 * round), without highgui.
 *
 * 为 JVM 单元测试加载 JavaCPP Presets 提供的 OpenCV 4.14.0 linux-x86_64 版本，其中包含官方的
 * org.opencv Java API 及其 JNI 库 `libopencv_java.so`。
 *
 * JavaCPP 自带的加载方式（`Loader.load(opencv_java)`）还会加载 highgui 模块，而它需要 GTK 2，构建
 * 容器中没有安装。`libopencv_java.so` 本身并不依赖 highgui，因此这里从 jar 中解出原生库并按依赖顺序
 * 直接加载（依赖尚未加载的库在下一轮重试），不加载 highgui。
 */
internal object JvmOpenCv {
    private val loaded: Unit by lazy { loadNatives() }

    fun load() = loaded

    private fun loadNatives() {
        val dir = Files.createTempDirectory("idcard-opencv-jvm")
        val pending = (
            extract("org/bytedeco/openblas/linux-x86_64/", dir) +
                extract("org/bytedeco/opencv/linux-x86_64/", dir)
            )
            .filter { it.startsWith("lib") && !it.startsWith("libjni") && "highgui" !in it }
            .filter { it.endsWith(".so") || ".so." in it }
            .toMutableList()
        var progress = true
        while (pending.isNotEmpty() && progress) {
            progress = false
            val iterator = pending.iterator()
            while (iterator.hasNext()) {
                val name = iterator.next()
                try {
                    System.load(dir.resolve(name).toString())
                    iterator.remove()
                    progress = true
                } catch (e: UnsatisfiedLinkError) {
                    // A dependency is not loaded yet; retried in the next round.
                    // 某个依赖尚未加载；下一轮重试。
                }
            }
        }
        check("libopencv_java.so" !in pending) { "could not load libopencv_java.so; not loaded: $pending" }
    }

    /**
     * Copies the files directly inside the jar directory [prefix] to [dir]; returns their names.
     *
     * 把 jar 目录 [prefix] 下的直接文件复制到 [dir]；返回文件名。
     */
    private fun extract(prefix: String, dir: Path): List<String> {
        val url = requireNotNull(JvmOpenCv::class.java.classLoader!!.getResource(prefix)) { "missing $prefix" }
        val jar = (url.openConnection() as JarURLConnection).jarFile
        val names = ArrayList<String>()
        for (entry in jar.entries()) {
            val rest = entry.name.removePrefix(prefix)
            if (!entry.name.startsWith(prefix) || entry.isDirectory || rest.isEmpty() || '/' in rest) continue
            jar.getInputStream(entry).use { Files.copy(it, dir.resolve(rest)) }
            names.add(rest)
        }
        return names
    }
}

/**
 * A file from src/test/resources.
 *
 * src/test/resources 中的文件。
 */
internal fun resourceFile(path: String): File {
    val url = requireNotNull(JvmOpenCv::class.java.classLoader!!.getResource(path)) { "missing resource $path" }
    return File(url.toURI())
}

/**
 * Reads an image from src/test/resources with OpenCV.
 *
 * 用 OpenCV 从 src/test/resources 读取图像。
 */
internal fun readImage(path: String, flags: Int = Imgcodecs.IMREAD_COLOR): Mat {
    val mat = Imgcodecs.imread(resourceFile(path).absolutePath, flags)
    check(!mat.empty()) { "could not read $path" }
    return mat
}

/**
 * The directory with the downloaded models (set by the build, see build.gradle.kts).
 *
 * 存放已下载模型的目录（由构建设置，见 build.gradle.kts）。
 */
internal fun modelsDir(): File {
    val dir = requireNotNull(System.getProperty("idcard.ocrModelsDir")) { "idcard.ocrModelsDir not set" }
    return File(dir)
}

/**
 * Intersection over union of two convex quadrilaterals.
 *
 * 两个凸四边形的交并比。
 */
internal fun iou(a: List<Pt>, b: List<Pt>): Double {
    val pa = MatOfPoint2f(*a.map { Point(it.x, it.y) }.toTypedArray())
    val pb = MatOfPoint2f(*b.map { Point(it.x, it.y) }.toTypedArray())
    val inter = MatOfPoint2f()
    try {
        val intersection = Imgproc.intersectConvexConvex(pa, pb, inter, true).toDouble()
        val areaA = Geometry.polygonArea(a)
        val areaB = Geometry.polygonArea(b)
        val union = areaA + areaB - intersection
        return if (union <= 0.0) 0.0 else intersection / union
    } finally {
        pa.release()
        pb.release()
        inter.release()
    }
}

/**
 * A float map from an 8-bit grey PNG, value = level / 255 in float32 (as the reference script).
 *
 * 由 8 位灰度 PNG 得到的浮点图，值 = level / 255，使用 float32（与参考脚本相同）。
 */
internal fun probabilityMap(path: String): Mat {
    val levels = readImage(path, Imgcodecs.IMREAD_UNCHANGED)
    require(levels.type() == CvType.CV_8UC1) { "expected an 8-bit grey PNG" }
    val bytes = ByteArray(levels.rows() * levels.cols())
    levels.get(0, 0, bytes)
    val values = FloatArray(bytes.size) { (bytes[it].toInt() and 0xFF).toFloat() / 255f }
    val map = Mat(levels.rows(), levels.cols(), CvType.CV_32FC1)
    map.put(0, 0, values)
    levels.release()
    return map
}

/**
 * A minimal JSON reader for the test fixtures (objects, arrays, numbers, strings, booleans,
 * null). Objects become maps, arrays lists, numbers doubles.
 *
 * 读取测试数据用的最小 JSON 解析器（对象、数组、数字、字符串、布尔值、null）。对象解析为 Map，数组
 * 解析为 List，数字解析为 Double。
 */
internal class MiniJson private constructor(private val s: String) {
    private var i = 0

    private fun value(): Any? {
        ws()
        return when (val c = s[i]) {
            '{' -> obj()
            '[' -> arr()
            '"' -> str()
            't' -> { i += 4; true }
            'f' -> { i += 5; false }
            'n' -> { i += 4; null }
            else -> if (c == '-' || c.isDigit()) num() else error("unexpected '$c' at $i")
        }
    }

    private fun obj(): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        i++
        ws()
        if (s[i] == '}') { i++; return out }
        while (true) {
            ws()
            val key = str()
            ws(); check(s[i] == ':'); i++
            out[key] = value()
            ws()
            if (s[i] == ',') { i++; continue }
            check(s[i] == '}'); i++
            return out
        }
    }

    private fun arr(): List<Any?> {
        val out = ArrayList<Any?>()
        i++
        ws()
        if (s[i] == ']') { i++; return out }
        while (true) {
            out.add(value())
            ws()
            if (s[i] == ',') { i++; continue }
            check(s[i] == ']'); i++
            return out
        }
    }

    private fun str(): String {
        check(s[i] == '"'); i++
        val sb = StringBuilder()
        while (s[i] != '"') {
            if (s[i] == '\\') {
                i++
                when (s[i]) {
                    'n' -> sb.append('\n')
                    't' -> sb.append('\t')
                    'u' -> { sb.append(s.substring(i + 1, i + 5).toInt(16).toChar()); i += 4 }
                    else -> sb.append(s[i])
                }
            } else {
                sb.append(s[i])
            }
            i++
        }
        i++
        return sb.toString()
    }

    private fun num(): Double {
        val start = i
        while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
        return s.substring(start, i).toDouble()
    }

    private fun ws() {
        while (i < s.length && s[i].isWhitespace()) i++
    }

    companion object {
        fun parse(text: String): Any? = MiniJson(text).value()
    }
}
