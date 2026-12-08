pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }   // Vosk и JNA лежат в Maven Central
}
rootProject.name = "OfflineKeyboard"
include(":ime", ":core-input", ":swipe-engine", ":asr", ":clipboard", ":dictionary")
