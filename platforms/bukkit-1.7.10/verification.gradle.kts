// Optional. Never resolve a historical server jar during a normal build or ship it in GP3D.
val bukkit1710 = providers.gradleProperty("bukkit1710Jar").map { file(it) }
val pluginJar = tasks.named<Jar>("jar").flatMap { it.archiveFile }
val probeRoot = file("platforms/bukkit-1.7.10")
val compileBukkit1710Probe = tasks.register<JavaCompile>("compileBukkit1710Probe") {
    source(probeRoot.resolve("probe/LegacyProtectionProbe.java"))
    source(probeRoot.resolve("probe/LegacyLightningProbe.java"))
    source(probeRoot.resolve("probe/LegacyIgnitionProbe.java"))
    source(probeRoot.resolve("probe/LegacyLavaProbe.java"))
    source(probeRoot.resolve("probe/LegacyVerticalProbe.java"))
    classpath = files(pluginJar, bukkit1710)
    options.release.set(8)
    options.encoding = "UTF-8"
    destinationDirectory.set(layout.buildDirectory.dir("bukkit1710/probe-classes"))
}

val probeJar = tasks.register<Jar>("bukkit1710ProbeJar") {
    from(compileBukkit1710Probe.flatMap { it.destinationDirectory })
    from(probeRoot.resolve("probe/plugin.yml"))
    archiveFileName.set("LegacyProtectionProbe.jar")
    destinationDirectory.set(layout.buildDirectory.dir("bukkit1710"))
}

val java8 = project.extensions.getByType<JavaToolchainService>().launcherFor {
    languageVersion.set(JavaLanguageVersion.of(8))
}

tasks.register<JavaExec>("checkBukkit1710") {
    group = "verification"
    description = "Link the Bukkit jar against an isolated 1.7.10 API or server (-Pbukkit1710Jar=...)."
    dependsOn(compileBukkit1710Probe)
    javaLauncher.set(java8)
    classpath = files(pluginJar, bukkit1710)
    mainClass.set("com.griefprevention.compat.legacy.LegacyClassLoadingCheck")
    args(tasks.named<JavaExec>("checkLegacyClassLoading").get().args.orEmpty())
    args("me.ryanhamshire.GriefPrevention.compat.CompatUtil",
         "me.ryanhamshire.GriefPrevention.LegacyLightningHandler",
         "me.ryanhamshire.GriefPrevention.PlayerEventHandler#listeners-1.7")
}

tasks.register<Exec>("testBukkit1710Server") {
    group = "verification"
    description = "Run two protocol-5 clients and protection probes on a local 1.7.10 server."
    dependsOn("checkBukkit1710", probeJar)
    val eula = providers.gradleProperty("bukkit1710Eula").orElse(providers.gradleProperty("legacyEula"))
    val server = providers.gradleProperty("bukkit1710Server").map { file(it) }.orElse(bukkit1710)
    val libraries = providers.gradleProperty("bukkit1710Libraries")
    val thermos = providers.gradleProperty("bukkit1710Thermos").orNull == "true"
    val candidate = if (thermos) {
        dependsOn(":thermos:jar")
        project(":thermos").layout.buildDirectory.file("libs/GriefPrevention3D-Thermos-1.7.10-${project.version}.jar")
    } else pluginJar
    val testJar = providers.gradleProperty("bukkit1710Plugin").map { file(it) }.orElse(candidate.map { it.asFile })
    val machine = providers.gradleProperty("bukkit1710Machine").orNull == "true"
    val bridge = providers.gradleProperty("bukkit1710Bridge").orNull == "true"
    if (machine || bridge) dependsOn(":forge-1.7.10:hybridProbeJar")
    if (bridge) dependsOn(":forge-1.7.10:crucibleJar")
    doFirst {
        commandLine("python3", probeRoot.resolve("smoke.py"), java8.get().executablePath,
            server.get(), testJar.get(), probeJar.get().archiveFile.get().asFile,
            eula.orNull ?: throw GradleException("Supply -Pbukkit1710Eula=/path/to/your/accepted/eula.txt"))
        libraries.orNull?.let { args(it) }
        if (machine || bridge) {
            check(libraries.isPresent) { "The machine test requires -Pbukkit1710Libraries" }
            val forge = project(":forge-1.7.10").layout.buildDirectory
            args(forge.file("probes/CrucibleMachine.jar").get().asFile)
            if (bridge) args(forge.file("libs/GriefPrevention3D-Crucible-1.7.10-${project.version}.jar").get().asFile)
        }
    }
}
