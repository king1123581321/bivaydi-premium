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

rootProject.name = "bivaydi-premium"

include(
    ":app",
    ":core:ui",
    ":core:vehicle",
    ":feature:launcher",
    ":feature:navigation",
    ":feature:telemetry",
    ":feature:sentry",
    ":feature:media",
)
