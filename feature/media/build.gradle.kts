plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.bivaydi.premium.feature.media"
    compileSdk = 34
    defaultConfig {
        minSdk = 29
        // Film & Dizi: isteğe bağlı TMDB anahtarı (v3 API Key ya da v4 Read Access Token). CI'da GitHub Secret TMDB_KEY;
        // yerelde boş → TMDB kapalı, katalog Internet Archive + küratörlü JSON üst verisiyle çalışır. Değer yazdırılmaz.
        val tmdb = (System.getenv("TMDB_KEY") ?: "").trim().filter { it >= ' ' }.replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "TMDB_KEY", "\"$tmdb\"")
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
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    implementation(project(":core:ui"))
    implementation(project(":core:vehicle"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.bundles.compose)
    // IPTV: tek ExoPlayer + HLS (media3-ui kullanılmaz: yüzey TextureView, denetimler Compose → daha küçük APK)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    // Müzik (yerel kitaplık): arka planda çalma + platform medya oturumu (MediaSessionService). Ek boyut ≈ 0,5 MB (R8 sonrası).
    implementation(libs.media3.session)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
