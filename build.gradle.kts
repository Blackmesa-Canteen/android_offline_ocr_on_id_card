// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    // Not applied anywhere: :idcard-scanner registers its public task types directly.
    alias(libs.plugins.kotlinx.binary.compatibility.validator) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
