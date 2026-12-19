import org.jetbrains.kotlin.buildtools.api.ExperimentalBuildToolsApi
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.ExplicitApiMode
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType
import org.jetbrains.kotlin.gradle.plugin.getKotlinPluginVersion
import org.jetbrains.kotlin.gradle.tasks.KotlinNativeCompile
import java.util.*
import kotlin.KotlinVersion as StdlibKotlinVersion

plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

repositories {
    mavenCentral()
}

// Temporary workaround for the removed watchosArm32 target
@Suppress("EXTENSION_SHADOWED_BY_MEMBER")
fun KotlinMultiplatformExtension.watchosArm32() {
    // Do nothing
}

kotlin {
    jvmToolchain(17)

    // According to https://kotlinlang.org/docs/native-target-support.html

    // Tier 1
    linuxX64()
    macosArm64()
    iosSimulatorArm64()

    // Tier 2
    linuxArm64()
    watchosSimulatorArm64()
    watchosArm32()
    watchosArm64()
    tvosSimulatorArm64()
    tvosArm64()
    iosArm64()

    // Tier 3
    iosX64()
    mingwX64()
    watchosDeviceArm64()

    // Deprecated
    // Starting from 2.5.20, androidNative targets can't be built, see KT-90218.
    // While there is a DSL to configure them, it won't let you build the targets.
    // To prevent build failures in configurations where the project is built with the fresh Kotlin version,
    // let's skip targets' configuration.
    // The check compares only major.minor.patch, so 2.5.20 dev and pre-release builds also skip the targets.
    // TODO: remove the block completely after updating to Kotlin 2.5.20
    val (major, minor, patch) = project.getKotlinPluginVersion().substringBefore('-').split('.').map(String::toInt)
    if (!StdlibKotlinVersion(major, minor, patch).isAtLeast(2, 5, 20)) {
        @Suppress("DEPRECATION", "DEPRECATION_ERROR")
        androidNativeArm32()
        @Suppress("DEPRECATION", "DEPRECATION_ERROR")
        androidNativeArm64()
        @Suppress("DEPRECATION", "DEPRECATION_ERROR")
        androidNativeX86()
        @Suppress("DEPRECATION", "DEPRECATION_ERROR")
        androidNativeX64()
    }

    @Suppress("DEPRECATION", "DEPRECATION_ERROR")
    macosX64()
    @Suppress("DEPRECATION", "DEPRECATION_ERROR")
    tvosX64()
    @Suppress("DEPRECATION", "DEPRECATION_ERROR")
    watchosX64()

    jvm {
        compilerOptions {
            jvmTarget = JvmTarget.JVM_1_8
        }
    }

    js { nodejs() }
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        nodejs()
    }
    @OptIn(ExperimentalWasmDsl::class)
    wasmWasi {
        wasmtime()
    }

    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("jsWasmJsShared") {
                withJs()
                withWasmJs()
                withWasmWasi()
            }
        }
    }

    targets.configureEach {
        compilations.configureEach {
            compileTaskProvider.configure {
                compilerOptions {
                    freeCompilerArgs.add("-Xexpect-actual-classes")
                    optIn.addAll(
                        "kotlinx.benchmark.internal.KotlinxBenchmarkRuntimeInternalApi",
                        "kotlinx.benchmark.KotlinxBenchmarkRuntimeExperimentalApi",
                        "kotlin.RequiresOptIn",
                    )
                }
            }

            // If a compiler version is below 2.2.20, ExperimentalWasmJsInterop may not be resolved.
            if (kotlin.isCompilerVersionAtLeast(2, 2, 20)) {
                if (target.platformType == KotlinPlatformType.wasm) {
                    val interopOptIn = if (target.name == "wasmJs") "kotlin.js.ExperimentalWasmJsInterop" else "kotlin.wasm.ExperimentalWasmInterop"
                    compileTaskProvider.configure {
                        compilerOptions.optIn.add(interopOptIn)
                    }
                }
            }
        }
    }

    sourceSets.configureEach {
        kotlin.srcDirs(listOf("$name/src"))
        resources.srcDirs(listOf("$name/resources"))
    }

    sourceSets {
        commonTest {
            dependencies {
                implementation("org.jetbrains.kotlin:kotlin-test")
            }
        }
        jvmMain {
            dependencies {
                compileOnly(libs.jmh.core)
            }
        }
        jvmTest {
            dependencies {
                implementation(libs.jmh.core)
            }
        }
    }

    explicitApi = ExplicitApiMode.Strict
}

tasks.withType(JavaCompile::class).configureEach {
    options.release.set(8)
}

if (project.findProperty("publication_repository") == "space") {
    // publish to Space repository
    publishing {
        repositories {
            maven {
                name = "space"
                url = uri("https://maven.pkg.jetbrains.space/kotlin/p/kotlinx/dev")
                credentials {
                    username = project.findProperty("space.user") as? String?
                    password = project.findProperty("space.token") as? String?
                }
            }
        }
    }
}

// Workaround for TeamCity build failure:
// Task 'compileTestKotlinLinuxX64' uses this output of task 'signLinuxX64Publication' without declaring an explicit or implicit dependency.
// TODO: Find out and fix the issue
tasks.withType(KotlinNativeCompile::class).matching { it.name.lowercase(Locale.ROOT).contains("test") }.configureEach {
    dependsOn(tasks.withType(Sign::class))
}

tasks.withType(KotlinNativeCompile::class).configureEach {
    compilerOptions.freeCompilerArgs.addAll(
        "-opt-in=kotlin.experimental.ExperimentalNativeApi",
        "-opt-in=kotlin.native.runtime.NativeRuntimeApi",
        "-opt-in=kotlinx.cinterop.ExperimentalForeignApi",
    )
}

// Add Implementation-* attributes to JAR's manifest
// While the manifest and these attributes could be added to any JAR file,
// it does not make a lot of sense for anything but JAR files with actual implementation.
// Those are JAR files without a classifier (where classifier is sources, javadoc, you name it).
// Unfortunately, archiveClassifier is always empty during the configuration phase,
// so the check is postponed until the actual task execution.
tasks.withType<Jar>().configureEach {
    doFirst {
        // Skip all non-main JARs (sources, javadoc, etc)
        if (archiveClassifier.getOrElse("").isNotEmpty()) return@doFirst
        // Skip multiplatform metadata JARs
        if (archiveAppendix.getOrElse("") != "jvm") return@doFirst
        manifest {
            attributes(
                "Implementation-Vendor" to "JetBrains",
                "Implementation-Title" to project.name,
                "Implementation-Version" to project.version,
            )
        }
    }
}

@OptIn(ExperimentalBuildToolsApi::class, ExperimentalKotlinGradlePluginApi::class)
fun KotlinMultiplatformExtension.isCompilerVersionAtLeast(major: Int, minor: Int, patch: Int): Boolean {
    val version = compilerVersion.orNull ?: return false
    val mainVersion = version.split('-')[0]
    val parts = mainVersion.split('.')
    if (parts.size != 3) return false
    val actualMajor = parts[0].toIntOrNull() ?: return false
    val actualMinor = parts[1].toIntOrNull() ?: return false
    val actualPatch = parts[2].toIntOrNull() ?: return false
    return actualMajor > major ||
            (actualMajor == major && actualMinor > minor) ||
            (actualMajor == major && actualMinor == minor && actualPatch >= patch)
}
