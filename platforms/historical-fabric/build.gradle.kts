// Build against the real dedicated servers. Feather is our source namespace. Route the
// compiled mixins through the server's original names to target other intermediaries.
import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import groovy.json.JsonOutput
import java.net.URI
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    java
    id("com.gradleup.shadow") apply false
}

group = rootProject.group
version = rootProject.version

repositories {
    mavenCentral()
    maven("https://maven.fabricmc.net/")
}

val tiny by configurations.creating
val bundled by configurations.creating
dependencies {
    implementation(project(":legacy-common"))
    compileOnly("net.fabricmc:sponge-mixin:0.17.3+mixin.0.8.7") { isTransitive = false }
    tiny("net.fabricmc:tiny-remapper:0.14.1")
    bundled(project(path = ":legacy-common", configuration = "shadowRuntimeElements"))
}

tasks.jar { enabled = false }

val cache = layout.buildDirectory.dir("minecraft").get().asFile
val offline = gradle.startParameter.isOffline

// Pin the exact inputs, including the archived Beta server (not in Mojang's launcher).
fun fetch(name: String, url: String, digest: String, mappings: Boolean = true): TaskProvider<Task> {
    val output = cache.resolve(name + if (mappings) ".tiny" else ".jar")
    return tasks.register("fetch$name") {
        inputs.property("url", url)
        inputs.property("sha256", digest)
        outputs.file(output)
        doLast {
            val file = cache.resolve("$name.jar")
            fun verified() = file.isFile && MessageDigest.getInstance("SHA-256")
                .digest(file.readBytes()).joinToString("") { "%02x".format(it) } == digest
            if (!verified()) {
                check(!offline) { "Missing verified $file in offline mode." }
                URI(url).toURL().openConnection().apply {
                    connectTimeout = 20_000
                    readTimeout = 60_000
                }.getInputStream().use { input -> file.outputStream().use { input.copyTo(it) } }
                check(verified()) { "Unexpected SHA-256 for $url" }
            }
            if (mappings) ZipFile(file).use { archive ->
                val names = archive.getInputStream(archive.getEntry("mappings/mappings.tiny")).bufferedReader().readText()
                // The two player classes moved packages. This alias only affects named compile time.
                output.writeText(names.replace("/entity/mob/player/", "/entity/living/player/"))
            }
        }
    }
}

fun remap(name: String, input: TaskProvider<out Task>, mappings: TaskProvider<Task>,
          from: String, to: String, game: TaskProvider<out Task>? = null): TaskProvider<JavaExec> {
    val target = cache.resolve("$name.jar")
    return tasks.register<JavaExec>("remap$name") {
        classpath = tiny
        mainClass.set("net.fabricmc.tinyremapper.Main")
        maxHeapSize = "768m"
        inputs.files(input, mappings)
        if (game != null) inputs.files(game)
        inputs.property("from", from)
        inputs.property("to", to)
        outputs.file(target)
        doFirst {
            // Tiny Remapper updates an existing archive in place, leaving removed classes behind.
            Files.deleteIfExists(target.toPath())
            args(input.get().outputs.files.singleFile, target, mappings.get().outputs.files.singleFile,
                from, to, "--threads=3")
            if (game != null) args(game.get().outputs.files.singleFile, "--mixin")
        }
    }
}

