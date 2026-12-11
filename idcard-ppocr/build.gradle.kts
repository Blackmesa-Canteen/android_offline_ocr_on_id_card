// Android library: the PP-OCRv5 OCR engine on ONNX Runtime, and an OpenCV card rectifier and
// frame quality gate. Implements the ports of :idcard-scanner.
// Android 库：基于 ONNX Runtime 的 PP-OCRv5 OCR 引擎，以及 OpenCV 卡片矫正器和画面质量门。实现
// :idcard-scanner 的端口。
import kotlinx.validation.KotlinApiBuildTask
import kotlinx.validation.KotlinApiCompareTask
import org.gradle.work.DisableCachingByDefault
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import java.io.Serializable
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Duration

plugins {
    alias(libs.plugins.android.library)
    `maven-publish`
}

android {
    namespace = "io.github.blackmesacanteen.idcardocr.ppocr"
    // 36, not 37: the build container ships platform 36 only. Raise together with :app.
    // 用 36 而不是 37：构建容器只带有 platform 36。与 :app 一起升级。
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        minSdk = 26
        // Consumers may compile against API 34 or later: the library uses no newer API. AGP would
        // otherwise record this module's own compileSdk (37.1) as the minimum.
        // 使用方可用 API 34 或更高版本编译：本库未使用更新的 API。否则 AGP 会把本模块自身的
        // compileSdk（37.1）记为下限。
        aarMetadata {
            minCompileSdk = 34
        }
        consumerProguardFiles("consumer-rules.pro")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // ONNX Runtime and OpenCV are used for arm64 only (see docs/architecture.md).
        // ONNX Runtime 和 OpenCV 只用于 arm64（见 docs/architecture.md）。
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }
    // The release AAR with a sources jar is published (publication below). It contains the models
    // (generated assets), consumer-rules.pro and this module's manifest, so apps inherit them.
    // 发布 release AAR 和源码 jar（发布配置见下文）。AAR 包含模型（生成的 assets）、
    // consumer-rules.pro 和本模块的 manifest，因此使用它的 app 会继承这些内容。
    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
    testOptions {
        unitTests.all { test ->
            // The JVM tests load native OpenCV and ONNX Runtime and run the real models.
            // JVM 测试会加载原生 OpenCV 和 ONNX Runtime，并运行真实模型。
            test.maxHeapSize = "2g"
        }
    }
}

kotlin {
    explicitApi()
}

dependencies {
    // The ports this module implements; their signatures use core types.
    // 本模块实现的端口；其签名使用 core 中的类型。
    api(project(":idcard-scanner"))

    implementation(libs.onnxruntime.android)
    implementation(libs.opencv.android)

    testImplementation(libs.junit)
    // The Android AARs above ship Android native libraries only. JVM unit tests run the same
    // OpenCV release (with the same official org.opencv Java API) and the same ONNX Runtime
    // release built for linux-x86_64 instead; the AARs are removed from the unit-test runtime
    // classpath below so each class exists once.
    // 上面的 Android AAR 只包含 Android 原生库。JVM 单元测试改用同一 OpenCV 版本（含同样的官方
    // org.opencv Java API）和同一 ONNX Runtime 版本的 linux-x86_64 构建；下面把这些 AAR 从单元测试
    // 运行时类路径中移除，使每个类只出现一次。
    testImplementation(libs.onnxruntime.jvm)
    testImplementation(libs.bytedeco.opencv)
    testImplementation(variantOf(libs.bytedeco.opencv) { classifier("linux-x86_64") })
    testImplementation(libs.bytedeco.openblas)
    testImplementation(variantOf(libs.bytedeco.openblas) { classifier("linux-x86_64") })

    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}

// Maven publication of the release AAR; coordinates and POM: root build.gradle.kts. AGP creates the
// "release" component in afterEvaluate
// (https://developer.android.com/build/publish-library/upload-library).
// release AAR 的 Maven 发布；坐标和 POM 见根目录 build.gradle.kts。AGP 在 afterEvaluate 中创建
// "release" 组件。
publishing {
    publications {
        register<MavenPublication>("release") {
            artifactId = "idcard-ppocr"
            afterEvaluate {
                from(components["release"])
            }
            pom {
                name.set("idcard-ppocr")
                description.set(
                    "Offline OCR engine for idcard-scanner: PP-OCRv5 mobile models on ONNX Runtime, " +
                        "OpenCV card rectifier and frame quality gate. Models included; arm64-v8a.",
                )
            }
        }
    }
}

