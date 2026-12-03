plugins {
    `java-library`
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

dependencies {
    api("org.geysermc.mcprotocollib:protocol:26.1-SNAPSHOT")
    api("net.raphimc:MinecraftAuth:4.1.1")
    api("net.kyori:adventure-text-serializer-plain:4.17.0")
    api("com.google.code.gson:gson:2.11.0")
    api("org.slf4j:slf4j-simple:2.0.16")
    api("com.viaversion:viaversion-common:5.12.2")
    api("com.viaversion:viabackwards-common:5.12.2")
    api("com.google.guava:guava:33.4.8-jre")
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
