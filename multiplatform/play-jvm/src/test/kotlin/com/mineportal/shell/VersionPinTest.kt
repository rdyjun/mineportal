package com.mineportal.shell

import java.io.File
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VersionPinTest {
    @Test
    fun aMatchingCoordinatePassesAndADriftedOneFails() {
        val coordinate = "org.geysermc.mcprotocollib:protocol"
        assertTrue(pinned("implementation '$coordinate:26.1-SNAPSHOT'", coordinate, "26.1-SNAPSHOT"))
        assertFalse(pinned("implementation '$coordinate:26.2-SNAPSHOT'", coordinate, "26.1-SNAPSHOT"))
        assertTrue(pinned("no protocol here", coordinate, "26.1-SNAPSHOT"))
    }

    @Test
    fun javaBuildsUseTheCatalogVersionsAndTheEngineDoesNotRepeatThem() {
        val versions = versions(File("../gradle/libs.versions.toml").readText())
        val files =
            listOf(
                File("../../desktop-client/build.gradle"),
                File("../../server/build.gradle"),
                File("../../demo-server/build.gradle"),
            )
        val pins =
            listOf(
                "org.geysermc.mcprotocollib:protocol" to versions.getValue("mcprotocollib"),
                "net.raphimc:MinecraftAuth" to versions.getValue("minecraft-auth"),
                "net.kyori:adventure-text-serializer-plain" to versions.getValue("adventure"),
                "com.google.code.gson:gson" to versions.getValue("gson"),
                "org.slf4j:slf4j-simple" to versions.getValue("slf4j"),
                "com.viaversion:viaversion-common" to versions.getValue("viaversion"),
                "com.viaversion:viabackwards-common" to versions.getValue("viaversion"),
                "com.google.guava:guava" to versions.getValue("guava"),
            )
        for (file in files) {
            val text = file.readText()
            for ((coordinate, version) in pins) {
                assertTrue(pinned(text, coordinate, version), "${file.name} $coordinate")
            }
        }
        val engine = File("../engine/build.gradle.kts").readText()
        assertTrue(engine.contains("libs.mc.protocol"))
        assertFalse(engine.contains(versions.getValue("mcprotocollib")))
        val compose = versions.getValue("compose")
        for (path in listOf("../shell/build.gradle.kts", "../androidApp/build.gradle.kts", "../desktopApp/build.gradle.kts")) {
            assertFalse(File(path).readText().contains(compose), path)
        }
    }
}

internal fun versions(toml: String): Map<String, String> {
    val result = linkedMapOf<String, String>()
    var inVersions = false
    for (raw in toml.lines()) {
        val line = raw.trim()
        if (line.startsWith("[")) {
            inVersions = line == "[versions]"
            continue
        }
        if (!inVersions || "=" !in line || line.startsWith("#")) {
            continue
        }
        val name = line.substringBefore("=").trim()
        result[name] = line.substringAfter("\"").substringBefore("\"")
    }
    return result
}

/** True when every use of [coordinate] is exactly that version, or the text never uses it. */
internal fun pinned(
    text: String,
    coordinate: String,
    version: String,
): Boolean {
    var from = 0
    while (true) {
        val at = text.indexOf(coordinate, from)
        if (at < 0) {
            return true
        }
        val rest = text.substring(at + coordinate.length)
        if (!rest.startsWith(":$version")) {
            return false
        }
        val next = rest.getOrNull(1 + version.length)
        if (next != null && (next.isLetterOrDigit() || next == '.' || next == '-' || next == '_')) {
            return false
        }
        from = at + coordinate.length
    }
}
