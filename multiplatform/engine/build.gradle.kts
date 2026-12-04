plugins {
    `java-library`
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

dependencies {
    api(libs.mc.protocol)
    api(libs.minecraft.auth.lib)
    api(libs.adventure.plain)
    api(libs.gson.lib)
    api(libs.slf4j.simple)
    api(libs.viaversion.common)
    api(libs.viabackwards.common)
    api(libs.guava.lib)
}

sourceSets.named("main") {
    java.setSrcDirs(
        listOf(
            "../../desktop-client/src/main/java",
            "../../shared/src/main/java",
        ),
    )
    java.exclude("com/mineportal/ui/**")
    java.exclude("com/mineportal/Main.java")
    resources.setSrcDirs(listOf("../../desktop-client/src/main/resources"))
}

tasks.named<ProcessResources>("processResources") {
    from("../../server/src/main/resources/lang") {
        into("lang")
    }
}