configurations.matching { it.name.endsWith("UnitTestRuntimeClasspath") }.configureEach {
    exclude(group = "com.microsoft.onnxruntime", module = "onnxruntime-android")
    exclude(group = "org.opencv", module = "opencv")
}

// ---------------------------------------------------------------------------------------------
// Models. Not committed to git: fetchOcrModels downloads each file once from a URL pinned to a
// commit or tag, checks its SHA-256, and writes it to build/generated/ocr-models, which is the
// module's generated assets directory (so the files end up in the APK under ppocr/).
// Verified downloads are also kept in the Gradle user home, keyed by SHA-256, so `clean` does not
// download them again; a cached file is checked again before every use. A mismatch fails the
// build. To update a model, change its URL and SHA-256 here in one reviewed commit (see
// docs/models.md). Never change a hash just to make a build pass.
//
// 模型。不提交到 git：fetchOcrModels 从固定到某个提交或标签的 URL 下载每个文件一次，校验其
// SHA-256，并写入 build/generated/ocr-models，它是本模块生成的 assets 目录（文件因此进入 APK 的
// ppocr/ 下）。校验通过的下载还会按 SHA-256 保存在 Gradle 用户目录中，因此 `clean` 后无需重新下载；
// 缓存文件每次使用前都会重新校验。不匹配则构建失败。更新模型时，在一次经过审查的提交中修改这里的
// URL 和 SHA-256（见 docs/models.md）。切勿只为让构建通过而修改哈希值。
// ---------------------------------------------------------------------------------------------

/**
 * One file to download: [name] inside the assets directory, its pinned [url] and [sha256].
 *
 * 一个待下载的文件：assets 目录中的 [name]、固定的 [url] 和 [sha256]。
 */
data class PinnedFile(val name: String, val url: String, val sha256: String) : Serializable

@DisableCachingByDefault(because = "Downloads are cached in the Gradle user home, keyed by SHA-256")
abstract class FetchOcrModels : DefaultTask() {
    @get:Input
    abstract val files: ListProperty<PinnedFile>

    /** Content-addressed download cache; every file is verified again before use. / 按内容寻址的下载缓存；每个文件使用前都会重新校验。 */
    @get:Internal
    abstract val cacheDir: DirectoryProperty

    /** Gradle's --offline flag: fail instead of downloading. / Gradle 的 --offline 标志：失败而不下载。 */
    @get:Internal
    abstract val offline: Property<Boolean>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun fetch() {
        val cache = cacheDir.get().asFile.toPath()
        Files.createDirectories(cache)
        val out = outputDir.get().asFile
        out.deleteRecursively()
        HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(30))
            .build()
            .use { client -> fetchAll(client, cache, out) }
    }

    private fun fetchAll(client: HttpClient, cache: java.nio.file.Path, out: File) {
        for (file in files.get()) {
            val expected = file.sha256.lowercase()
            val cached = cache.resolve(expected)
            if (Files.exists(cached)) {
                val actual = sha256(cached)
                if (actual != expected) {
                    logger.warn("Cached ${file.name} has SHA-256 $actual, expected $expected; downloading again.")
                    Files.delete(cached)
                }
            }
            if (!Files.exists(cached)) {
                if (offline.get()) {
                    throw GradleException("${file.name} is not cached and Gradle runs offline: ${file.url}")
                }
                logger.lifecycle("Downloading ${file.name} from ${file.url}")
                val partial = Files.createTempFile(cache, "download-", ".part")
                try {
                    val request = HttpRequest.newBuilder(URI(file.url))
                        .timeout(Duration.ofMinutes(10))
                        .GET()
                        .build()
                    val response = client.send(request, HttpResponse.BodyHandlers.ofFile(partial))
                    if (response.statusCode() != 200) {
                        throw GradleException("Downloading ${file.name} failed: HTTP ${response.statusCode()} from ${file.url}")
                    }
                    val actual = sha256(partial)
                    if (actual != expected) {
                        throw GradleException(
                            "SHA-256 mismatch for ${file.name} from ${file.url}:\n" +
                                "  expected $expected\n" +
                                "  actual   $actual\n" +
                                "The file was not used. Do not update the pinned hash unless the change of the " +
                                "upstream file has been reviewed (see docs/models.md).",
                        )
                    }
                    Files.move(partial, cached, StandardCopyOption.ATOMIC_MOVE)
                } finally {
                    Files.deleteIfExists(partial)
                }
            }
            val target = out.toPath().resolve(file.name)
            Files.createDirectories(target.parent)
            Files.copy(cached, target, StandardCopyOption.REPLACE_EXISTING)
            // Check the copy too, so that what goes into the APK is what was verified.
            // 也校验副本，确保进入 APK 的正是校验过的文件。
            val copied = sha256(target)
            if (copied != expected) {
                throw GradleException("SHA-256 mismatch for the copy of ${file.name}: $copied, expected $expected")
            }
        }
    }

    private fun sha256(path: java.nio.file.Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path).use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

