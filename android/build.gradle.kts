// Root build (mobile.md 19.6). Integration-owned (23.1).
//
// The Gradle plugins come from this class path, resolved by module coordinates from the
// offline cache: the plugin marker of com.android.library 8.11.1 is not cached, and the
// Compose compiler plugin is not cached at all until owner item O6. `o6.fetched` in
// gradle.properties switches the Compose compiler plugin on once O6 is met; until then
// `./gradlew --offline help` configures the project without it.
buildscript {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    dependencies {
        classpath(libs.android.gradle)
        classpath(libs.kotlin.gradle)
        classpath(libs.google.services.gradle)
        if (providers.gradleProperty("o6.fetched").orNull == "true") {
            classpath(libs.kotlin.compose.gradle)
        }
    }
}
