package kotlinx.benchmark.integration

import kotlin.test.Test

class ProjectIsolationTest : GradleTest() {
    @Test
    fun testIsolation() {
        val runner = project(
            name = "project-isolation",
            // The test uses the most recent versions w/ project isolation support
            // Feel free to bump them in the future
            gradleVersion = GradleTestVersion.v9_3_0,
        )
        runner.runAndSucceed("benchmark")
    }
}
