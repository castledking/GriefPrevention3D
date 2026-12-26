import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar

plugins {
    java
    id("com.gradleup.shadow") apply false
}

group = rootProject.group
version = rootProject.version
java.toolchain.languageVersion.set(JavaLanguageVersion.of(25))
tasks.compileJava { options.release.set(21) }

// Keep the exact same Mojang-named Minecraft and compile-only integration classpath as
// Fabric 26.x. Compile only the shared runtime and these events, never Fabric API callbacks.
val fabric = evaluationDependsOn(":fabric-26.1")
val common = rootProject.file("platforms/fabric-common/src/main")
sourceSets.main {
    java.srcDir(common.resolve("java"))
    compileClasspath += fabric.extensions.getByType<SourceSetContainer>()["main"].compileClasspath
}
tasks.processResources {
    inputs.property("version", project.version.toString())
    filesMatching("fabric.mod.json") { expand("version" to project.version) }
    from(common.resolve("resources/griefprevention3d.mixins.json"))
    from(rootProject.tasks.named("processResources")) { include("alias.yml", "messages*.yml") }
    from(fabric.tasks.named("processResources")) { include("META-INF/faststats/griefprevention3d.token") }
}

val bootstrap = project(":fabric-bootstrap").tasks.named<Jar>("jar")
val core = project(":gp3d-core").tasks.named<Jar>("shadowJar")
val metrics = rootProject.configurations.getByName("faststatsRuntime")
tasks.jar {
    archiveBaseName.set("GriefPrevention3D-Quilt-26.4")
    dependsOn(bootstrap, core, metrics)
    from(bootstrap.flatMap { it.archiveFile }.map { zipTree(it) }) {
        exclude("META-INF/MANIFEST.MF", "**/UniversalFabricBootstrap.class", "**/FabricPlatformAdapter.class")
    }
    from(core.flatMap { it.archiveFile }.map { zipTree(it) }) { exclude("META-INF/MANIFEST.MF") }
    from({ metrics.map(::zipTree) }) {
        include("dev/faststats/**", "META-INF/faststats.properties")
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    }
}

val quiltJar = tasks.jar.flatMap { it.archiveFile }
val verifyQuiltJar by tasks.registering(Exec::class) {
    group = "verification"
    dependsOn(tasks.jar)
    commandLine("python3", "verify.py", quiltJar.get().asFile)
}
tasks.check { dependsOn(verifyQuiltJar) }

val serverJava = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) }
val servers = listOf("26.4", "26.4.1").map { minecraft ->
    tasks.register<Exec>("checkQuiltServer" + minecraft.replace(".", "_")) {
        group = "verification"
        description = "Exercise the standalone adapter with two players and a restart on Quilt $minecraft."
        dependsOn(verifyQuiltJar)
        workingDir(rootProject.projectDir)
        val cache = gradle.gradleUserHomeDir.resolve("caches/griefprevention3d/fabric-servers")
        commandLine("python3", "-B", "platforms/legacy-tests/modern/smoke.py", minecraft, quiltJar.get().asFile,
            "--platform", "quilt", "--loader", "0.31.0-beta.9", "--quilt-standalone", "--protection",
            "--java", serverJava.get().executablePath.asFile, "--server-dir", cache.resolve("$minecraft-loader0.20.1"))
    }
}
servers.last().configure { mustRunAfter(servers.first()) }
tasks.register("checkQuiltServers") {
    group = "verification"
    dependsOn(servers)
}

// The first five adapter packages are already isolated in the Fabric split. Relocate
// only the standalone 26.4 implementation, keeping its shared bootstrap package.
val ranged = sourceSets.create("ranged") {
    compileClasspath += sourceSets.main.get().compileClasspath
}
tasks.named<JavaCompile>(ranged.compileJavaTaskName) {
    options.release.set(8)
    options.compilerArgs.add("-Xlint:-options")
}
val relocateQuilt by tasks.registering(ShadowJar::class) {
    archiveClassifier.set("adapter")
    destinationDirectory.set(layout.buildDirectory.dir("intermediates"))
    configurations.set(emptyList())
    from(sourceSets.main.get().output) { include("com/griefprevention/fabric/**/*.class") }
    relocate("com.griefprevention.fabric", "com.griefprevention.quilt") {
        exclude("com.griefprevention.fabric.bootstrap.**")
    }
}
val checkRangedQuilt by tasks.registering(Exec::class) {
    group = "verification"
    description = "Build and check the Quilt-only candidate for the tested modern Quilt releases."
    val fabricJar = rootProject.tasks.named<Jar>("splitFabricJar").flatMap { it.archiveFile }
    val adapter = relocateQuilt.flatMap { it.archiveFile }
    val entry = ranged.output.classesDirs.singleFile.resolve("com/griefprevention/fabric/bootstrap/RangedQuiltBootstrap.class")
    dependsOn(verifyQuiltJar, ":checkSplitJars", relocateQuilt, ranged.classesTaskName)
    inputs.files(fabricJar, adapter, quiltJar, entry, file("ranged.py"), file("../legacy-tests/modern/results.csv"))
    outputs.file(layout.buildDirectory.file("ranged/GriefPrevention3D-Quilt-$version.jar"))
    outputs.file(layout.buildDirectory.file("reports/ranged.json"))
    commandLine("python3", "-B", "ranged.py", fabricJar.get().asFile, adapter.get().asFile, quiltJar.get().asFile,
        entry, version.toString())
}
