val lwjglNatives = when {
    org.gradle.internal.os.OperatingSystem.current().isMacOsX ->
        if (System.getProperty("os.arch").startsWith("aarch64")) "natives-macos-arm64" else "natives-macos"
    org.gradle.internal.os.OperatingSystem.current().isWindows -> "natives-windows"
    else -> "natives-linux"
}

dependencies {
    api(project(":core"))
    api(platform(libs.lwjgl.bom))
    api(libs.lwjgl.core)
    api(libs.lwjgl.glfw)
    api(libs.lwjgl.opengl)
    api(libs.lwjgl.stb)

    runtimeOnly(variantOf(libs.lwjgl.core)   { classifier(lwjglNatives) })
    runtimeOnly(variantOf(libs.lwjgl.glfw)   { classifier(lwjglNatives) })
    runtimeOnly(variantOf(libs.lwjgl.opengl) { classifier(lwjglNatives) })
    runtimeOnly(variantOf(libs.lwjgl.stb)    { classifier(lwjglNatives) })
}
