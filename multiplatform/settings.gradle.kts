pluginManagement {
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://repo.opencollab.dev/main/")
        maven("https://repo.opencollab.dev/maven-snapshots/")
        maven("https://maven.lenni0451.net/releases")
        maven("https://repo.viaversion.com")
    }
}

rootProject.name = "mineportal-multiplatform"
include(":engine", ":shell", ":play-jvm", ":desktopApp", ":androidApp", ":native")
