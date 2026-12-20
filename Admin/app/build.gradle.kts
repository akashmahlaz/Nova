import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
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

// API addresses, same rules as the rider and driver apps. Every build talks to production
// (https://api.novataxis.co.nz) unless told otherwise in local.properties (not committed):
//   nova.api.base.url=https://...   release builds only; must be https
//   nova.api.dev.url=http://...     debug builds only ("lan" = this Mac's Wi-Fi address, port 3000)
val productionApiBaseUrl = "https://api.novataxis.co.nz"
val apiBaseUrl: String = localProps.getProperty("nova.api.base.url", productionApiBaseUrl)
val isReleaseVariantBuilt: Boolean = gradle.startParameter.taskNames.any { task ->
    val name = task.substringAfterLast(':')
    name.contains("release", ignoreCase = true) || name in setOf("build", "assemble", "bundle")
}
fun lanIpv4(): String? = NetworkInterface.getNetworkInterfaces().toList()
    .filter { it.isUp && !it.isLoopback && !it.isVirtual }
    .sortedBy { if (it.name == "en0") 0 else 1 }
    .flatMap { it.inetAddresses.toList() }
    .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
    ?.hostAddress
val devApiBaseUrl: String = ((findProperty("nova.api.dev.url") as String?)
    ?: localProps.getProperty("nova.api.dev.url"))
    ?.trim()?.takeIf { it.isNotEmpty() }
    ?.let { if (it == "lan") "http://${lanIpv4() ?: "10.0.2.2"}:3000" else it }
    ?: productionApiBaseUrl

// Play Store version. CI passes -Pnova.versionCode=<n> -Pnova.versionName=<name> so every upload
// gets a higher versionCode; local builds keep 1 / "1.0".
val novaVersionCode: Int = (findProperty("nova.versionCode") as String?)?.toInt() ?: 1
val novaVersionName: String = (findProperty("nova.versionName") as String?) ?: "1.0"

// Google Maps API key: reads Admin/local.properties first, then falls back to ../Nova/local.properties.
val mapsApiKey: String = localProps.getProperty("MAPS_API_KEY")?.trim()?.takeIf { it.isNotEmpty() }
    ?: run {
        val sibling = rootProject.file("../Nova/local.properties")
        if (sibling.exists()) Properties().apply { sibling.inputStream().use { load(it) } }.getProperty("MAPS_API_KEY")?.trim()
        else null
    }.orEmpty()

android {
    namespace = "com.nova.admin"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.nova.admin"
        minSdk = 26
        targetSdk = 37
        versionCode = novaVersionCode
        versionName = novaVersionName
        manifestPlaceholders["MAPS_API_KEY"] = mapsApiKey
        buildConfigField("boolean", "MAPS_ENABLED", "${mapsApiKey.isNotBlank()}")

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
        debug {
            buildConfigField("String", "API_BASE_URL", "\"$devApiBaseUrl\"")
        }
        release {
            check(!isReleaseVariantBuilt || apiBaseUrl.startsWith("https://")) {
                "nova.api.base.url must be an https:// address for release builds (found $apiBaseUrl)."
            }
            isMinifyEnabled = true
            isShrinkResources = true
            ndk {
                debugSymbolLevel = "SYMBOL_TABLE"
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
            signingConfig = signingConfigs.getByName("release")
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests {
            // Robolectric needs the app's resources (the Roboto Flex font) for screenshot tests.
            isIncludeAndroidResources = true
            all { it.systemProperty("robolectric.pixelCopyRenderMode", "hardware") }
        }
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
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.graphics.shapes)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.google.maps.compose)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}

kotlin {
    compilerOptions {
        // MaterialShapes, RoundedPolygon.toShape() and LoadingIndicator are still marked
        // @ExperimentalMaterial3ExpressiveApi in material3 1.5.0 (see docs/admin-app/m3-expressive.md).
        optIn.add("androidx.compose.material3.ExperimentalMaterial3ExpressiveApi")
        optIn.add("androidx.compose.material3.ExperimentalMaterial3Api")
        // FontVariation.Settings for the Roboto Flex variable font (weight, width, optical size).
        optIn.add("androidx.compose.ui.text.ExperimentalTextApi")
    }
}
