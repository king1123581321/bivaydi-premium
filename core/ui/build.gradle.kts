plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.bivaydi.premium.core.ui"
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
    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.bundles.compose)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
