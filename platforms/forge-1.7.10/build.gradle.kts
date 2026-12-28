import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile

plugins { java }
group = rootProject.group
version = rootProject.version

// ForgeGradle 1.2 cannot run on this build's Gradle. Map only the compile classpath from Notch
// to the SRG names FML actually loads. Nothing from Minecraft or Forge is redistributed.
val tools = layout.buildDirectory.dir("toolchain").get().asFile
val forge = "1.7.10-10.13.4.1614-1.7.10"
val inputsByName = mapOf(
    "minecraft" to ("https://piston-data.mojang.com/v1/objects/952438ac4e01b4d115c5fc38f891710c4941df29/server.jar"
        to "c70870f00c4024d829e154f7e5f4e885b02dd87991726a3308d81f513972f3fc"),
    "forge" to ("https://maven.minecraftforge.net/net/minecraftforge/forge/$forge/forge-$forge-universal.jar"
        to "00d1ca02192c7efb87da95552ebf247021f1e1d642f86d0a03076314def11529"),
    "mcp" to ("https://maven.minecraftforge.net/de/oceanlabs/mcp/mcp/1.7.10/mcp-1.7.10-srg.zip"
        to "d49df5c445dcf00ada532ab3b0e4283bf4b05ac13f210647658dfd3cec8b34c2"),
    "remapper" to ("https://repo.maven.apache.org/maven2/net/md-5/SpecialSource/1.11.4/SpecialSource-1.11.4-shaded.jar"
        to "e2cab24b1c12400ad73b15972bb21e4273a0dc7081c8b3c136ddfdd824c78518"),
    "launchwrapper" to ("https://libraries.minecraft.net/net/minecraft/launchwrapper/1.12/launchwrapper-1.12.jar"
        to "57f402b626d16cc2705bf2a37add7adbb074f0ca3b3102fa6e23aa303dae682f"),
    "asm" to ("https://repo.maven.apache.org/maven2/org/ow2/asm/asm-all/5.0.3/asm-all-5.0.3.jar"
        to "09d44e6adddaab9fd89ea3164c439f71c755769fa8d3a940352ab3d2003b98ff")
)
val offline = gradle.startParameter.isOffline
val prepareForge by tasks.registering {
    inputs.property("tools", inputsByName.toString())
    outputs.files(inputsByName.keys.map { tools.resolve("$it.jar") }, tools.resolve("joined.srg"))
    doLast {
        tools.mkdirs()
        for ((name, artifact) in inputsByName) {
            val (url, expected) = artifact
            val file = tools.resolve("$name.jar")
            fun verified() = file.isFile && MessageDigest.getInstance("SHA-256")
                .digest(file.readBytes()).joinToString("") { "%02x".format(it) } == expected
            if (!verified()) {
                check(!offline) { "Missing verified $file in offline mode." }
                URI(url).toURL().openConnection().apply {
                    connectTimeout = 20_000
                    readTimeout = 60_000
                }.getInputStream().use { input -> file.outputStream().use { input.copyTo(it) } }
                check(verified()) { "Unexpected SHA-256 for $url" }
            }
        }
        ZipFile(tools.resolve("mcp.jar")).use { zip ->
            zip.getInputStream(zip.getEntry("joined.srg")).use { input ->
                tools.resolve("joined.srg").outputStream().use { input.copyTo(it) }
            }
        }
    }
}

val mapped = listOf("minecraft", "forge").map { artifact ->
    tasks.register<JavaExec>("map" + artifact.replaceFirstChar(Char::uppercase)) {
        dependsOn(prepareForge)
        val input = tools.resolve("$artifact.jar")
        val output = tools.resolve("$artifact-srg.jar")
        val mappings = tools.resolve("joined.srg")
        inputs.files(input, mappings)
        outputs.file(output)
        classpath = files(tools.resolve("remapper.jar"))
        mainClass.set("net.md_5.specialsource.SpecialSource")
        args("-q", "-i", input, "-m", mappings, "-o", output)
    }
}

