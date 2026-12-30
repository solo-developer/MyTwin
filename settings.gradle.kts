pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "MyTwin"
include(":app")
// Emulator-only stand-in for WhatsApp, for testing screen reading. Never needed on a real phone.
include(":fakechat")
