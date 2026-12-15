import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Custom FCM config arrives as google-services.json (Firebase console → Project settings → Your apps).
// Without it the app still builds.
val hasGoogleServices = file("google-services.json").exists()
if (hasGoogleServices) {
    apply(plugin = "com.google.gms.google-services")
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

// Play Store version. CI passes -Pnova.versionCode=<n> -Pnova.versionName=<name> so every upload
// gets a higher versionCode; local builds keep 1 / "1.0".
val novaVersionCode: Int = (findProperty("nova.versionCode") as String?)?.toInt() ?: 1
val novaVersionName: String = (findProperty("nova.versionName") as String?) ?: "1.0"

android {
    namespace = "com.nova.admin"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.nova.admin"
        minSdk = 24
        targetSdk = 37
        versionCode = novaVersionCode
        versionName = novaVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            // Upload key for the admin Play app (Admin/admin.jks). CI writes it to
            // Admin/app/release-key.jks from ADMIN_UPLOAD_KEYSTORE_BASE64.
            storeFile = file("release-key.jks")
            storePassword = localProps.getProperty("keystore.password")
            keyAlias = localProps.getProperty("key.alias")
            keyPassword = localProps.getProperty("key.password")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
