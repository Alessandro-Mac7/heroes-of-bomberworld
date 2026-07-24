dependencies {
    implementation(project(":core"))
    implementation(project(":render"))
    implementation(project(":audio"))
}

plugins { application }

application {
    mainModule = "dev.macri.bomberworld.app"
    mainClass = "dev.macri.bomberworld.app.SpikeMain"
}

// I jar "natives" di LWJGL sono moduli JPMS a sé stanti (es. org.lwjgl.glfw.natives) che
// nessun module-info dichiara con `requires`: senza aggiungerli esplicitamente alla root set,
// JPMS non li risolve nel grafo dei moduli a runtime e i .dylib/.so/.dll al loro interno
// restano irraggiungibili (UnsatisfiedLinkError). Vedi note dello spike.
tasks.named<JavaExec>("run") {
    jvmArgs(
        "--add-modules",
        "org.lwjgl.natives,org.lwjgl.glfw.natives,org.lwjgl.opengl.natives,org.lwjgl.stb.natives",
    )
}

// GLFW su macOS deve girare sul thread principale del processo.
if (System.getProperty("os.name").startsWith("Mac")) {
    tasks.named<JavaExec>("run") {
        jvmArgs("-XstartOnFirstThread")
    }
}
