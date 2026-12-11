import com.android.build.api.artifact.SingleArtifact
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.blackmesacanteen.idcardocr"
    // 36, not 37: the build container ships platform 36 only. Raise both together.
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "io.github.blackmesacanteen.idcardocr"
        minSdk = 26
        targetSdk = 37

        // Version from gradle.properties (can be overridden by CI)
        versionCode = project.findProperty("VERSION_CODE")?.toString()?.toIntOrNull() ?: 1
        versionName = project.findProperty("VERSION_NAME")?.toString() ?: "1.0.0-dev"

        // ONNX Runtime and OpenCV (:idcard-ppocr) are shipped for arm64 only.
        // ONNX Runtime 和 OpenCV（:idcard-ppocr）只提供 arm64 版本。
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        create("release") {
            // From environment variables (CI) or Gradle properties (local, e.g. in
            // ~/.gradle/gradle.properties). Never commit a keystore or its passwords.
            // 来自环境变量（CI）或 Gradle 属性（本地，例如 ~/.gradle/gradle.properties）。切勿提交
            // keystore 或其密码。
            fun secret(name: String): String? =
                System.getenv(name)?.takeIf { it.isNotEmpty() }
                    ?: providers.gradleProperty(name).orNull?.takeIf { it.isNotEmpty() }
            val keystorePath = secret("KEYSTORE_PATH")
            val keystorePassword = secret("KEYSTORE_PASSWORD")
            val releaseKeyAlias = secret("KEY_ALIAS")
            val releaseKeyPassword = secret("KEY_PASSWORD")
            if (keystorePath != null && keystorePassword != null && releaseKeyAlias != null && releaseKeyPassword != null) {
                storeFile = file(keystorePath)
                storePassword = keystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            // R8: shrink, optimise and obfuscate; keep rules for ONNX Runtime and OpenCV come
            // from :idcard-ppocr (consumer-rules.pro).
            // R8：压缩、优化和混淆；ONNX Runtime 和 OpenCV 的保留规则来自 :idcard-ppocr
            // （consumer-rules.pro）。
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // The release key when all four values are set, otherwise the debug key. A release
            // signed with the debug key cannot be published by mistake: the release workflow
            // checks the APK's certificate fingerprint.
            // 四个值都设置时使用发布密钥，否则使用调试密钥。用调试密钥签名的发布包不会被误发布：
            // 发布流程会校验 APK 的证书指纹。
            signingConfig = signingConfigs.getByName("release").takeIf { it.storeFile != null }
                ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures {
        compose = true
        // BuildConfig.DEBUG gates the per-stage timing log (numbers only).
        // BuildConfig.DEBUG 控制分阶段耗时日志（只有数字）。
        buildConfig = true
    }
    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }
}

dependencies {
    // The scanner use case and its ports; :idcard-core comes with it (api), but the app uses core
    // types directly, so it is declared too.
    implementation(project(":idcard-scanner"))
    implementation(project(":idcard-core"))
    // The OCR engine (PP-OCRv5 on ONNX Runtime), card rectifier and quality gate (OpenCV).
    // OCR 引擎（ONNX Runtime 上的 PP-OCRv5）、卡片矫正器和质量门（OpenCV）。
    implementation(project(":idcard-ppocr"))

    // Compose (versions from the BOM)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)

    // CameraX
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.compose)

    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}

// ---------------------------------------------------------------------------------------------
// Merged-manifest guard (fourth layer against network access and telemetry, after the removed
// ONNX Runtime provider, the missing INTERNET permission and ONNX Runtime's disabled telemetry
// events). For every variant, `check` parses the merged manifest and fails if it requests any
// permission other than CAMERA and the app's own DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION, or
// declares a provider, service or receiver that is neither in the app's package nor on the
// allow-list below, or an App Startup initialiser not on its allow-list. A new dependency that
// adds one has to be reviewed and added here explicitly.
//
// 合并 manifest 检查（继移除 ONNX Runtime provider、没有 INTERNET 权限、关闭 ONNX Runtime 遥测事件
// 之后，防止联网和遥测的第四层）。对每个变体，`check` 会解析合并后的 manifest：若请求了 CAMERA 和
// 应用自身 DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION 以外的权限，或声明了既不在应用包名下、也不在
// 下面允许列表中的 provider、service 或 receiver，或不在允许列表中的 App Startup 初始化器，则构建
// 失败。新依赖若添加了此类组件，必须经过审查
// 并在这里显式加入。
// ---------------------------------------------------------------------------------------------

/**
 * Fails if the merged manifest requests an unexpected permission or declares an unexpected
 * provider, service or receiver.
 *
 * 若合并后的 manifest 请求了意外的权限，或声明了意外的 provider、service 或 receiver，则失败。
 */