val ornitheJars = mutableListOf<TaskProvider<Jar>>()
val ornitheAdapters = mutableListOf<TaskProvider<ShadowJar>>()
val fixtures = tasks.register("prepareHistoricalFixtures")
val ornithe = "https://maven.ornithemc.net/releases/net/ornithemc"
for (beta in listOf(true, false)) {
    val game = if (beta) "b1.7.3" else "1.7.10"
    val label = if (beta) "Beta" else "Release"
    val official = if (beta) "serverOfficial" else "official"
    val vanilla = if (beta) fetch("BetaServer",
        "https://vault.omniarchive.uk/archive/java/server-beta/b1.7/b1.7.3.jar",
        "033a127e4a25a60b038f15369c89305a3d53752242a1cff11ae964954e79ba4d", false)
    else fetch("ReleaseServer",
        "https://launcher.mojang.com/v1/objects/952438ac4e01b4d115c5fc38f891710c4941df29/server.jar",
        "c70870f00c4024d829e154f7e5f4e885b02dd87991726a3308d81f513972f3fc", false)
    val calamus = fetch("${label}Calamus",
        "$ornithe/calamus-intermediary-gen2/$game/calamus-intermediary-gen2-$game-v2.jar",
        if (beta) "534b5afd5e53f1cfb9cdd40265eccd18915b959cbb4495271b6243553a9c3dd7"
        else "3af9e13b9a4b328196ab3e1e3fcb14c4270fb7d07c723504b580aa16bf3b40fe")
    val feather = fetch("${label}Feather",
        "$ornithe/feather-gen2/$game+build.2/feather-gen2-$game+build.2-v2.jar",
        if (beta) "5275099ec1be88fd2bee82fc35024c6629bcab2a951ef9c4159346420cf42656"
        else "98b8cbd844f6545493c9f306f3c4d929d6551bc2efdafbcb3ab58274541a9635")
    val intermediary = remap("${label}Intermediary", vanilla, calamus, official, "intermediary")
    val named = remap("${label}Named", intermediary, feather, "intermediary", "named")

    val alternate = if (beta) {
        mapOf(
            // A Gen1 server uses a different intermediary from Gen2, even on the same loader.
            "OrnitheGen1" to fetch("BetaGen1",
                "$ornithe/calamus-intermediary/b1.7.3-server/calamus-intermediary-b1.7.3-server-v2.jar",
                "d62a58a8acfaa6ea3a470e0480351ecc454e8de8fa3e281b9029ddf1517ec174"),
            "Babric" to fetch("Babric",
                "https://maven.glass-launcher.net/babric/babric/intermediary-upstream/$game/intermediary-upstream-$game-v2.jar",
                "c042865157f4c6adb957b7b191b757419542d8cabbf5b1971125cc19d4566d15")
        )
    } else {
        mapOf(
            "OrnitheGen1" to fetch("ReleaseGen1",
                "$ornithe/calamus-intermediary/$game/calamus-intermediary-$game-v2.jar",
                "66ba3d8f110cc4f7b631ef7bd1dfc06676f4ad5eb0458fdb43b92ff56ce4b8d0"),
            "LegacyFabric" to fetch("LegacyFabric",
                "https://maven.legacyfabric.net/net/legacyfabric/intermediary/$game/intermediary-$game-v2.jar",
                "9303359e453392ff6c2e5530009deae5382d339e0abad8fe02e5ce25742d05fb")
        )
    }

    // The verification fixture is a separate test-only mod. Never add it to the production
    // classpath or to build/libs. Remap it using exactly the same route as the shipped mod.
    for (fixture in listOf(false, true)) {
        val variant = if (fixture) "Fixture$label" else label
        val source = sourceSets.create(variant.replaceFirstChar(Char::lowercase)) {
            java.srcDir(if (fixture) "src/fixture/java" else "src/common/java")
            if (fixture && beta) java.srcDir("src/betaClient/java")
            compileClasspath += sourceSets.main.get().compileClasspath + files(named)
        }
        tasks.named<JavaCompile>(source.compileJavaTaskName) {
            options.release.set(8)
            options.compilerArgs.addAll(listOf("-proc:none", "-Xlint:-options"))
            options.encoding = "UTF-8"
        }
        val compiled = tasks.register<Jar>("package$variant") {
            from(source.output)
            destinationDirectory.set(cache)
            archiveFileName.set("${variant}Classes.jar")
        }
        val ornitheMod = remap("${variant}Ornithe", compiled, feather, "named", "intermediary", named)
        val original = remap("${variant}Original", ornitheMod, calamus, "intermediary", official, intermediary)
        val targets = mutableMapOf("Ornithe" to ornitheMod)
        alternate.forEach { (platform, mappings) ->
            val src = if (platform == "Babric") "serverOfficial" else "official"
            targets[platform] = remap("$variant$platform", original, mappings, src, "intermediary", vanilla)
        }
        targets.forEach { (platform, adapter) ->
            val artifact = tasks.register<Jar>("jar$platform$variant") {
                dependsOn(adapter)
                from({ zipTree(adapter.get().outputs.files.singleFile) })
                if (fixture) {
                    archiveFileName.set("fixture-$platform-$game.jar")
                    destinationDirectory.set(layout.buildDirectory.dir("fixtures"))
                    val probe = if (beta) ", \"StationProbeMixin\", \"StationRegistryMixin\", \"ScheduledTicksAccess\""
                        else ", \"BlockRegistryMixin\", \"ActivationMixin\", \"NetworkTickMixin\""
                    inputs.property("probe", probe)
                    from("src/fixture/resources") { expand("probe" to probe) }
                } else {
                    dependsOn(bundled)
                    archiveFileName.set("GriefPrevention3D-$platform-$game.jar")
                    from({ zipTree(bundled.singleFile) })
                    val station = if (platform == "Babric") ", \"StationChunkMixin\", \"StationStorageMixin\"" else ""
                    if (platform != "Babric") exclude("**/StationChunkMixin.class", "**/StationStorageMixin.class")
                    // The dedicated Legacy Fabric servers from 1.7.6 share these mapped hooks.
                    // Earlier releases use a different signature for operator changes.
                    val minecraft = when {
                        beta -> "1.0.0-beta.7.3"
                        platform == "LegacyFabric" -> listOf("1.7.6", "1.7.7", "1.7.8", "1.7.9", game)
                        else -> game
                    }
                    val values = mapOf("version" to project.version, "platform" to platform,
                        "minecraft" to JsonOutput.toJson(minecraft),
                        "extraMixin" to if (beta) ", \"ExplosionFireMixin\"$station"
                            else ", \"BrewingStandStorageMixin\", \"HopperStorageMixin\", \"MinecartStorageMixin\"" +
                                ", \"BlockUpdateAccessor\", \"HopperMixin\", \"HopperCartMixin\", \"FireballMixin\", \"FireballIgnitionMixin\"" +
                                ", \"PotionMixin\", \"RemoteChannelMixin\", \"ConnectionMixin\", \"CommandSuggestionsMixin\"")
                    inputs.properties(values)
                    from("src/common/resources") { expand(values) }
                }
            }
            if (!fixture && platform.startsWith("Ornithe")) {
                val key = label.lowercase() + if (platform == "OrnitheGen1") "1" else "2"
                ornitheJars += artifact
                ornitheAdapters += tasks.register<ShadowJar>("relocate$platform$variant") {
                    destinationDirectory.set(layout.buildDirectory.dir("ornithe"))
                    archiveFileName.set("$key.jar")
                    configurations.set(emptyList())
                    from(artifact.flatMap { it.archiveFile }.map { zipTree(it) }) {
                        include("com/griefprevention/historical/**/*.class")
                    }
                    relocate("com.griefprevention.historical", "com.griefprevention.ornithe.$key")
                }
            }
            if (fixture) fixtures.configure { dependsOn(artifact) }
            else tasks.assemble { dependsOn(artifact) }
        }
    }
}

