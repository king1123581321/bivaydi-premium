import java.util.Properties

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
        // CI çalıştırma numarası → her APK benzersiz ve güncellenebilir sürüm
        val run = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0
        versionCode = 200 + run
        versionName = "2.$run"
        // Uygulama içi güncelleme adresi: CI, sunucuda elle kurulan tools/oracle/update-server.sh dosyasından okur; boşsa kapalı.
        buildConfigField("String", "UPDATE_URL", "\"${System.getenv("BIVAYDI_UPDATE_URL") ?: ""}\"")
        // Uzaktan Tanılama Bağlantısı (CarLink). Öncelik: ortam değişkeni (CI'da GitHub Secret/Variable) →
        // depo kökündeki carlink.properties → boş. CARLINK_URL + CARLINK_KEY (varsayılan taşıyıcı: Google Apps Script)
        // ya da yalnız CARLINK_TOKEN (+CARLINK_REPO, ikinci seçenek: GitHub). Hepsi boşsa özellik APK'da gizlenir.
        // Değerler hiçbir adımda yazdırılmaz.
        val carlinkProps = Properties()
        rootProject.file("carlink.properties").takeIf { it.isFile }?.reader(Charsets.UTF_8)?.use { carlinkProps.load(it) }
        fun carlink(name: String, default: String = ""): String {
            val v = System.getenv(name)?.trim()?.ifBlank { null } ?: carlinkProps.getProperty(name)?.trim()?.ifBlank { null } ?: default
            // Java dize sabiti olarak güvenli: denetim karakteri yok, \ ve " kaçışlı.
            return "\"" + v.filter { it >= ' ' }.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        }
        buildConfigField("String", "CARLINK_URL", carlink("CARLINK_URL"))
        buildConfigField("String", "CARLINK_KEY", carlink("CARLINK_KEY"))
        buildConfigField("String", "CARLINK_TOKEN", carlink("CARLINK_TOKEN"))
        buildConfigField("String", "CARLINK_REPO", carlink("CARLINK_REPO", "king1123581321/bivaydi-car-link"))
        // DiLink 5.0 (Qualcomm, 64-bit) — yalnız arm64: APK boyutu yarıya iner.
        ndk {
            abiFilters += listOf("arm64-v8a")
            // Yalnız emülatörde ekran görüntüsü almak için: -PextraAbi=x86_64
            (project.findProperty("extraAbi") as String?)?.let { abiFilters += it }
        }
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
            // R8: kullanılmayan kod (ör. material-icons-extended'in binlerce ikonu) ve kaynaklar atılır.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }

    testOptions { unitTests.isReturnDefaultValues = true }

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
    kotlinOptions {
        jvmTarget = "17"
        // Compose kararlılık yapılandırması (core:vehicle modelleri) + isteğe bağlı derleyici raporları (-PcomposeReports).
        val composePlugin = "plugin:androidx.compose.compiler.plugins.kotlin"
        freeCompilerArgs += listOf("-P", "$composePlugin:stabilityConfigurationPath=${rootProject.file("compose_stability.conf").absolutePath}")
        if (project.hasProperty("composeReports")) {
            val out = project.layout.buildDirectory.dir("compose").get().asFile.absolutePath
            freeCompilerArgs += listOf("-P", "$composePlugin:reportsDestination=$out", "-P", "$composePlugin:metricsDestination=$out")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    composeOptions { kotlinCompilerExtensionVersion = libs.versions.composeCompiler.get() }
    packaging {
        resources { excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/*.kotlin_module", "DebugProbesKt.bin", "/kotlin/**") }
        // .so dosyaları APK içinde sıkıştırılsın (kurulumda çıkarılır): Filament ~%60 küçülür.
        jniLibs { useLegacyPackaging = true }
    }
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
    // Baseline Profile (src/main/baseline-prof.txt): ilk açılış ve ana ekran/dock/kadran yolları JIT beklemeden derlenir.
    implementation(libs.androidx.profileinstaller)
    // Telefon uygulaması bağlantısı (app/.../link): WebRTC P2P, sinyalleşme WebSocket'i, eşleştirme QR'ı.
    implementation(libs.webrtc.android)
    implementation(libs.okhttp)
    implementation(libs.zxing.core)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.bundles.compose)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