@CacheableTask
abstract class CheckMergedManifest : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val manifest: RegularFileProperty

    /** The application package; components inside it are ours. / 应用包名；其下的组件属于本应用。 */
    @get:Input
    abstract val ownPackage: Property<String>

    @get:Input
    abstract val allowedPermissions: SetProperty<String>

    @get:Input
    abstract val allowedComponents: SetProperty<String>

    /** App Startup initialisers (meta-data with value "androidx.startup"). / App Startup 初始化器（值为 "androidx.startup" 的 meta-data）。 */
    @get:Input
    abstract val allowedStartupInitializers: SetProperty<String>

    /** Written when the check passes, so the task is up to date until an input changes. / 检查通过时写入，使任务在输入变化前保持最新。 */
    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val androidNs = "http://schemas.android.com/apk/res/android"
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val document = factory.newDocumentBuilder().parse(manifest.get().asFile)
        val problems = ArrayList<String>()
        val allowed = ArrayList<String>()
        for (tag in listOf("uses-permission", "uses-permission-sdk-23")) {
            val nodes = document.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val name = (nodes.item(i) as Element).getAttributeNS(androidNs, "name")
                if (name in allowedPermissions.get()) {
                    allowed.add("<$tag> $name")
                } else {
                    problems.add("<$tag android:name=\"$name\"> is not allowed")
                }
            }
        }
        val prefix = ownPackage.get() + "."
        for (tag in listOf("provider", "service", "receiver")) {
            val nodes = document.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val name = (nodes.item(i) as Element).getAttributeNS(androidNs, "name")
                if (name.startsWith(prefix) || name in allowedComponents.get()) {
                    allowed.add("<$tag> $name")
                } else {
                    problems.add("<$tag android:name=\"$name\"> is not in $prefix* or the allow-list")
                }
            }
        }
        // App Startup runs these at process start, so a library could start telemetry this way.
        // App Startup 会在进程启动时运行这些初始化器，库可能借此启动遥测。
        val metaData = document.getElementsByTagName("meta-data")
        for (i in 0 until metaData.length) {
            val element = metaData.item(i) as Element
            if (element.getAttributeNS(androidNs, "value") != "androidx.startup") continue
            val name = element.getAttributeNS(androidNs, "name")
            if (name in allowedStartupInitializers.get()) {
                allowed.add("<meta-data> androidx.startup initializer $name")
            } else {
                problems.add("App Startup initializer <meta-data android:name=\"$name\"> is not on the allow-list")
            }
        }
        if (problems.isNotEmpty()) {
            throw GradleException(
                "Merged manifest ${manifest.get().asFile} has unexpected entries:\n" +
                    problems.joinToString("\n") { "  - $it" } +
                    "\nRemove them (tools:node=\"remove\") or, after review, allow them in app/build.gradle.kts.",
            )
        }
        report.get().asFile.writeText(allowed.sorted().joinToString("\n", postfix = "\n"))
    }
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        val guard = tasks.register<CheckMergedManifest>("check${name}MergedManifest") {
            group = LifecycleBasePlugin.VERIFICATION_GROUP
            description = "Fails if the merged ${variant.name} manifest has unexpected permissions or components."
            manifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
            ownPackage.set("io.github.blackmesacanteen.idcardocr")
            allowedPermissions.set(
                setOf(
                    "android.permission.CAMERA",
                    // Declared by androidx.core for its own not-exported receivers.
                    // 由 androidx.core 为其自身不导出的 receiver 声明。
                    "io.github.blackmesacanteen.idcardocr.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
                ),
            )
            // Exactly the third-party components in the merged manifest today.
            // 恰好是当前合并 manifest 中的第三方组件。
            allowedComponents.set(
                setOf(
                    // CameraX: holds the camera configuration (no network).
                    // CameraX：保存相机配置（不联网）。
                    "androidx.camera.core.impl.MetadataHolderService",
                    // AndroidX App Startup: runs library initialisers at start.
                    // AndroidX App Startup：在启动时运行库的初始化器。
                    "androidx.startup.InitializationProvider",
                    // AndroidX ProfileInstaller: installs the baseline profile (local only).
                    // AndroidX ProfileInstaller：安装基线配置文件（仅本地）。
                    "androidx.profileinstaller.ProfileInstallReceiver",
                ),
            )
            allowedStartupInitializers.set(
                setOf(
                    "androidx.lifecycle.ProcessLifecycleInitializer",
                    "androidx.profileinstaller.ProfileInstallerInitializer",
                ),
            )
            report.set(layout.buildDirectory.file("reports/merged-manifest-guard/${variant.name}.txt"))
        }
        tasks.named("check") { dependsOn(guard) }
    }
}
