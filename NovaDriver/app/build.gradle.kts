import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// FCM config arrives as google-services.json (Firebase console → Project settings → Your apps).
// Without it the app still builds; push registration is simply inert.
val hasGoogleServices = file("google-services.json").exists()
if (hasGoogleServices) {
    apply(plugin = "com.google.gms.google-services")
}

// Same API addresses as the rider app (see Nova/app/build.gradle.kts). In local.properties:
//   nova.api.base.url=https://...   release builds; default is production, https://api.novataxis.co.nz
//   nova.api.dev.url=http://...     debug builds; default is production too. "lan" means this Mac's
//                                   Wi-Fi IP, port 3000, for a phone on the same Wi-Fi as `cargo run`.
val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val productionApiBaseUrl = "https://api.novataxis.co.nz"
val apiBaseUrl: String = localProps.getProperty("nova.api.base.url", productionApiBaseUrl)
// Release variants also build under aggregate tasks (build, assemble, bundle), so the https check covers those.
val isReleaseVariantBuilt: Boolean = gradle.startParameter.taskNames.any { task ->
    val name = task.substringAfterLast(':')
    name.contains("release", ignoreCase = true) || name in setOf("build", "assemble", "bundle")
}
val isReleaseTaskRequested: Boolean = gradle.startParameter.taskNames.any { task ->
    task.contains("release", ignoreCase = true)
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

// Android Maps SDK key (map tiles only). Put MAPS_API_KEY=... in local.properties; when it is missing
// the rider app's local.properties is used (same Google Cloud project). In Google Cloud the key must
// allow this app's package (com.nova.drivers) + signing SHA-1 under "Android apps".
val riderProps = Properties().apply {
    val file = rootProject.file("../Nova/local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val mapsApiKey: String = localProps.getProperty("MAPS_API_KEY") ?: riderProps.getProperty("MAPS_API_KEY", "")

// Play Store version. CI passes -Pnova.versionCode=<n> -Pnova.versionName=<name> so every upload
// gets a higher versionCode; local builds keep 1 / "1.0".
val novaVersionCode: Int = (findProperty("nova.versionCode") as String?)?.toInt() ?: 1
val novaVersionName: String = (findProperty("nova.versionName") as String?) ?: "1.0"

android {
    namespace = "com.nova.driver"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.nova.drivers"
        minSdk = 26
        targetSdk = 37
        versionCode = novaVersionCode
        versionName = novaVersionName
        manifestPlaceholders["MAPS_API_KEY"] = mapsApiKey
        // Without a key the app shows the drawn MapBackdrop instead of a blank grey map.
        buildConfigField("boolean", "MAPS_ENABLED", mapsApiKey.isNotBlank().toString())
        // Cloud-styled vector map (Google Cloud > Map management). Not a secret; MAPS_MAP_ID in
        // local.properties overrides it. Empty falls back to the app's own JSON map style.
        buildConfigField("String", "MAPS_MAP_ID", "\"${localProps.getProperty("MAPS_MAP_ID", "cf4bd68dc09ca47c3d173666")}\"")
    }

    signingConfigs {
        create("release") {
            // One shared upload key (same developer account) for the driver's Play App Signing.
            storeFile = file("release-key.jks")
            storePassword = riderProps.getProperty("keystore.password")
            keyAlias = riderProps.getProperty("key.alias")
            keyPassword = riderProps.getProperty("key.password")
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "API_BASE_URL", "\"$devApiBaseUrl\"")
        }
        release {
            val releaseApiBaseUrl = apiBaseUrl.also {
                check(!isReleaseVariantBuilt || it.startsWith("https://")) {
                    "Set nova.api.base.url=https://<your-production-api> in local.properties before building a release."
                }
            }
            val releaseMapsApiKey = mapsApiKey.also {
                check(!isReleaseTaskRequested || it.isNotBlank()) {
                    "Set MAPS_API_KEY=... in local.properties (or ../Nova/local.properties) before building a release."
                }
            }
            buildConfigField("String", "API_BASE_URL", "\"${releaseApiBaseUrl.ifBlank { "https://api.example.invalid" }}\"")
            // Keep the manifest key in sync with the validated release key.
            manifestPlaceholders["MAPS_API_KEY"] = releaseMapsApiKey
            signingConfig = signingConfigs.getByName("release")
            // Reduces shipped code/resources for Play.
            isMinifyEnabled = true
            isShrinkResources = true
            ndk {
                debugSymbolLevel = "SYMBOL_TABLE"
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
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
}

dependencies {
    implementation(project(":core:designsystem"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.graphics.shapes)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.okhttp)
    implementation(libs.google.play.services.location)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.google.maps.compose)
    implementation(libs.androidx.credentials)
    implementation(libs.stream.webrtc.android)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.libphonenumber)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.compose)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(libs.junit)
}

kotlin {
    compilerOptions {
        // MaterialShapes, RoundedPolygon.toShape() and LoadingIndicator are still marked
        // @ExperimentalMaterial3ExpressiveApi in material3 1.5.0-rc01.
        optIn.add("androidx.compose.material3.ExperimentalMaterial3ExpressiveApi")
        // ModalBottomSheet drag handle, sheet state etc.
        optIn.add("androidx.compose.material3.ExperimentalMaterial3Api")
    }
}
