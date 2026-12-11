// Pure Kotlin/JVM: the ID card domain (geometry, OCR text lines, parsing, voting). No Android.
@file:OptIn(ExperimentalAbiValidation::class)

import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    alias(libs.plugins.kotlin.jvm)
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
