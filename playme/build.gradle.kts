import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Play Me – eigenständige App für Videos von USB und Netzwerkfreigaben. Nutzt denselben Code wie der Launcher
// (Player, Glas-Design, Übersetzungen) direkt aus ../app – nichts doppelt, eine Verbesserung landet in beiden Apps.
val keystoreProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "app.amoenus.playme"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.amoenus.playme"
        minSdk = 24
        targetSdk = 36
        versionCode = 71
        versionName = "1.0.69"
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
    }
    sourceSets["main"].java.srcDirs("src/main/java", "../app/src/main/java")
    // Schrift Figtree (und ihre Lizenz) wie im Launcher
    sourceSets["main"].res.srcDirs("src/main/res", "../app/src/main/res-fonts")
    sourceSets["main"].assets.srcDirs("src/main/assets", "../app/src/main/assets")

    signingConfigs {
        if (keystoreProps.isNotEmpty()) create("release") {
            storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
            storePassword = keystoreProps.getProperty("storePassword")
            keyAlias = keystoreProps.getProperty("keyAlias")
            keyPassword = keystoreProps.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "../app/proguard-rules.pro", "proguard-rules.pro")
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
        val roboJars = File(System.getProperty("user.home"), "robolectric-jars")
        if (roboJars.isDirectory) unitTests.all {
            it.systemProperty("robolectric.offline", "true")
            it.systemProperty("robolectric.dependency.dir", roboJars.path)
        }
    }
    packaging {
        resources.excludes += listOf("META-INF/versions/9/OSGI-INF/MANIFEST.MF", "META-INF/DEPENDENCIES")
        // Native Bibliotheken gepackt lassen (APK ~28 MB statt ~52 MB)
        jniLibs.useLegacyPackaging = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.05.00"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.tv:tv-material:1.0.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("dev.jdtech.mpv:libmpv:1.0.0")
    implementation("androidx.media3:media3-exoplayer:1.6.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.6.1")
    implementation("androidx.media3:media3-ui:1.6.1")
    // Netzwerkfreigaben (Windows/Samba, SMB 2/3) inkl. Liste der Freigaben eines Servers
    // jcifs-ng 2.1.10 mit slf4j-api 1.7.36 und bcprov-jdk18on 1.76 (aus Maven Central, als Dateien beigelegt)
    implementation(files("libs/jcifs-ng-2.1.10.jar", "libs/slf4j-api-1.7.36.jar", "libs/bcprov-jdk18on-1.76.jar"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
