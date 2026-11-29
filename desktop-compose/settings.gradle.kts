pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
        google()
    }
    // Toolchain JDK 21 complète (javac) téléchargée par le resolver Foojay
    // (la JVM du sandbox est un JRE sans compilateur).
    resolutionStrategy {
        eachPlugin {
            if (requested.id.id == "org.gradle.toolchains.foojay-resolver-convention") {
                useModule("org.gradle.toolchains:foojay-resolver:1.0.0")
            }
        }
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
    }
}

rootProject.name = "zagent-desktop"
