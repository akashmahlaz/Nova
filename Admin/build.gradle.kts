// Top-level build file where you can add configuration options common to all sub-projects/modules.
buildscript {
    dependencies {
        // AGP 9 ships built-in Kotlin. Declaring KGP here pins it to the same version as the
        // Compose and serialization compiler plugins (as the rider app does).
        classpath(libs.kotlin.gradle.plugin)
        // Applied conditionally in :app only when google-services.json is present.
        classpath("com.google.gms:google-services:${libs.versions.googleServices.get()}")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