val payload by configurations.creating { isTransitive = false }
dependencies {
    implementation(project(":legacy-common"))
    payload(project(path = ":legacy-common", configuration = "shadowRuntimeElements"))
    compileOnly(files(mapped, tools.resolve("asm.jar"), tools.resolve("launchwrapper.jar")))
}
java {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
}
tasks.withType<JavaCompile>().configureEach {
    options.release.set(8)
    options.encoding = "UTF-8"
}
val generateVersion = tasks.register("generateVersion") {
    val output = layout.buildDirectory.dir("generated/version")
    val modVersion = project.version.toString()
    inputs.property("version", modVersion)
    outputs.dir(output)
    doLast {
        val source = output.get().file("com/griefprevention/forge/runtime/Version.java").asFile
        source.parentFile.mkdirs()
        source.writeText("package com.griefprevention.forge.runtime; final class Version { static final String MOD = \"$modVersion\"; }")
    }
}
sourceSets.main { java.srcDir(generateVersion) }
tasks.jar {
    archiveBaseName.set("GriefPrevention3D-Forge-1.7.10")
    dependsOn(payload)
    from({ payload.map(::zipTree) }) { exclude("META-INF/MANIFEST.MF") }
    manifest.attributes("FMLCorePlugin" to "com.griefprevention.forge.bootstrap.ProtectionPlugin",
        "FMLCorePluginContainsFMLMod" to "true")
}

val fixture = sourceSets.create("fixture") {
    java.srcDir("src/machineProbe/java")
    compileClasspath += sourceSets.main.get().compileClasspath
}
val probeJar by tasks.registering(Jar::class) {
    from(fixture.output)
    archiveFileName.set("ForgeFixture.jar")
    destinationDirectory.set(layout.buildDirectory.dir("probes"))
}
val java8 = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(8)) }
fun forgeCheck(name: String, summary: String, vararg flags: String, buildCraft: Boolean = false) = tasks.register<Exec>(name) {
    group = "verification"
    description = summary
    dependsOn(tasks.jar, probeJar)
    val eula = providers.gradleProperty("legacyEula").map { rootProject.file(it) }
    doFirst {
        commandLine("python3", "-B", "smoke.py", java8.get().executablePath.asFile,
            tasks.jar.get().archiveFile.get().asFile, probeJar.get().archiveFile.get().asFile,
            eula.orNull ?: throw GradleException("Pass -PlegacyEula=/path/to/accepted/eula.txt"))
        if (offline) args("--offline")
        args(*flags)
        if (buildCraft) {
            val combined = providers.gradleProperty("buildCraftJar").orNull
                ?: throw GradleException("Pass -PbuildCraftJar=/path/to/buildcraft-7.1.27.jar")
            args("--buildcraft", rootProject.file(combined))
        }
    }
}
forgeCheck("checkForgeServer", "Two loopback FML clients, modded machine and world probes on Forge 1614.")
forgeCheck("checkForgeTools", "Shovel drawing, scroll resizing, inspection and trust across restart on Forge 1614.", "--tools")

forgeCheck("checkForgeBuildCraft", "Test BuildCraft 7.1.27 tanks and pipes across 3D claim boundaries.", buildCraft = true)

// A hybrid runs the normal plugin. Package just the tile hooks and the bridge to its live API.
val crucible = sourceSets.create("crucible") {
    compileClasspath += sourceSets.main.get().compileClasspath + sourceSets.main.get().output
}
repositories {
    mavenCentral() // Bukkit's org.sonatype.oss parent POM
    maven("https://hub.spigotmc.org/nexus/content/repositories/snapshots/") {
        content { includeModule("org.bukkit", "bukkit") }
    }
}
dependencies {
    add(crucible.compileOnlyConfigurationName, "org.bukkit:bukkit:${rootProject.property("legacyBukkitVersion")}-R0.1-SNAPSHOT") {
        isTransitive = false
    }
}
tasks.register<Jar>("crucibleJar") {
    archiveBaseName.set("GriefPrevention3D-Crucible-1.7.10")
    from(crucible.output)
    from(sourceSets.main.get().output) {
        include("**/bootstrap/*.class", "**/runtime/MachineHooks*.class", "**/runtime/BlockGuards.class", "**/runtime/Version.class")
    }
    manifest.from(tasks.jar.get().manifest)
}
val hybridProbe = sourceSets.create("hybridProbe") {
    java.srcDir("../bukkit-1.7.10/probe")
    java.srcDir("src/machineProbe/java")
    java.include("CrucibleMachine.java", "**/MachineProbe.java", "**/QueuedProbe.java", "**/RandomProbe.java",
        "**/RailProbe.java", "**/RetainedInventories.java")
    compileClasspath += sourceSets.main.get().compileClasspath
}
tasks.register<Jar>("hybridProbeJar") {
    from(hybridProbe.output)
    archiveFileName.set("CrucibleMachine.jar")
    destinationDirectory.set(layout.buildDirectory.dir("probes"))
}
