// Android library: the scanner use case and its ports (OcrEngine, CardRectifier,
// FrameQualityGate). Light dependencies only: no CameraX, Compose, ONNX Runtime or OpenCV.
import kotlinx.validation.KotlinApiBuildTask
import kotlinx.validation.KotlinApiCompareTask
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.blackmesacanteen.idcardocr.scanner"
    // 36, not 37: the build container ships platform 36 only. Raise together with :app.
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }
}

kotlin {
    explicitApi()
}

dependencies {
    // The ports and results expose core types (TextLine, IdCardFront, ...).
    api(project(":idcard-core"))

    testImplementation(libs.junit)
}

// Public API check: api/idcard-scanner.api is the committed dump. `check` runs checkKotlinAbi;
// updateKotlinAbi rewrites the dump after an intended API change. Same task names and dump format
// as Kotlin's built-in ABI validation used in :idcard-core.
//
// Why not Kotlin's built-in validation here: with AGP's built-in Kotlin, KGP 2.4.21 registers the
// tasks but never feeds them the compiled classes (its setup action only runs for the
// kotlin-jvm/kotlin-android plugins), so the dump is empty, and the class it would need to
// configure (KotlinAbiDumpTaskImpl) is internal. The standalone validator plugin has the same gap
// (https://github.com/Kotlin/binary-compatibility-validator/issues/312) but its task types are
// public, so they are registered here on the release classes. Switch to `kotlin { abiValidation() }`
// once KGP supports AGP's built-in Kotlin.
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
