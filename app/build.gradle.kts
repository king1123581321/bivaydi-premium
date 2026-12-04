plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.bivaydi.premium"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.bivaydi.premium"
        minSdk = 29
        // DiLink 5.0 (Android 12): targetSdk 34 → "Fail in installation of desktop apps". 31 zorunlu.
        targetSdk = 31
        versionCode = 200
        versionName = "2.0.0-ultra"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("keystore/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        // 2048-bit RSA release anahtarı. CI'da BIVAYDI_KEYSTORE_* ortam değişkenleri (GitHub
        // Secrets) verilirse onlar kullanılır; yoksa depodaki kişisel yan-yükleme anahtarı.
        // Anahtar sabit kaldığı sürece araçta güncelleme için kaldır-kur gerekmez.
        create("release") {
            val envStore = System.getenv("BIVAYDI_KEYSTORE_FILE")
            storeFile = if (!envStore.isNullOrBlank()) file(envStore) else rootProject.file("keystore/bivaydi-release.jks")
            storePassword = System.getenv("BIVAYDI_KEYSTORE_PASSWORD")?.ifBlank { null } ?: "bivaydi-seal-2026"
            keyAlias = System.getenv("BIVAYDI_KEY_ALIAS")?.ifBlank { null } ?: "bivaydi"
            keyPassword = System.getenv("BIVAYDI_KEY_PASSWORD")?.ifBlank { null } ?: "bivaydi-seal-2026"
            storeType = "PKCS12"
            // DiLink paket yükleyicisi için v1 (JAR) + v2 (APK Signature Scheme) zorunlu.
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = false
            enableV4Signing = false
        }
    }

    buildTypes {
        debug { signingConfig = signingConfigs.getByName("debug") }
        release {
            isDebuggable = false
            isJniDebuggable = false
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    lint {
        // targetSdk 31 bilinçli seçim (DiLink 5.0). Play Store kuralı olan ExpiredTargetSdkVersion
        // release derlemesini durdurmasın.
        disable += setOf("ExpiredTargetSdkVersion", "OldTargetApi")
        checkReleaseBuilds = false
        abortOnError = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = libs.versions.composeCompiler.get() }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

dependencies {
    implementation(project(":core:ui"))
    implementation(project(":core:vehicle"))
    implementation(project(":feature:launcher"))
    implementation(project(":feature:navigation"))
    implementation(project(":feature:telemetry"))
    implementation(project(":feature:sentry"))
    implementation(project(":feature:media"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.service)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.bundles.compose)
}