// Also compile a standalone client so the baseline test uses only vanilla protocol 14 codecs.
val betaClient = sourceSets.create("betaClient") {
    compileClasspath += files(tasks.named("remapBetaNamed"))
}
tasks.named<JavaCompile>(betaClient.compileJavaTaskName) {
    options.release.set(8)
    options.encoding = "UTF-8"
    options.compilerArgs.add("-Xlint:-options")
}
val eula = providers.gradleProperty("legacyEula").map { rootProject.file(it) }
val smokeJava = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(8)) }
tasks.register<Exec>("checkHistoricalServers") {
    group = "verification"
    description = "Runs the historical loader matrix with loopback protocol 14 and 5 clients."
    dependsOn(tasks.assemble, betaClient.classesTaskName, fixtures)
    doFirst {
        val accepted = eula.orNull ?: error("Pass -PlegacyEula=/path/to/accepted/eula.txt for 1.7.10")
        commandLine("python3", "-B", "matrix.py", smokeJava.get().executablePath.asFile, "--eula", accepted)
        if (offline) args("--offline")
    }
}

// Keep the individual server remaps intact. Only the ranged mod needs a Mixin gate.
val ranged = sourceSets.create("ranged") {
    compileClasspath += sourceSets.main.get().compileClasspath
}
dependencies {
    add(ranged.compileOnlyConfigurationName, "org.ow2.asm:asm-tree:9.8")
    testImplementation("org.junit.jupiter:junit-jupiter:5.12.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.12.1")
}
sourceSets.test {
    compileClasspath += ranged.compileClasspath
    runtimeClasspath += ranged.compileClasspath
}
tasks.test {
    useJUnitPlatform()
    // The tests load only the selector in a fresh class loader for each simulated server.
    inputs.files(ranged.output)
    systemProperty("ornitheGate", ranged.output.classesDirs.singleFile)
}
tasks.named<JavaCompile>(ranged.compileJavaTaskName) {
    options.release.set(8)
    options.compilerArgs.add("-Xlint:-options")
}
val checkHistoricalTargets by tasks.registering(Exec::class) {
    group = "verification"
    description = "Check historical server profiles and mapping pins without network access."
    commandLine("python3", "-B", "-m", "unittest", "test_historical_targets")
}
val checkRangedOrnithe by tasks.registering(Exec::class) {
    group = "verification"
    description = "Build and verify the server-only Ornithe JAR for both mapping generations."
    val gate = ranged.output.classesDirs.singleFile.resolve("com/griefprevention/ornithe/AdapterGate.class")
    dependsOn(tasks.test, checkHistoricalTargets)
    inputs.files(ornitheJars, ornitheAdapters, gate, file("ranged.py"), file("server_libraries.py"),
        file("../legacy-tests/artifacts.py"))
    inputs.property("version", project.version.toString())
    outputs.file(layout.buildDirectory.file("libs/GriefPrevention3D-Ornithe-$version.jar"))
    outputs.file(layout.buildDirectory.file("reports/ranged.json"))
    commandLine("python3", "-B", "ranged.py", gate, project.version.toString())
}
