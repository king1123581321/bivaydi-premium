plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.bivaydi.premium.feature.navigation"
    compileSdk = 34
    defaultConfig { minSdk = 29 }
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
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = libs.versions.composeCompiler.get() }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    implementation(project(":core:ui"))
    implementation(project(":core:vehicle"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.webkit)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.bundles.compose)
    // Araç içi görüntü YZ: çekirdek yorumlayıcı (NNAPI temsilcisi dahil) + GPU temsilcisi (yalnız arm64 .so,
    // sıkıştırılmış ~1–2 MB). support/task kütüphaneleri YOK → APK < 15 MB.
    implementation(libs.tensorflow.lite)
    implementation(libs.tensorflow.lite.gpu)
    implementation(libs.tensorflow.lite.gpu.api)
    // Sesli komut: Şimdi Çalınıyor medya denetimi + mikrofon izni (tıklanınca istenir)
    implementation(project(":feature:media"))
    implementation(libs.androidx.activity.compose)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    testImplementation(libs.kotlinx.coroutines.test)
}
