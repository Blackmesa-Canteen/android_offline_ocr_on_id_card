// Repository scoping. Each group is served by as few repositories as possible:
// - androidx.* and com.android.* come only from Google Maven (exclusiveContent), so Maven Central
//   can never serve them.
// - com.google.* is split between the two (com.google.android.material is on Google Maven;
//   Guava, Dagger, AutoValue, Gson and protobuf are on Maven Central), so Google Maven is asked
//   for it but cannot be exclusive.
// - Maven Central for everything else.
// The Gradle Plugin Portal is not listed: every plugin used here resolves from Google Maven or
// Maven Central.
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
