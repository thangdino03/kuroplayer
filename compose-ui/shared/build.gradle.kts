import com.android.build.gradle.LibraryExtension
import org.gradle.internal.os.OperatingSystem
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

val hasAndroidSdk = findProject(":androidApp") != null
if (hasAndroidSdk) {
    apply(plugin = libs.plugins.androidLibrary.get().pluginId)
}

val audioCoreDir = rootProject.projectDir.parentFile.resolve("audio-core")
val uniffiKotlinOutDir = layout.buildDirectory.dir("generated/uniffi/kotlin")
val uniffiResourcesDir = layout.buildDirectory.dir("generated/uniffi/resources")

fun resolveCargoExecutable(): String {
    val envCargo = System.getenv("CARGO")
    if (!envCargo.isNullOrBlank() && file(envCargo).isFile) return envCargo
    val home = System.getProperty("user.home")
    val exe = if (OperatingSystem.current().isWindows) "cargo.exe" else "cargo"
    val defaultCargo = file("$home/.cargo/bin/$exe")
    if (defaultCargo.isFile) return defaultCargo.absolutePath
    return exe
}

fun hostNativeLibInfo(): Pair<String, String> {
    val os = OperatingSystem.current()
    val arch = System.getProperty("os.arch").lowercase()
    return when {
        os.isWindows -> "audio_core.dll" to "win32-x86-64/audio_core.dll"
        os.isMacOsX -> {
            val jnaArch = if (arch.contains("aarch64") || arch.contains("arm64")) "darwin-aarch64" else "darwin-x86-64"
            "libaudio_core.dylib" to "$jnaArch/libaudio_core.dylib"
        }
        else -> {
            val jnaArch = if (arch.contains("aarch64") || arch.contains("arm64")) "linux-aarch64" else "linux-x86-64"
            "libaudio_core.so" to "$jnaArch/libaudio_core.so"
        }
    }
}

val buildRustAudioCoreHost by tasks.registering(Exec::class) {
    group = "rust"
    description = "Builds audio-core Rust shared library for the host OS"
    workingDir = audioCoreDir
    inputs.dir(audioCoreDir.resolve("src"))
    inputs.file(audioCoreDir.resolve("Cargo.toml"))

    val (srcLibName, destRelPath) = hostNativeLibInfo()
    val compiledLib = audioCoreDir.resolve("target/release/$srcLibName")
    val targetResource = uniffiResourcesDir.map { it.file(destRelPath) }
    outputs.file(targetResource)

    val cargo = resolveCargoExecutable()
    commandLine(cargo, "build", "--release", "--lib")

    doFirst {
        val cargoBinDir = file(cargo).parentFile
        val extraPaths = mutableListOf<String>()
        if (cargoBinDir != null && cargoBinDir.isDirectory) {
            extraPaths.add(cargoBinDir.absolutePath)
        }
        if (OperatingSystem.current().isWindows) {
            val localAppData = System.getenv("LOCALAPPDATA")
            if (!localAppData.isNullOrBlank()) {
                val winGetLinks = file("$localAppData/Microsoft/WinGet/Links")
                if (winGetLinks.isDirectory) extraPaths.add(winGetLinks.absolutePath)
            }
        }
        if (extraPaths.isNotEmpty()) {
            val currentPath = System.getenv("PATH") ?: ""
            environment("PATH", "${extraPaths.joinToString(File.pathSeparator)}${File.pathSeparator}$currentPath")
        }
    }

    doLast {
        val destFile = targetResource.get().asFile
        destFile.parentFile.mkdirs()
        compiledLib.copyTo(destFile, overwrite = true)
    }
}

val generateUniffiBindings by tasks.registering(Exec::class) {
    group = "rust"
    description = "Generates Kotlin UniFFI bindings from audio-core"
    dependsOn(buildRustAudioCoreHost)
    workingDir = audioCoreDir
    inputs.dir(audioCoreDir.resolve("src"))
    inputs.file(audioCoreDir.resolve("Cargo.toml"))
    inputs.file(audioCoreDir.resolve("uniffi.toml"))
    outputs.dir(uniffiKotlinOutDir)

    val (srcLibName, _) = hostNativeLibInfo()
    val compiledLib = audioCoreDir.resolve("target/release/$srcLibName")
    val cargo = resolveCargoExecutable()

    doFirst {
        val outDirFile = uniffiKotlinOutDir.get().asFile
        outDirFile.mkdirs()
        val cargoBinDir = file(cargo).parentFile
        if (cargoBinDir != null && cargoBinDir.isDirectory) {
            val currentPath = System.getenv("PATH") ?: ""
            environment("PATH", "${cargoBinDir.absolutePath}${File.pathSeparator}$currentPath")
        }
        commandLine(
            cargo,
            "run",
            "--features",
            "cli",
            "--bin",
            "uniffi-bindgen",
            "--",
            compiledLib.absolutePath,
            audioCoreDir.resolve("uniffi.toml").absolutePath,
            outDirFile.absolutePath,
        )
    }

    doLast {
        val outDirFile = uniffiKotlinOutDir.get().asFile
        val ktFiles = outDirFile.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        println("UniFFI generated ${ktFiles.size} Kotlin file(s) in ${outDirFile.absolutePath}:")
        ktFiles.forEach { println(" - ${it.relativeTo(outDirFile)}") }
    }
}

kotlin {
    jvmToolchain(21)

    jvm()

    if (hasAndroidSdk) {
        androidTarget {
            compilerOptions {
                jvmTarget.set(JvmTarget.JVM_17)
            }
        }
    }

    sourceSets {
        val commonMain by getting {
            dependencies {
                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.material3)
                implementation(compose.ui)
            }
        }

        val jvmCommonMain by creating {
            dependsOn(commonMain)
            kotlin.srcDir(layout.buildDirectory.dir("generated/uniffi/kotlin").get().asFile)
            dependencies {
                compileOnly(libs.jna)
            }
        }

        val jvmMain by getting {
            dependsOn(jvmCommonMain)
            resources.srcDir(uniffiResourcesDir)
            dependencies {
                implementation(libs.jna)
            }
        }

        val jvmTest by getting {
            dependencies {
                implementation(kotlin("test"))
            }
        }

        if (hasAndroidSdk) {
            val androidMain by getting {
                dependsOn(jvmCommonMain)
                dependencies {
                    implementation("net.java.dev.jna:jna:${libs.versions.jna.get()}@aar")
                }
            }
        }
    }
}

if (hasAndroidSdk) {
    pluginManager.withPlugin("com.android.library") {
        extensions.configure<LibraryExtension> {
            namespace = "app.kuroaudio.player.shared"
            compileSdk = 35
            defaultConfig {
                minSdk = 26
            }
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
            }
        }
    }
}

tasks.withType<KotlinCompilationTask<*>>().configureEach {
    if (name != "compileCommonMainKotlinMetadata") {
        dependsOn(generateUniffiBindings)
    }
}

// Ensure all Kotlin compile tasks depend on UniFFI bindings generation
tasks.matching {
    it.name.startsWith("compile") && it.name.contains("Kotlin")
}.configureEach {
    dependsOn("generateUniffiBindings")
}

tasks.named("jvmProcessResources") {
    dependsOn(buildRustAudioCoreHost)
}
