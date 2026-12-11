// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    // Not applied anywhere: :idcard-scanner registers its public task types directly.
    alias(libs.plugins.kotlinx.binary.compatibility.validator) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

// Maven coordinates and POM of the three published libraries (each library applies maven-publish
// and declares its own publication). JitPack's convention for one module of a multi-module
// repository is com.github.User.Repo:Module:Tag (https://docs.jitpack.io/building/). JitPack sets
// JITPACK=true and VERSION=<tag or commit>; publishing under that version keeps the versions in the
// POMs (scanner -> core, ppocr -> scanner) equal to the one the consumer asks for. Elsewhere the
// version is VERSION_NAME.
// 三个发布的库的 Maven 坐标和 POM（每个库各自应用 maven-publish 并声明自己的发布）。JitPack 对多
// 模块仓库中单个模块的约定是 com.github.User.Repo:Module:Tag。JitPack 会设置 JITPACK=true 和
// VERSION=<标签或提交>；以该版本发布，可使 POM 中的版本（scanner -> core，ppocr -> scanner）与使用方
// 请求的版本一致。其他情况下版本为 VERSION_NAME。
val libraryGroup = "com.github.Blackmesa-Canteen.android_offline_ocr_on_id_card"
val libraryVersion: String = providers.environmentVariable("JITPACK")
    .filter { it == "true" }
    .flatMap { providers.environmentVariable("VERSION") }
    .orElse(providers.gradleProperty("VERSION_NAME"))
    .get()
val repositoryUrl = "https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card"

subprojects {
    pluginManager.withPlugin("maven-publish") {
        group = libraryGroup
        version = libraryVersion
        extensions.configure<PublishingExtension> {
            publications.withType<MavenPublication>().configureEach {
                pom {
                    url.set(repositoryUrl)
                    licenses {
                        license {
                            name.set("MIT License")
                            url.set("$repositoryUrl/blob/main/LICENSE")
                            distribution.set("repo")
                        }
                    }
                    developers {
                        developer {
                            id.set("996Worker")
                            name.set("996Worker")
                            url.set("https://github.com/Blackmesa-Canteen")
                        }
                    }
                    scm {
                        url.set(repositoryUrl)
                        connection.set("scm:git:$repositoryUrl.git")
                        developerConnection.set("scm:git:$repositoryUrl.git")
                    }
                    issueManagement {
                        system.set("GitHub")
                        url.set("$repositoryUrl/issues")
                    }
                }
            }
        }
    }
}
