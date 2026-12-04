package com.mineportal.shell

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ModuleBoundaryTest {
    @Test
    fun aNativeImportInTheSampleIsTheFailureTheRealTreeMustNotHave() {
        val sample =
            """
            package sample
            import com.mineportal.nativeproto.DevicePlay
            """.trimIndent()
        assertTrue(importsEngineOrNative(sample))
        assertFalse(importsEngineOrNative("package com.mineportal.shell\nimport com.mineportal.shell.PlayCopy\n"))
    }

    @Test
    fun shellCommonMainStaysFreeOfTheEngineAndThePhoneProtocol() {
        val root = File("../shell/src/commonMain")
        assertTrue(root.isDirectory)
        val hits =
            root.walkTopDown().filter { it.isFile && it.extension == "kt" }.filter { importsEngineOrNative(it.readText()) }.map { it.name }.toList()
        assertEquals(emptyList<String>(), hits)
    }

    @Test
    fun gradleEdgesPointAtSharedCodeAndNotBackwards() {
        val shell = File("../shell/build.gradle.kts").readText()
        val common = commonMainDependencies(shell)
        assertFalse(common.contains("project(\":engine\")"))
        assertFalse(common.contains("project(\":native\")"))
        assertFalse(common.contains("project(\":play-jvm\")"))
        val leaked =
            """
            commonMain.dependencies {
                implementation(project(":native"))
            }
            commonTest.dependencies {
            }
            """.trimIndent()
        assertTrue(commonMainDependencies(leaked).contains("project(\":native\")"))
        val engine = File("../engine/build.gradle.kts").readText()
        assertFalse(engine.contains("project("))
        if ("iosArm64" in shell) {
            val ios = shell.substringAfter("iosMain.dependencies {").substringBefore("}")
            assertTrue(ios.contains("project(\":native\")"))
        }
        val nativeBuild = File("../native/build.gradle.kts")
        if (nativeBuild.exists()) {
            val native = nativeBuild.readText()
            assertFalse(native.contains("project(\":shell\")"))
            assertFalse(native.contains("project(\":engine\")"))
        }
    }
}

internal fun importsEngineOrNative(source: String): Boolean =
    source.contains("com.mineportal.nativeproto") || source.contains("com.mineportal.play.")

internal fun commonMainDependencies(build: String): String =
    build.substringAfter("commonMain.dependencies {").substringBefore("commonTest")
