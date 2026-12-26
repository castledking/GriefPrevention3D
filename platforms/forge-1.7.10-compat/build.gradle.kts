import java.util.jar.JarFile

plugins { java }

group = rootProject.group
version = rootProject.version

// Share the verified 1614 toolchain. The diagnostic JAR is never part of the protection mods.
val forge = evaluationDependsOn(":forge-1.7.10")
val tools = forge.layout.buildDirectory.dir("toolchain")
dependencies {
    compileOnly(files(forge.tasks.named("mapForge"), forge.tasks.named("mapMinecraft"),
        tools.map { it.file("launchwrapper.jar") }, tools.map { it.file("asm.jar") }))
}
tasks.compileJava {
    options.release.set(8)
    options.compilerArgs.add("-Xlint:-options")
}
tasks.jar {
    archiveBaseName.set("GriefPrevention3D-FML-LoginCompat-1.7.10")
    destinationDirectory.set(layout.buildDirectory.dir("experimental"))
    manifest.attributes("FMLCorePlugin" to "com.griefprevention.login.bootstrap.LoginPlugin")
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

// Disposable JVM timing fixture. Use the same ASM dependency as the host, outside the mod JAR.
val probe by sourceSets.creating
dependencies { add(probe.compileOnlyConfigurationName, files(tools.map { it.file("asm.jar") })) }
tasks.named<JavaCompile>(probe.compileJavaTaskName) {
    dependsOn(forge.tasks.named("mapForge"))
    options.release.set(8)
    options.compilerArgs.add("-Xlint:-options")
}
val activationProbe by tasks.registering(Jar::class) {
    group = "verification"
    from(probe.output)
    archiveFileName.set("activation-probe.jar")
    destinationDirectory.set(layout.buildDirectory.dir("probes"))
    manifest.attributes("Premain-Class" to "ActivationProbe",
        "Class-Path" to "../../../forge-1.7.10/build/toolchain/asm.jar")
}

val verifyLoginCompanion by tasks.registering {
    group = "verification"
    val companion = tasks.jar.flatMap { it.archiveFile }
    val production = listOf("jar", "crucibleJar").map { forge.tasks.named<Jar>(it).flatMap { jar -> jar.archiveFile } }
    inputs.files(companion, production)
    doLast {
        val file = companion.get().asFile
        check(file.length() <= 5_000_000)
        val prefix = "com/griefprevention/login/"
        val expected = setOf("Activation", "DeferredCompletion", "VanillaLogin", "VanillaLogin\$Finish",
            "VanillaLogin\$Completion", "bootstrap/ConnectionTransformer",
            "bootstrap/LoginPlugin", "bootstrap/LoginTransformer")
            .map { "$prefix$it.class" } + "META-INF/MANIFEST.MF"
        JarFile(file).use { jar ->
            check(jar.manifest.mainAttributes.getValue("FMLCorePlugin") ==
                "com.griefprevention.login.bootstrap.LoginPlugin")
            val entries = jar.entries().asSequence().filterNot { it.isDirectory }.map { it.name }.toList()
            check(entries.sorted() == expected.sorted()) { "Unexpected FML companion payload $entries" }
            for (entry in entries.filter { it.endsWith(".class") }) {
                jar.getInputStream(jar.getJarEntry(entry)).use { input ->
                    check(input.readNBytes(8)[7].toInt() == 52) { "Expected Java 8 bytecode for $entry" }
                }
            }
        }
        for (artifact in production) {
            JarFile(artifact.get().asFile).use { jar ->
                check(jar.entries().asSequence().none { it.name.startsWith(prefix) }) {
                    "Experimental FML login handling leaked into ${jar.name}"
                }
            }
        }
    }
}
tasks.check { dependsOn(verifyLoginCompanion, activationProbe) }

// Separate from check because a real server needs the operator's accepted EULA and cached runtime.
val java8 = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(8)) }
tasks.register<Exec>("checkVanillaLogin") {
    group = "verification"
    description = "Test mixed vanilla and FML logins on Forge 1614, then reject vanilla with a custom machine mod."
    val protection = forge.tasks.named<Jar>("jar")
    val fixture = forge.tasks.named<Jar>("probeJar")
    val companion = tasks.jar
    val eula = providers.gradleProperty("legacyEula").map { rootProject.file(it) }
    dependsOn(verifyLoginCompanion, fixture)
    workingDir(forge.projectDir)
    doFirst {
        commandLine("python3", "-B", "smoke.py", java8.get().executablePath.asFile,
            protection.get().archiveFile.get().asFile, fixture.get().archiveFile.get().asFile,
            eula.orNull ?: throw GradleException("Pass -PlegacyEula=/path/to/accepted/eula.txt"),
            "--login-compat", companion.get().archiveFile.get().asFile, "--vanilla-login")
    }
}
