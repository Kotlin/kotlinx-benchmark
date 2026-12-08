package kotlinx.benchmark.gradle

import org.gradle.api.Task
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.TaskProvider
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.targets.js.ir.ExecutableWasm
import org.jetbrains.kotlin.gradle.targets.wasm.wasmtime.WasmtimeExec
import java.io.File

@OptIn(ExperimentalWasmDsl::class)
internal fun createWasmtimeBenchmarkExecTask(
    config: BenchmarkConfiguration,
    target: BenchmarkTarget,
    binary: ExecutableWasm,
    runArgs: ListProperty<String>,
): TaskProvider<out Task> {
    val compilationMode = binary.mode.name.lowercase()
        .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    val taskName = "${binary.name}${config.capitalizedName()}${BenchmarksPlugin.BENCHMARK_EXEC_SUFFIX}"

    val preopenArgs: List<String> = File.listRoots()
        .filter { it.canRead() }
        .flatMap { root -> listOf("--dir", "${root.absolutePath}::${root.absolutePath}") }

    return WasmtimeExec.register(binary.compilation, taskName) {
        dependsOn(binary.compilation.runtimeDependencyFiles)
        inputFileProperty.set(binary.mainWasmFile)

        wasmtimeArgs.addAll(runArgs)
        wasmtimeArgs.addAll(preopenArgs)

        val reportFile = setupReporting(target, config)
        args(writeParameters(target.name, reportFile, traceFormat(), config, compilationMode))
    }
}
