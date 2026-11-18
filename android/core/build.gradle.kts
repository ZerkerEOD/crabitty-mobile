// :core, an Android library (mobile.md 19.6, 11.4): the generated UniFFI Kotlin bindings
// (../../bindings/kotlin), NativeSurface (the one hand-written JNI entry), the native
// libraries in src/main/jniLibs/<abi>/ and JNA as an Android archive. Integration-owned.
import java.util.Properties

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

val brand = Properties().apply {
    rootProject.file("brand.gradle.properties").inputStream().use { load(it) }
}

android {
    namespace = brand.getProperty("namespace") + ".core"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        consumerProguardFiles("consumer-rules.pro")
    }

    sourceSets {
        getByName("main") {
            // Generated bindings, committed in this repository (bindings/README.md).
            java.srcDir("../../bindings/kotlin")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // O6: JNA >= 5.12 as @aar (its Android native libraries); Apache-2.0 election (ADR 0116).
    api(libs.jna) { artifact { type = "aar" } }
    // UniFFI async functions complete Kotlin coroutines.
    api(libs.kotlinx.coroutines.android)
}
