// :core, an Android library (mobile.md 19.6, 11.4): the generated UniFFI Kotlin bindings
// (../../bindings/kotlin, compiled from a shimmed copy: task bindingsShim below), NativeSurface
// (the one hand-written JNI entry), the native libraries in src/main/jniLibs/<abi>/ and JNA as
// an Android archive. Integration-owned.
import java.util.Properties
import javax.inject.Inject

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

// The generated bindings (committed in bindings/, bindings/README.md) do not compile until the
// Rust interface renames the error field `message` and AgentsChannel.close (see the header of
// ../bindings-shim.patch). Until the bindings are regenerated, the build compiles a copy with
// those two renames applied (scripts/apply-bindings-shim.sh); bindings/ itself is never
// written. After regeneration the script only copies; then remove this task and the patch.
abstract class BindingsShim : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val bindings: DirectoryProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val patch: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val script: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val exec: ExecOperations

    @TaskAction
    fun run() {
        exec.exec {
            commandLine("bash", script.get().asFile.absolutePath, outputDir.get().asFile.absolutePath)
        }
    }
}

val bindingsShim = tasks.register<BindingsShim>("bindingsShim") {
    bindings.set(rootProject.layout.projectDirectory.dir("../bindings/kotlin"))
    patch.set(rootProject.layout.projectDirectory.file("bindings-shim.patch"))
    script.set(rootProject.layout.projectDirectory.file("../scripts/apply-bindings-shim.sh"))
    outputDir.set(layout.buildDirectory.dir("generated/bindings-shim/kotlin"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.java?.addGeneratedSourceDirectory(bindingsShim, BindingsShim::outputDir)
    }
}
