// Pure Kotlin/JVM: the ID card domain (geometry, OCR text lines, parsing, voting). No Android.
@file:OptIn(ExperimentalAbiValidation::class)

import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    alias(libs.plugins.kotlin.jvm)
    `maven-publish`
}

kotlin {
    jvmToolchain(21)
    explicitApi()
    // Public API dump in api/; checkKotlinAbi runs with `check`, updateKotlinAbi rewrites the dump.
    abiValidation()
}

dependencies {
    testImplementation(libs.junit)
}

// Published with a sources jar; the javadoc jar is empty (the code is Kotlin, its KDoc is in the
// sources jar). Coordinates and POM: root build.gradle.kts.
// 发布时附带源码 jar；javadoc jar 为空（代码是 Kotlin，KDoc 在源码 jar 中）。坐标和 POM 见根目录
// build.gradle.kts。
java {
    withSourcesJar()
    withJavadocJar()
}

publishing {
    publications {
        register<MavenPublication>("release") {
            artifactId = "idcard-core"
            from(components["java"])
            pom {
                name.set("idcard-core")
                description.set(
                    "Rules for Chinese resident ID cards: ID number checksum, front and back parsers, " +
                        "multi-frame voting. Kotlin/JVM, no Android.",
                )
            }
        }
    }
}
