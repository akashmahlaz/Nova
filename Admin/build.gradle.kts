// Top-level build file where you can add configuration options common to all sub-projects/modules.
buildscript {
    dependencies {
        // Applied conditionally in :app only when google-services.json is present.
        classpath("com.google.gms:google-services:${libs.versions.googleServices.get()}")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
