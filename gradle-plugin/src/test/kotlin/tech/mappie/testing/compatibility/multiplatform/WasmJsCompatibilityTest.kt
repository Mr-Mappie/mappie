package tech.mappie.testing.compatibility.multiplatform

import org.junit.jupiter.api.Test
import tech.mappie.BuildConfig
import tech.mappie.testing.TestBase

class WasmJsCompatibilityTest : TestBase() {

    @Test
    fun `test implicit mapper with classes from another module with wasmJs`() {
        text("settings.gradle.kts", "\ninclude(\":models\")\n")
        directory.resolve("build.gradle.kts").writeText(
            """
            plugins {
                id("org.jetbrains.kotlin.multiplatform") version "$kotlinVersion"
                id("tech.mappie.plugin") version "${BuildConfig.VERSION}"
            }

            kotlin {
                wasmJs {
                    nodejs()
                }

                sourceSets {
                    commonMain.dependencies {
                        implementation(project(":models"))
                    }
                    commonTest.dependencies {
                        implementation(project(":models"))
                        implementation(kotlin("test"))
                    }
                }
            }
            """.trimIndent()
        )

        directory.resolve("models/src/wasmJsMain/kotlin").mkdirs()
        directory.resolve("src/wasmJsMain/kotlin").mkdirs()
        directory.resolve("src/wasmJsTest/kotlin").mkdirs()

        kotlin("models/build.gradle.kts",
            """
            plugins {
                id("org.jetbrains.kotlin.multiplatform")
            }

            kotlin {
                wasmJs {
                    nodejs()
                }
            }
            """.trimIndent()
        )

        // Classes of another module are read from its klib, where the non-public properties of Any
        // (such as _hashCode on Wasm) are part of each class.
        kotlin("models/src/wasmJsMain/kotlin/Models.kt",
            """
            data class Input(val string: String)
            data class Output(val string: String)
            """.trimIndent()
        )

        kotlin("src/wasmJsMain/kotlin/Mapper.kt",
            """
            import tech.mappie.api.ObjectMappie

            object Mapper : ObjectMappie<Input, Output>()
            """.trimIndent()
        )

        kotlin("src/wasmJsTest/kotlin/MapperTest.kt",
            """
            import kotlin.test.*

            class MapperTest {

                @Test
                fun `map Input to Output`() {
                    assertEquals(Output("value"), Mapper.map(Input("value")))
                }
            }
            """.trimIndent()
        )

        runner.withArguments("wasmJsTest").build()
    }
}