val fetchOcrModels = tasks.register<FetchOcrModels>("fetchOcrModels") {
    group = "build setup"
    description = "Downloads the PP-OCRv5 models and dictionary (pinned URLs, SHA-256 checked)."
    files.set(
        listOf(
            // PP-OCRv5 mobile text detection, ONNX export by PaddlePaddle (Apache-2.0).
            // PP-OCRv5 mobile 文字检测，PaddlePaddle 导出的 ONNX 版本（Apache-2.0）。
            PinnedFile(
                name = "ppocr/PP-OCRv5_mobile_det.onnx",
                url = "https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx/resolve/" +
                    "e6f4fa85f00e168c862bc462aebca69eef9b3d3d/inference.onnx",
                sha256 = "a431985659dc921974177a95adcfbb90fd9e51989a5e04d70d0b75f597b6e61d",
            ),
            // PP-OCRv5 mobile text recognition, ONNX export by PaddlePaddle (Apache-2.0).
            // PP-OCRv5 mobile 文字识别，PaddlePaddle 导出的 ONNX 版本（Apache-2.0）。
            PinnedFile(
                name = "ppocr/PP-OCRv5_mobile_rec.onnx",
                url = "https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_rec_onnx/resolve/" +
                    "ed152b8b495f84de93cda5709d768548a9127622/inference.onnx",
                sha256 = "da72dc72ca4dc220df0dfde68c1dedc31c58d3e76a25871122e5056227d50092",
            ),
            // The recognition model's character dictionary (Apache-2.0).
            // 识别模型的字符字典（Apache-2.0）。
            PinnedFile(
                name = "ppocr/ppocrv5_dict.txt",
                url = "https://raw.githubusercontent.com/PaddlePaddle/PaddleOCR/v3.8.0/" +
                    "ppocr/utils/dict/ppocrv5_dict.txt",
                sha256 = "d1979e9f794c464c0d2e0b70a7fe14dd978e9dc644c0e71f14158cdf8342af1b",
            ),
        ),
    )
    cacheDir.set(File(gradle.gradleUserHomeDir, "caches/idcard-ocr-models"))
    offline.set(gradle.startParameter.isOffline)
    outputDir.set(layout.buildDirectory.dir("generated/ocr-models"))
}

androidComponents {
    onVariants { variant ->
        // Wires the task into every consumer of the assets (merge, package, lint, unit tests).
        // 把该任务接入所有使用 assets 的任务（合并、打包、lint、单元测试）。
        variant.sources.assets?.addGeneratedSourceDirectory(fetchOcrModels, FetchOcrModels::outputDir)
        // The demo card (the single ID card image allowed in the repository, see
        // testdata/demo-card/README.md) as androidTest assets under demo-card/, read in place.
        // 演示证件（仓库中唯一允许的身份证图片，见 testdata/demo-card/README.md）作为 androidTest
        // 的 assets 放在 demo-card/ 下，直接从原位置读取。
        variant.androidTest?.sources?.assets?.addStaticSourceDirectory(
            rootProject.layout.projectDirectory.dir("testdata").asFile.absolutePath,
        )
    }
}

