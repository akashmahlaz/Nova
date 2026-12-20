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

// API addresses. Every build talks to production (https://api.novataxis.co.nz) unless told otherwise.
// In local.properties (not committed):
//   nova.api.base.url=https://...   release builds only; must be https
//   nova.api.dev.url=http://...     debug builds only; set it to use a server on this Mac
val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
// Release builds talk to production (api.novataxis.co.nz) unless `nova.api.base.url` overrides it.
val productionApiBaseUrl = "https://api.novataxis.co.nz"
val apiBaseUrl: String = localProps.getProperty("nova.api.base.url", productionApiBaseUrl)
// Release variants also build under aggregate tasks (build, assemble, bundle), so the https check covers those.
val isReleaseVariantBuilt: Boolean = gradle.startParameter.taskNames.any { task ->
    val name = task.substringAfterLast(':')
    name.contains("release", ignoreCase = true) || name in setOf("build", "assemble", "bundle")
}

// Debug builds (Android Studio Run) talk to production too, so a phone never calls a laptop that
// isn't running the server. To use a server on this Mac instead:
//   1. -Pnova.api.dev.url=...            (one-off, e.g. http://10.0.2.2:3000 for the emulator)
//   2. nova.api.dev.url in local.properties
//   3. nova.api.dev.url=lan              this Mac's current Wi-Fi/LAN IPv4, port 3000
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

// Android Maps SDK key (map tiles only). Put MAPS_API_KEY=... in local.properties. In Google Cloud,
// restrict it to "Android apps" with this package name + signing SHA-1, and to "Maps SDK for Android".
// It is a different key from the server's GOOGLE_MAPS_API_KEY (Places/Routes/Geocoding).
val mapsApiKey: String = localProps.getProperty("MAPS_API_KEY", "")

// Play Store version. CI passes -Pnova.versionCode=<n> -Pnova.versionName=<name> so every upload
// gets a higher versionCode; local builds keep 1 / "1.0".
val novaVersionCode: Int = (findProperty("nova.versionCode") as String?)?.toInt() ?: 1
val novaVersionName: String = (findProperty("nova.versionName") as String?) ?: "1.0"

android {
    namespace = "com.nova.rider"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.nova.kiwiriders"
        minSdk = 26
        targetSdk = 37
        versionCode = novaVersionCode
        versionName = novaVersionName
        manifestPlaceholders["MAPS_API_KEY"] = mapsApiKey
        // Without a key the app falls back to the drawn MapBackdrop instead of a blank grey map.
        buildConfigField("boolean", "MAPS_ENABLED", mapsApiKey.isNotBlank().toString())
        // Cloud-styled vector map (Google Cloud > Map management). Not a secret; MAPS_MAP_ID in
        // local.properties overrides it. Empty falls back to the app's own JSON map style.
        buildConfigField("String", "MAPS_MAP_ID", "\"${localProps.getProperty("MAPS_MAP_ID", "cf4bd68dc09ca47c3d173666")}\"")
    }

    signingConfigs {
        create("release") {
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
    implementation(libs.libphonenumber)
    implementation(libs.google.play.services.auth.api.phone)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.google.maps.compose)
    implementation(libs.okhttp)
    implementation(libs.stripe.android)
    implementation(libs.stream.webrtc.android)
    implementation(libs.google.play.services.location)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)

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
