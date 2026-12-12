// Repository scoping. Each group is served by as few repositories as possible:
// - androidx.* and com.android.* come only from Google Maven (exclusiveContent), so Maven Central
//   can never serve them.
// - com.google.* is split between the two (com.google.android.material is on Google Maven;
//   Guava, Dagger, AutoValue, Gson and protobuf are on Maven Central), so Google Maven is asked
//   for it but cannot be exclusive.
// - Maven Central for everything else.
// The Gradle Plugin Portal is only a fallback for plugin markers (see below).
// Gradle Plugin Portal 仅作为插件标记的备用源（见下文）。
pluginManagement {
    repositories {
        exclusiveContent {
            forRepository { google() }
            filter {
                includeGroupByRegex("androidx(\\..+)?")
                includeGroupByRegex("com\\.android(\\..+)?")
            }
        }
        google {
            content {
                includeGroupByRegex("com\\.google(\\..+)?")
            }
        }
        mavenCentral()
        // Fallback for plugin markers: on 2026-12-11 Maven Central twice answered "not found" for
        // the Kotlin JVM plugin marker in CI and the release workflow (a rerun passed both times).
        // Gradle does not retry a "not found", so it now asks the Plugin Portal next, which hosts
        // the same markers. Dependency verification applies to whatever it serves.
        // 插件标记的备用源：2026-12-11 Maven Central 在 CI 和发布流程中两次对 Kotlin JVM 插件标记返回
        // "未找到"（两次重跑都通过）。Gradle 不会重试"未找到"，因此现在会接着查询同样托管这些标记的
        // Plugin Portal。它提供的任何文件同样受依赖校验约束。
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        exclusiveContent {
            forRepository { google() }
            filter {
                includeGroupByRegex("androidx(\\..+)?")
                includeGroupByRegex("com\\.android(\\..+)?")
            }
        }
        google {
            content {
                includeGroupByRegex("com\\.google(\\..+)?")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "IdCardOcr"
include(":idcard-core")
include(":idcard-scanner")
include(":idcard-ppocr")
include(":app")