/**
 * Passes the models directory to the JVM unit tests as a tracked input.
 *
 * 把模型目录作为受跟踪的输入传给 JVM 单元测试。
 */
abstract class OcrModelsDir : CommandLineArgumentProvider {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val dir: DirectoryProperty

    override fun asArguments(): Iterable<String> = listOf("-Didcard.ocrModelsDir=${dir.get().asFile.absolutePath}")
}

tasks.withType<Test>().configureEach {
    jvmArgumentProviders.add(
        objects.newInstance<OcrModelsDir>().apply { dir.set(fetchOcrModels.flatMap { it.outputDir }) },
    )
}

// Public API check: api/idcard-ppocr.api is the committed dump. `check` runs checkKotlinAbi;
// updateKotlinAbi rewrites the dump after an intended API change. Same task names and dump format
// as Kotlin's built-in ABI validation used in :idcard-core.
//
// Why not Kotlin's built-in validation here: with AGP's built-in Kotlin, KGP 2.4.21 registers the
// tasks but never feeds them the compiled classes (its setup action only runs for the
// kotlin-jvm/kotlin-android plugins), so the dump is empty, and the class it would need to
// configure (KotlinAbiDumpTaskImpl) is internal. The standalone validator plugin has the same gap
// (https://github.com/Kotlin/binary-compatibility-validator/issues/312) but its task types are
// public, so they are registered here on the release classes. Switch to `kotlin { abiValidation() }`
// once KGP supports AGP's built-in Kotlin. (Same wiring as idcard-scanner/build.gradle.kts.)
//
// 公共 API 检查：api/idcard-ppocr.api 是提交的 API 快照。`check` 会运行 checkKotlinAbi；有意修改 API
// 后用 updateKotlinAbi 重写快照。任务名和快照格式与 :idcard-core 使用的 Kotlin 内置 ABI 校验相同。
// 这里不用 Kotlin 内置校验的原因：在 AGP 内置 Kotlin 下，KGP 2.4.21 虽注册了这些任务却不提供编译后
// 的类，因此快照为空，而需要配置的类（KotlinAbiDumpTaskImpl）是 internal 的；独立的 validator 插件
// 有同样的问题，但其任务类型是公开的，所以在 release 类上注册它们。KGP 支持 AGP 内置 Kotlin 后改用
// `kotlin { abiValidation() }`。（与 idcard-scanner/build.gradle.kts 的配置相同。）
val abiToolsDependencies = configurations.dependencyScope("abiTools")
val abiToolsClasspath = configurations.resolvable("abiToolsClasspath") {
    extendsFrom(abiToolsDependencies.get())
}
dependencies {
    "abiTools"(libs.ow2.asm)
    "abiTools"(libs.ow2.asm.tree)
    "abiTools"(libs.kotlin.metadata.jvm)
}
val referenceApiFile = layout.projectDirectory.file("api/${project.name}.api")
val dumpKotlinAbi = tasks.register<KotlinApiBuildTask>("dumpKotlinAbi") {
    description = "Dumps the public API of the release classes into the build directory."
    inputClassesDirs.from(
        tasks.named<KotlinCompile>("compileReleaseKotlin").flatMap { it.destinationDirectory },
    )
    runtimeClasspath.from(abiToolsClasspath)
    outputApiFile.set(layout.buildDirectory.file("kotlin/abi/${project.name}.api"))
}
val checkKotlinAbi = tasks.register<KotlinApiCompareTask>("checkKotlinAbi") {
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    description = "Fails if the public API differs from api/${project.name}.api."
    projectApiFile.set(referenceApiFile)
    generatedApiFile.set(dumpKotlinAbi.flatMap { it.outputApiFile })
}
tasks.register<Copy>("updateKotlinAbi") {
    description = "Writes the current public API to api/${project.name}.api."
    from(dumpKotlinAbi.flatMap { it.outputApiFile })
    into(referenceApiFile.asFile.parentFile)
}
tasks.named("check") {
    dependsOn(checkKotlinAbi)
}
