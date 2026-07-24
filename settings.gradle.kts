plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "heroes-of-bomberworld"

include("core", "render", "audio", "app", "editor", "tools")
