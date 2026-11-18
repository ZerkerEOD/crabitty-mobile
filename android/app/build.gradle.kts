// :app, the Compose application (mobile.md 19.6) with the flavours `play` (Firebase
// messaging) and `foss` (no Firebase). The application id and namespace come from the
// brand-generated brand.gradle.properties (19.3).
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val brand = Properties().apply {
    rootProject.file("brand.gradle.properties").inputStream().use { load(it) }
}

// Owner item O6: the Compose compiler plugin is applied only once it is in the cache.
val o6 = providers.gradleProperty("o6.fetched").orNull == "true"
if (o6) {
    apply(plugin = "org.jetbrains.kotlin.plugin.compose")
}

// Owner item O4: the play flavour uses Firebase only with the owner's google-services.json
// in src/play/ (not committed). Without it the plugin is not applied and FCM stays
// uninitialised at run time (the user picks UnifiedPush or nothing, 5.8).
val firebaseConfigured = file("src/play/google-services.json").exists()
if (firebaseConfigured) {
    apply(plugin = "com.google.gms.google-services")
}

android {
    namespace = brand.getProperty("namespace")
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = brand.getProperty("applicationId")
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 1
        versionName = "0.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            // Devices (aarch64-linux-android) and the x86_64 emulator image (owner item O5).
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("play") { dimension = "distribution" }
        create("foss") { dimension = "distribution" }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // No signing configuration: store signing is owner item O3 (nothing is published).
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = o6
    }

    sourceSets {
        getByName("main") {
            // The bundled terminal font (assets/fonts, OFL-1.1), copied to the core's fonts_dir
            // at start (ANDAPP's BundledFonts); assets/splash once O9 lands.
            assets.srcDir("../../assets")
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

if (firebaseConfigured) {
    // The foss flavour has no Firebase configuration and must not need one.
    tasks.configureEach {
        if (name.contains("Foss") && name.endsWith("GoogleServices")) enabled = false
    }
}

dependencies {
    implementation(project(":core"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.mlkit.barcode.scanning)
    implementation(libs.kotlinx.coroutines.android)

    "playImplementation"(libs.firebase.messaging)

    // O6: Compose
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
}
