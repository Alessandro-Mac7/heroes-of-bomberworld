plugins { application }

dependencies {
    implementation(project(":core"))
    implementation(project(":render"))
    implementation(project(":audio"))
}

application {
    mainModule = "dev.macri.bomberworld.app"
    mainClass = "dev.macri.bomberworld.app.SpikeMain"
}

// I jar "natives" di LWJGL sono moduli JPMS a sé stanti (es. org.lwjgl.glfw.natives) che
// nessun module-info dichiara con `requires`: senza aggiungerli esplicitamente alla root set,
// JPMS non li risolve nel grafo dei moduli a runtime e i .dylib/.so/.dll al loro interno
// restano irraggiungibili (UnsatisfiedLinkError). Vedi note dello spike. org.lwjgl.openal.natives
// non è ancora usato da nessun requires (arriva con l'audio in fase 5) ma è già sul module path
// via audio/build.gradle.kts, quindi va nella root set per lo stesso motivo degli altri quattro.
tasks.named<JavaExec>("run") {
    jvmArgs(
        "--add-modules",
        "org.lwjgl.natives,org.lwjgl.glfw.natives,org.lwjgl.opengl.natives,org.lwjgl.stb.natives," +
            "org.lwjgl.openal.natives",
        // Senza questo flag, LWJGL emette "WARNING: Restricted methods will be blocked in a
        // future release unless native access is enabled" per ogni modulo che tocca memoria
        // nativa. org.lwjgl.openal è incluso per simmetria con quanto la fase 5 caricherà.
        "--enable-native-access",
        "org.lwjgl,org.lwjgl.glfw,org.lwjgl.opengl,org.lwjgl.openal,org.lwjgl.stb",
    )
}

// GLFW su macOS deve girare sul thread principale del processo.
if (System.getProperty("os.name").startsWith("Mac")) {
    tasks.named<JavaExec>("run") {
        jvmArgs("-XstartOnFirstThread")
    }
}
