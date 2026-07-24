subprojects {
    apply(plugin = "java-library")

    repositories { mavenCentral() }

    extensions.configure<JavaPluginExtension> {
        toolchain { languageVersion = JavaLanguageVersion.of(25) }
        modularity.inferModulePath = true
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        // LWJGL è pubblicato come modulo automatico: `requires org.lwjgl` produce un warning
        // che con -Werror diventerebbe un errore di build. Si escludono le due lint relative,
        // non -Werror, che serve a tenere pulito tutto il resto.
        options.compilerArgs.addAll(
            listOf("-Xlint:all,-requires-automatic,-requires-transitive-automatic", "-Werror")
        )
    }

    dependencies {
        "testImplementation"("org.junit.jupiter:junit-jupiter:5.11.4")
        "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
    }

    tasks.withType<Test>().configureEach { useJUnitPlatform() }
}
