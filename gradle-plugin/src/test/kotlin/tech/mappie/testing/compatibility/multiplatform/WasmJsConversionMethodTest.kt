package tech.mappie.testing.compatibility.multiplatform

import org.junit.jupiter.api.Test
import tech.mappie.BuildConfig
import tech.mappie.testing.TestBase

class WasmJsConversionMethodTest : TestBase() {

    private fun project() {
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
                    commonTest.dependencies {
                        implementation(kotlin("test"))
                    }
                }
            }
            """.trimIndent()
        )

        directory.resolve("src/wasmJsMain/kotlin").mkdirs()
        directory.resolve("src/wasmJsTest/kotlin").mkdirs()

        kotlin("src/wasmJsMain/kotlin/Mapper.kt",
            """
            import tech.mappie.api.ObjectMappie

            data class Input(val name: String, val amount: String)
            data class Output(val name: String, val amount: Int)

            object Mapper : ObjectMappie<Input, Output>() {
                fun amount(text: String): Int = text.toInt()
            }
            """.trimIndent()
        )

        kotlin("src/wasmJsTest/kotlin/MapperTest.kt",
            """
            import kotlin.test.*

            class MapperTest {

                @Test
                fun `map Input to Output`() {
                    assertEquals(Output("a", 1), Mapper.map(Input("a", "1")))
                }
            }
            """.trimIndent()
        )
    }

    @Test
    fun `test generated map with a conversion method with wasmJs`() {
        project()
        runner.withArguments("wasmJsTest").build()
    }
}
