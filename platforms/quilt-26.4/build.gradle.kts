plugins { java }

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
