import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Eigener Signaturschlüssel: keystore.properties im Projektordner (nicht im Git).
// Fehlt die Datei, wird mit dem Debug-Schlüssel signiert (nur zum Testen).
val keystoreProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "app.amoenus.launcher"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.amoenus.launcher"
        minSdk = 21
        targetSdk = 36
        versionCode = 142
        versionName = "2.0.0"
        // Nur ARM-Fernseher und -Boxen; spart rund 50 MB an mpv/FFmpeg-Bibliotheken für x86
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
    }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) create("release") {
            storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
            storePassword = keystoreProps.getProperty("storePassword")
            keyAlias = keystoreProps.getProperty("keyAlias")
            keyPassword = keystoreProps.getProperty("keyPassword")
        }
    }

    // Schrift Figtree liegt in einem eigenen Ordner, den auch Play Me mitbenutzt
    sourceSets["main"].res.srcDirs("src/main/res", "src/main/res-fonts")

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Ohne Internetzugang: Robolectric-Android-Jars aus einem lokalen Ordner (falls vorhanden)
        val roboJars = File(System.getProperty("user.home"), "robolectric-jars")
        if (roboJars.isDirectory) unitTests.all {
            it.systemProperty("robolectric.offline", "true")
            it.systemProperty("robolectric.dependency.dir", roboJars.path)
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.05.00"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.tv:tv-material:1.0.0")

    // Eingebauter Player: mpv (FFmpeg, alle Codecs, libass-Untertitel) und Media3 (Android-Player) zur Wahl
    implementation("dev.jdtech.mpv:libmpv:1.0.0")
    implementation("androidx.media3:media3-exoplayer:1.6.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.6.1")
    implementation("androidx.media3:media3-ui:1.6.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
