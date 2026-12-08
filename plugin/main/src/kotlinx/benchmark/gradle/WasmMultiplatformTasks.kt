package kotlinx.benchmark.gradle

import kotlinx.benchmark.gradle.internal.generator.Platform
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.internal.platform.wasm.WasmTarget
import org.jetbrains.kotlin.gradle.targets.js.ir.ExecutableWasm
import org.jetbrains.kotlin.gradle.targets.js.ir.KotlinJsIrCompilation
import org.jetbrains.kotlin.gradle.targets.wasm.dsl.KotlinWasmtimeDsl

@OptIn(ExperimentalWasmDsl::class)
internal fun Project.processWasmCompilation(target: WasmBenchmarkTarget) {
    project.logger.info("Configuring benchmarks for '${target.name}' using Kotlin/Wasm")
    val compilation = target.compilation

    createWasmBenchmarkGenerateSourceTask(target, compilation)

    val benchmarkCompilation = createWasmBenchmarkCompileTask(target)
    benchmarkCompilation.binaries.configureEach { binary ->
        target.extension.configurations.forEach { config ->
            when (compilation.wasmTarget) {
                WasmTarget.WASI -> {
                    if (compilation.target.subTargets.matching { it is KotlinWasmtimeDsl }.isEmpty()) {
                        throw GradleException(
                            WASM_WASI_ENVIRONMENT_SUPPORT
                        )
                    }

                    compilation.target.subTargets
                        .all { subTarget ->
                            if (subTarget !is KotlinWasmtimeDsl) {
                                throw GradleException(
                                    WASM_WASI_ENVIRONMENT_SUPPORT
                                )
                            }

                            val execTask = createWasmtimeBenchmarkExecTask(
                                config,
                                target,
                                binary as ExecutableWasm,
                                subTarget.wasmtimeRunArgs,
                            )

                            if (binary.mode == target.buildType) {
                                makeBenchmarkConfigExecTask(config, target, execTask)
                            }
                        }
                }

                WasmTarget.JS -> {
                    val execTask = createJsEngineBenchmarkExecTask(
                        config,
                        target,
                        binary,
                    )

                    if (binary.mode == target.buildType) {
                        makeBenchmarkConfigExecTask(config, target, execTask)
                    }
                }

                else -> error("Unsupported Wasm target: ${compilation.wasmTarget}")
            }
        }
    }
}

private fun Project.createWasmBenchmarkCompileTask(target: WasmBenchmarkTarget): KotlinJsIrCompilation {
    val compilation = target.compilation
    val benchmarkBuildDir = benchmarkBuildDir(target)
    val benchmarkCompilation =
        compilation.target.compilations.create(target.name + BenchmarksPlugin.BENCHMARK_COMPILATION_SUFFIX) as KotlinJsIrCompilation

    val kotlinTarget = compilation.target

    kotlinTarget.binaries.executable(benchmarkCompilation)

    benchmarkCompilation.apply {
        val sourceSet = kotlinSourceSets.single()

        sourceSet.resources.setSrcDirs(files())
        sourceSet.kotlin.setSrcDirs(files("$benchmarkBuildDir/sources"))

        associateWith(compilation)

        compileTaskProvider.configure {
            it.apply {
                group = BenchmarksPlugin.BENCHMARKS_TASK_GROUP
                description = "Compile Wasm benchmark source files for '${target.name}'"
                dependsOn("${target.name}${BenchmarksPlugin.BENCHMARK_GENERATE_SUFFIX}")
            }
        }
    }
    return benchmarkCompilation
}

private fun Project.createWasmBenchmarkGenerateSourceTask(
    target: WasmBenchmarkTarget,
    compilationOutput: KotlinJsIrCompilation
) {
    val benchmarkBuildDir = benchmarkBuildDir(target)
    task<SourceGeneratorTask>("${target.name}${BenchmarksPlugin.BENCHMARK_GENERATE_SUFFIX}") {
        group = BenchmarksPlugin.BENCHMARKS_TASK_GROUP
        description = "Generate Wasm source files for '${target.name}'"
        title.set(target.name)
        sourceRoots.from(compilationOutput.allKotlinSourceSets.map { it.kotlin })
        inputDependencies.from(compilationOutput.compileDependencyFiles)
        platform.set(Platform.WasmBuiltIn)
        setupOutputDirectories(benchmarkBuildDir)
        projectDir.set(project.projectDir)
        languageVersion.set(kotlinLanguageVersion(target))
        apiVersion.set(kotlinApiVersion(target))
    }
}

private const val WASM_WASI_ENVIRONMENT_SUPPORT =
    "kotlinx-benchmark only supports wasmtime() environment for Kotlin/Wasm Wasi."
