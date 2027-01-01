plugins {
    id("com.android.application")
}

android {
    namespace = "com.aqrabmasjid.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.aqrabmasjid.app"
        minSdk = 26
        // Google Play requires Android 16 (API 36) for new apps and updates
        targetSdk = 36
        // Each GitHub build gets a higher number (Google Play needs this to accept updates)
        versionCode = (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1) + 1000
        versionName = "1.2"
        // Google Places key (GitHub secret GOOGLE_PLACES_KEY). Empty = the car list uses the free data.
        buildConfigField("String", "PLACES_KEY", "\"${System.getenv("GOOGLE_PLACES_KEY")?.trim().orEmpty()}\"")
    }
    buildFeatures { buildConfig = true }

    // Upload key for Google Play. The values come from GitHub secrets, never from the code.
    val ksFile = System.getenv("ANDROID_KEYSTORE_FILE")
    signingConfigs {
        // Test APK (GitHub link): one fixed key, so a new version installs over the old one.
        // This key is only for the test APK, not for Google Play.
        getByName("debug") {
            storeFile = file("test-signing.keystore")
            storePassword = "aqrabtest"
            keyAlias = "aqrabtest"
            keyPassword = "aqrabtest"
        }
        if (ksFile != null && file(ksFile).exists()) {
            create("release") {
                storeFile = file(ksFile)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                // Our key uses the same password as the keystore, so this secret is optional
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")?.takeIf { it.isNotEmpty() }
                    ?: System.getenv("ANDROID_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // Google Play asks for smaller, optimised code (R8). Rules: proguard-rules.pro
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
        // The same code as the Google Play build, with the test key: only for the emulator test
        create("shrunk") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// A copy of our web pages (mushaf, adhkar counter…) inside the app: they open with no internet.
// Taken from site/ at every build. Pages that need a map are left out.
val offlineSite = layout.buildDirectory.dir("generated/offlineSite")
val copyOfflineSite by tasks.registering(Sync::class) {
    from(rootProject.file("site")) {
        include("index.html", "*.js", "manifest.webmanifest", "icon-192.png", "icon-512.png", "qr.png", "qr-islam.png", "fonts/**",
            "quran/**", "qibla/index.html", "baqiyat/**", "duas/**", "rewards/**", "cal/**", "hijri/**", "suqya/**", "about/**", "privacy/**", "offline/**")
        exclude("sw.js", "**/README.md", "quran/tafsir/**", "quran/listen/**")   // tafsir books (60 MB) and «سمّع لي» files (56 MB): from the internet
        into("site")
    }
    into(offlineSite)
}
android.sourceSets.getByName("main").assets.srcDir(offlineSite.get().asFile)
tasks.named("preBuild") { dependsOn(copyOfflineSite) }

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    // In-app browser for recommended sites (back button returns to the app)
    implementation("androidx.browser:browser:1.8.0")
    // Not used directly: Google Play services brings the old 1.1.0, Google Play warns about it
    implementation("androidx.fragment:fragment:1.8.5")
    // Android Auto (Car App Library)
    implementation("androidx.car.app:app:1.4.0")
    // Location
    implementation("com.google.android.gms:play-services-location:21.3.0")
    // Quran radio player (live streams, follows redirects, keeps playing in the background)
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    // HLS streams (Nida Al-Islam from Saudi Radio Plus)
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    // Quran radio on the car screen (Android Auto)
    implementation("androidx.media3:media3-session:1.4.1")
    // Lock screen radio control (MediaStyle notification)
    implementation("androidx.media:media:1.7.0")
    // Qibla camera (CameraX works on more phones than the old camera API, e.g. Honor)
    implementation("androidx.activity:activity:1.10.1")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    // Google Play's own rating window
    implementation("com.google.android.play:review:2.0.2")
    // Asks Google Play if a newer version is out (UpdateAsk)
    implementation("com.google.android.play:app-update:2.1.0")
    // Prayer times (Umm Al-Qura and other methods)
    implementation("com.batoulapps.adhan:adhan:1.2.1")
}
