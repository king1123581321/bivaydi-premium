// bivaydi telefon uygulaması — araç uygulamasından AYRI, bağımsız Gradle derlemesi.
// Kök derlemeye (settings.gradle.kts) eklenmez: araç APK'sının kuralları (targetSdk 31 vb.) buna uygulanmaz,
// araç derlemesi de bundan etkilenmez. Derleme: gradle -p companion/android assembleRelease
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "bivaydi-companion"
