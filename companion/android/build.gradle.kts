// Telefon uygulaması (Android): bağlantı sunucusundaki PWA'yı tam ekran gösteren ince kabuk.
// Chrome varsa Trusted Web Activity (Web Push bildirimleri bu uygulamanın kanalına düşer), yoksa WebView.
// Bu bir TELEFON uygulamasıdır: DiLink kuralları (targetSdk 31, izin kısıtları) ona uygulanmaz.
plugins {
    id("com.android.application") version "8.5.2"
    id("org.jetbrains.kotlin.android") version "1.9.24"
}

android {
    namespace = "com.bivaydi.companion"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.bivaydi.companion"
        minSdk = 26
        targetSdk = 34
        val run = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0
        versionCode = 100 + run
        versionName = "1.$run"
        // Sunucu adresi: CI'da sahibin Oracle sunucusundaki ~/.config/bivaydi/link/url (deploy.sh yazar); boşsa ilk açılışta sorulur.
        val url = (System.getenv("BIVAYDI_LINK_URL") ?: "").trim().filter { it > ' ' && it != '"' && it != '\\' }
        buildConfigField("String", "LINK_URL", "\"$url\"")
    }

    signingConfigs {
        // Araç uygulamasıyla aynı anahtar (CI'da BIVAYDI_KEYSTORE_* gizli değerleri varsa onlar). Sunucudaki
        // /.well-known/assetlinks.json bu anahtarın SHA-256 parmak iziyle TWA'yı doğrular (deploy-link.yml).
        create("release") {
            val envStore = System.getenv("BIVAYDI_KEYSTORE_FILE")
            storeFile = if (!envStore.isNullOrBlank()) file(envStore) else file("../../keystore/bivaydi-release.jks")
            storePassword = System.getenv("BIVAYDI_KEYSTORE_PASSWORD")?.ifBlank { null } ?: "bivaydi-seal-2026"
            keyAlias = System.getenv("BIVAYDI_KEY_ALIAS")?.ifBlank { null } ?: "bivaydi"
            keyPassword = System.getenv("BIVAYDI_KEY_PASSWORD")?.ifBlank { null } ?: "bivaydi-seal-2026"
            storeType = "PKCS12"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
    testOptions { unitTests.isReturnDefaultValues = true }
    lint { abortOnError = false; checkReleaseBuilds = false }
}

dependencies {
    // Trusted Web Activity başlatıcı + bildirim yetkilendirme hizmeti (Apache-2.0).
    implementation("com.google.androidbrowserhelper:androidbrowserhelper:2.5.0")
    // CustomTabsClient (TWA sağlayıcısı var mı) doğrudan kullanılıyor; compileSdk 34 ile uyumlu sürüm.
    implementation("androidx.browser:browser:1.8.0")
    testImplementation("junit:junit:4.13.2")
}
