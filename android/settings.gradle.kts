// Android project of the mobile repository (mobile.md 19.6). Integration-owned (23.1).
// Plugins are not resolved here: the root build script puts them on its class path by
// module coordinates, because not every plugin marker is in the offline cache.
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

rootProject.name = "android"
include(":core", ":app")
