// Assembles the universal jar - the Bukkit plugin plus every Fabric adapter - and proves it works
// on every Minecraft release it claims. Applied from the root build script.
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import org.gradle.api.tasks.bundling.AbstractArchiveTask
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.jvm.toolchain.JavaToolchainService
import java.io.DataInputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipFile

evaluationDependsOn(":fabric-bootstrap")
evaluationDependsOn(":fabric-1.21.11")
evaluationDependsOn(":fabric-26.1")
evaluationDependsOn(":fabric-linkage-check")
evaluationDependsOn(":neoforge-bootstrap")
evaluationDependsOn(":neoforge-1.21.11")
evaluationDependsOn(":neoforge-1.21.10")
evaluationDependsOn(":neoforge-26.1")
evaluationDependsOn(":legacy-adapters")

val toolchains = the<JavaToolchainService>()
val rootSourceSets = the<SourceSetContainer>()
val projectVersion = project.version.toString()
val fabricLoaderVersion = providers.gradleProperty("fabricLoaderVersion").get()
val fabricInstallerVersion = "1.1.2"
// Historical one-file upload limit. The 20.x distributions have a separate 5,000,000-byte
// limit per file, checked against the exact split artifacts in platforms/legacy-tests/split.py.
val universalJarSizeLimit = 5_639_043L

/** What the build task [name] of [path] writes, which is one jar. Depends on that task. */
fun adapterJar(path: String, name: String): Provider<File> =
    project(path).tasks.named(name).map { it.outputs.files.singleFile }

// Adapters bundled in the universal jar, newest first; the bootstrap starts the first whose range
// includes the running release. The 1.21.11 adapter keeps the source package so its public
// callbacks stay where 1.21.11 mods already find them; every other adapter is under its tag. The
// ones for releases before 1.21.2 are woven from the same sources, see platforms/legacy-adapters.
class UniversalAdapter(
    val tag: String,
    val minecraftRange: String,
    val rootPackage: String,
    val mixinConfig: String,
    val javaMajor: Int,
    val jar: Provider<File>
) {
    val entrypoint get() = "$rootPackage.GriefPreventionFabric"
    val mixinPackage get() = "$rootPackage.mixin"
    val rootPath get() = rootPackage.replace('.', '/') + "/"
    /** Fabric runs obfuscated releases, which are all before 26.1, under intermediary names. */
    val intermediary get() = tag.startsWith("mc1_")
}

fun legacyAdapter(tag: String, range: String) = UniversalAdapter(
    tag,
    providers.gradleProperty(range).get(),
    "com.griefprevention.fabric.$tag",
    "griefprevention3d-$tag.mixins.json",
    8,
    adapterJar(":legacy-adapters", "weaveFabric_$tag")
)

val adapters = listOf(
    UniversalAdapter(
        "mc26_1",
        providers.gradleProperty("fabricMinecraft26Range").get(),
        "com.griefprevention.fabric.mc26_1",
        "griefprevention3d-mc26_1.mixins.json",
        21,
        adapterJar(":fabric-26.1", "universalAdapterJar")
    ),
    UniversalAdapter(
        "mc1_21_11",
        providers.gradleProperty("fabricMinecraftRange").get(),
        "com.griefprevention.fabric",
        "griefprevention3d.mixins.json",
        21,
        adapterJar(":fabric-1.21.11", "remapJar")
    ),
    legacyAdapter("mc1_18_2", "fabricMinecraft118Range"),
    legacyAdapter("mc1_16", "fabricMinecraft116Range"),
    legacyAdapter("mc1_14", "fabricMinecraft114Range")
)

class UniversalNeoForgeAdapter(
    val tag: String,
    val minecraftRange: String,
    val neoforgeRange: String,
    val rootPackage: String,
    val mixinConfig: String,
    val javaMajor: Int,
    val jar: Provider<File>
) {
    val entrypoint get() = "$rootPackage.GriefPreventionNeoForge"
    val mixinPackage get() = "$rootPackage.mixin"
    val rootPath get() = rootPackage.replace('.', '/') + "/"
}

val neoforgeAdapters = listOf(
    UniversalNeoForgeAdapter(
        "mc26_1",
        providers.gradleProperty("neoforgeMinecraft26Range").get(),
        providers.gradleProperty("neoforgeLoader26Range").get(),
        "com.griefprevention.neoforge.mc26_1",
        "griefprevention3d-neoforge-mc26_1.mixins.json",
        21,
        adapterJar(":neoforge-26.1", "universalAdapterJar")
    ),
    UniversalNeoForgeAdapter(
        "mc1_21_11",
        providers.gradleProperty("neoforgeMinecraftRange").get(),
        providers.gradleProperty("neoforgeLoaderRange").get(),
        "com.griefprevention.neoforge.mc1_21_11",
        "griefprevention3d-neoforge-mc1_21_11.mixins.json",
        21,
        adapterJar(":neoforge-1.21.11", "universalAdapterJar")
    ),
    // The 1.21.11 adapter remapped to 1.21.10's Mojang names; see platforms/neoforge-1.21.10.
    UniversalNeoForgeAdapter(
        "mc1_21_10",
        providers.gradleProperty("neoforgeLegacyMinecraftRange").get(),
        providers.gradleProperty("neoforgeLegacyLoaderRange").get(),
        "com.griefprevention.neoforge.mc1_21_10",
        "griefprevention3d-neoforge-mc1_21_10.mixins.json",
        21,
        adapterJar(":neoforge-1.21.10", "universalAdapterJar")
    ),
    // Woven from the same sources, see platforms/legacy-adapters. Java 17 is what 1.20.2 needs.
    UniversalNeoForgeAdapter(
        "mc1_21_1",
        providers.gradleProperty("neoforgeMinecraft120Range").get(),
        providers.gradleProperty("neoforgeLoader120Range").get(),
        "com.griefprevention.neoforge.mc1_21_1",
        "griefprevention3d-neoforge-mc1_21_1.mixins.json",
        17,
        adapterJar(":legacy-adapters", "nameNeoForge_mc1_21_1")
    )
)

// Every release the jar is proven on: booted in a real Fabric server, and linkage-checked so that
// code paths the boot never reaches still resolve. Each entry names the newest Fabric API for it.
// 1.21.2 through 1.21.10 reach the calls 1.21.11 changed through FabricVersionCompat's intermediary
// lookups, which the boot verifies; its Modern half, never loaded there, is left out of their check.
class FabricTarget(
    val minecraft: String,
    val fabricApi: String,
    val java: Int,
    val adapter: String,
    val before1_21_11: Boolean = false,
    // 26.4's Fabric API needs loader >= 0.20.0; older releases keep the pinned global loader.
    val loaderVersion: String = fabricLoaderVersion,
    val fabricApiModule: String = "net.fabricmc.fabric-api:fabric-api"
) {
    val taskSuffix get() = minecraft.replace('.', '_')
    /** Built by platforms/legacy-adapters. */
    val legacy get() = adapter in setOf("mc1_14", "mc1_16", "mc1_18_2")
}

val fabricTargets = listOf(
    // Fabric API was split into modules in 1.14.1, and is one jar with another name for 1.14.
    FabricTarget("1.14", "0.2.7+build.127", 8, "mc1_14", fabricApiModule = "net.fabricmc:fabric"),
    FabricTarget("1.14.1", "0.3.0-pre+build.157", 8, "mc1_14"),
    // Fabric's Maven has a loot table module for 1.14.3 in this one, which does not start on 1.14.2.
    FabricTarget("1.14.2", "0.3.0+build.185", 8, "mc1_14", fabricApiModule = "maven.modrinth:fabric-api"),
    FabricTarget("1.14.3", "0.3.0+build.198", 8, "mc1_14"),
    FabricTarget("1.14.4", "0.28.5+1.14", 8, "mc1_14"),
    FabricTarget("1.15", "0.28.5+1.15", 8, "mc1_14"),
    FabricTarget("1.15.1", "0.28.5+1.15", 8, "mc1_14"),
    FabricTarget("1.15.2", "0.28.5+1.15", 8, "mc1_14"),
    FabricTarget("1.16", "0.13.1+build.370-1.16", 8, "mc1_16"),
    FabricTarget("1.16.1", "0.18.0+build.387-1.16.1", 8, "mc1_16"),
    FabricTarget("1.16.2", "0.42.0+1.16", 8, "mc1_16"),
    FabricTarget("1.16.3", "0.42.0+1.16", 8, "mc1_16"),
    FabricTarget("1.16.4", "0.42.0+1.16", 8, "mc1_16"),
    FabricTarget("1.16.5", "0.42.0+1.16", 8, "mc1_16"),
    FabricTarget("1.17", "0.36.0+1.17", 17, "mc1_16"),
    FabricTarget("1.17.1", "0.46.1+1.17", 17, "mc1_16"),
    FabricTarget("1.18", "0.44.0+1.18", 17, "mc1_16"),
    FabricTarget("1.18.1", "0.46.6+1.18", 17, "mc1_16"),
    FabricTarget("1.18.2", "0.77.0+1.18.2", 17, "mc1_18_2"),
    FabricTarget("1.19", "0.58.0+1.19", 17, "mc1_18_2"),
    FabricTarget("1.19.1", "0.58.5+1.19.1", 17, "mc1_18_2"),
    FabricTarget("1.19.2", "0.77.0+1.19.2", 17, "mc1_18_2"),
    FabricTarget("1.19.3", "0.76.1+1.19.3", 17, "mc1_18_2"),
    FabricTarget("1.19.4", "0.87.2+1.19.4", 17, "mc1_18_2"),
    FabricTarget("1.20", "0.83.0+1.20", 17, "mc1_18_2"),
    FabricTarget("1.20.1", "0.92.13+1.20.1", 17, "mc1_18_2"),
    FabricTarget("1.20.2", "0.91.6+1.20.2", 17, "mc1_18_2"),
    FabricTarget("1.20.3", "0.91.1+1.20.3", 17, "mc1_18_2"),
    FabricTarget("1.20.4", "0.97.3+1.20.4", 17, "mc1_18_2"),
    FabricTarget("1.20.5", "0.97.8+1.20.5", 21, "mc1_18_2"),
    FabricTarget("1.20.6", "0.100.8+1.20.6", 21, "mc1_18_2"),
    FabricTarget("1.21", "0.102.0+1.21", 21, "mc1_18_2"),
    FabricTarget("1.21.1", "0.116.19+1.21.1", 21, "mc1_18_2"),
    FabricTarget("1.21.2", "0.106.1+1.21.2", 21, "mc1_21_11", before1_21_11 = true),
    FabricTarget("1.21.3", "0.114.1+1.21.3", 21, "mc1_21_11", before1_21_11 = true),
    FabricTarget("1.21.4", "0.119.4+1.21.4", 21, "mc1_21_11", before1_21_11 = true),
    FabricTarget("1.21.5", "0.128.2+1.21.5", 21, "mc1_21_11", before1_21_11 = true),
    FabricTarget("1.21.6", "0.128.2+1.21.6", 21, "mc1_21_11", before1_21_11 = true),
    FabricTarget("1.21.7", "0.129.0+1.21.7", 21, "mc1_21_11", before1_21_11 = true),
    FabricTarget("1.21.8", "0.136.1+1.21.8", 21, "mc1_21_11", before1_21_11 = true),
    FabricTarget("1.21.9", "0.134.1+1.21.9", 21, "mc1_21_11", before1_21_11 = true),
    FabricTarget("1.21.10", "0.138.4+1.21.10", 21, "mc1_21_11", before1_21_11 = true),
    FabricTarget("1.21.11", "0.141.6+1.21.11", 21, "mc1_21_11"),
    FabricTarget("26.1", "0.145.1+26.1", 25, "mc26_1"),
    FabricTarget("26.1.1", "0.145.4+26.1.1", 25, "mc26_1"),
    FabricTarget("26.1.2", "0.155.3+26.1.2", 25, "mc26_1"),
    FabricTarget("26.2", "0.161.0+26.2", 25, "mc26_1"),
    FabricTarget("26.3", "0.161.0+26.3", 25, "mc26_1"),
    FabricTarget("26.4", "0.169.3+26.4", 25, "mc26_1", loaderVersion = "0.20.1"),
    FabricTarget("26.4.1", "0.170.1+26.4.1", 25, "mc26_1", loaderVersion = "0.20.1")
)

fun adapterFor(tag: String) = adapters.single { it.tag == tag }

// Packages the adapter's classes occupy in the universal jar, excluding any nested adapter.
fun adapterPackages(adapter: UniversalAdapter): Pair<String, List<String>> {
    val nested = adapters.filter { it !== adapter && it.rootPath.startsWith(adapter.rootPath) }
        .map { it.rootPath } + "com/griefprevention/fabric/bootstrap/"
    return adapter.rootPath to nested
}

// The root jar task keeps the GriefPrevention3D.jar name and stays Bukkit-only. The universal jar
// is named apart from it, so the release build can name the artifact it ships without a
// filesystem search that could pick either one.
val bukkitJar = tasks.named<Jar>("jar")
val bootstrapJar = project(":fabric-bootstrap").tasks.named<Jar>("jar")
val neoforgeBootstrapJar = project(":neoforge-bootstrap").tasks.named<Jar>("jar")
val adapterJars = adapters.map { it.jar } + neoforgeAdapters.map { it.jar }
val fabricModTemplate = rootProject.file("platforms/fabric-common/src/main/resources/fabric.mod.json")
val neoforgeModTemplate = rootProject.file("platforms/neoforge-loader/src/main/resources/META-INF/neoforge.mods.toml")

val generateUniversalFabricMetadata = tasks.register("generateUniversalFabricMetadata") {
    group = "build"
    description = "Writes the universal jar's fabric.mod.json and adapter index."
    val output = layout.buildDirectory.dir("generated/universal-fabric")
    inputs.file(fabricModTemplate)
    inputs.property("version", projectVersion)
    inputs.property("adapters", adapters.map { "${it.tag}|${it.minecraftRange}|${it.rootPackage}|${it.mixinConfig}" })
    outputs.dir(output)

    doLast {
        val minimumJava = adapters.minOf { it.javaMajor }
        val template = fabricModTemplate.readText()
            .replace("\${version}", projectVersion)
            .replace("\${minecraftRange}", "")
            .replace("\${javaVersion}", minimumJava.toString())
        @Suppress("UNCHECKED_CAST")
        val metadata = JsonSlurper().parseText(template) as MutableMap<String, Any?>
        metadata["mixins"] = adapters.map { it.mixinConfig }
        @Suppress("UNCHECKED_CAST")
        val depends = metadata["depends"] as MutableMap<String, Any?>
        // A list means any one range must match.
        depends["minecraft"] = adapters.map { it.minecraftRange }

        val directory = output.get().asFile
        directory.resolve("fabric.mod.json").writeText(JsonOutput.prettyPrint(JsonOutput.toJson(metadata)) + "\n")

        val index = directory.resolve("META-INF/griefprevention3d/fabric-adapters.properties")
        index.parentFile.mkdirs()
        index.writeText(buildString {
            appendLine("# Generated by the build: adapters in this universal jar, newest first.")
            appendLine("adapters=" + adapters.joinToString(",") { it.tag })
            for (adapter in adapters) {
                appendLine("adapter.${adapter.tag}.minecraft=${adapter.minecraftRange}")
                appendLine("adapter.${adapter.tag}.entrypoint=${adapter.entrypoint}")
                appendLine("adapter.${adapter.tag}.mixins=${adapter.mixinPackage}")
            }
        })
    }
}

val generateUniversalNeoForgeMetadata = tasks.register("generateUniversalNeoForgeMetadata") {
    group = "build"
    description = "Writes the universal jar's META-INF/neoforge.mods.toml and NeoForge adapter index."
    val output = layout.buildDirectory.dir("generated/universal-neoforge")
    inputs.file(neoforgeModTemplate)
    inputs.property("version", projectVersion)
    inputs.property(
        "adapters",
        neoforgeAdapters.map { "${it.tag}|${it.minecraftRange}|${it.neoforgeRange}|${it.rootPackage}|${it.mixinConfig}" }
    )
    outputs.dir(output)

    doLast {
        val combinedMinecraftRange = neoforgeAdapters.reversed().joinToString(",") { it.minecraftRange }
        val combinedNeoforgeRange = neoforgeAdapters.reversed().joinToString(",") { it.neoforgeRange }
        val mixinsBlock = neoforgeAdapters.joinToString("\n\n") { "[[mixins]]\nconfig=\"${it.mixinConfig}\"" }

        val rendered = neoforgeModTemplate.readText()
            .replace("\${version}", projectVersion)
            .replace("\${minecraftRange}", combinedMinecraftRange)
            .replace("\${neoforgeRange}", combinedNeoforgeRange)
            .replace("\${mixinsBlock}", mixinsBlock)

        val directory = output.get().asFile
        val modsToml = directory.resolve("META-INF/neoforge.mods.toml")
        modsToml.parentFile.mkdirs()
        modsToml.writeText(rendered)

        // Before 1.20.5 NeoForge read a file by another name, in which "type" was "mandatory". Only
        // the oldest adapter serves those releases, so its mixins are all they need to know about.
        val oldest = neoforgeAdapters.last()
        directory.resolve("META-INF/mods.toml").writeText(
            neoforgeModTemplate.readText()
                .replace("\${version}", projectVersion)
                .replace("\${minecraftRange}", "[1.20.2,1.20.5)")
                .replace("\${neoforgeRange}", "[20.2,20.5)")
                .replace("\${mixinsBlock}", "[[mixins]]\nconfig=\"${oldest.mixinConfig}\"")
                .replace("loaderVersion=\"[3,)\"", "loaderVersion=\"[1,)\"")
                .replace("type=\"required\"", "mandatory=true")
        )

        val index = directory.resolve("META-INF/griefprevention3d/neoforge-adapters.properties")
        index.parentFile.mkdirs()
        index.writeText(buildString {
            appendLine("# Generated by the build: NeoForge adapters in this universal jar, newest first.")
            appendLine("adapters=" + neoforgeAdapters.joinToString(",") { it.tag })
            for (adapter in neoforgeAdapters) {
                appendLine("adapter.${adapter.tag}.minecraft=${adapter.minecraftRange}")
                appendLine("adapter.${adapter.tag}.entrypoint=${adapter.entrypoint}")
                appendLine("adapter.${adapter.tag}.mixins=${adapter.mixinPackage}")
            }
        })
    }
}

val universalJar = tasks.register<Jar>("universalJar") {
    group = "build"
    description = "Assembles the combined reference jar for the Bukkit, Fabric and NeoForge checks."
    dependsOn(
        bukkitJar,
        bootstrapJar,
        neoforgeBootstrapJar,
        generateUniversalFabricMetadata,
        generateUniversalNeoForgeMetadata
    )

    archiveBaseName.set("${project.name}-Universal")
    archiveVersion.set(projectVersion)
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true

    from(bukkitJar.flatMap { it.archiveFile }.map { zipTree(it.asFile) })
    from(bootstrapJar.flatMap { it.archiveFile }.map { zipTree(it.asFile) }) {
        exclude("META-INF/MANIFEST.MF")
    }
    from(neoforgeBootstrapJar.flatMap { it.archiveFile }.map { zipTree(it.asFile) }) {
        exclude("META-INF/MANIFEST.MF")
    }
    for (jar in adapterJars) {
        from(jar.map { zipTree(it) }) {
            exclude("fabric.mod.json")
            exclude("META-INF/MANIFEST.MF")
            exclude("META-INF/jars", "META-INF/jars/**")
            exclude("META-INF/griefprevention3d/**")
            exclude("META-INF/*.SF", "META-INF/*.RSA", "META-INF/*.DSA")
            exclude("com/griefprevention/fabric/bootstrap/**")
        }
    }
    from(generateUniversalFabricMetadata)
    from(generateUniversalNeoForgeMetadata)

    // Directory entries are optional, and with this many packages they take 36 KB.
    doLast {
        val assembled = archiveFile.get().asFile
        val slim = temporaryDir.resolve(assembled.name)
        slim.delete()
        ant.withGroovyBuilder {
            "zip"("destfile" to slim, "filesonly" to true, "level" to 9, "zip64Mode" to "never") {
                "zipfileset"("src" to assembled)
            }
        }
        Files.move(slim.toPath(), assembled.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
}

val checkUniversalContents = tasks.register("checkUniversalContents") {
    group = "verification"
    description = "Verifies the combined reference jar's metadata, adapter isolation and contents."
    dependsOn(universalJar)
    inputs.file(universalJar.flatMap { it.archiveFile })
    inputs.file(bukkitJar.flatMap { it.archiveFile })
    inputs.file(bootstrapJar.flatMap { it.archiveFile })
    inputs.file(neoforgeBootstrapJar.flatMap { it.archiveFile })
    adapterJars.forEach { inputs.file(it) }

    doLast {
        val universalFile = universalJar.get().archiveFile.get().asFile
        fun bytes(archive: ZipFile, name: String): ByteArray {
            val entry = archive.getEntry(name) ?: throw GradleException("Missing $name in ${archive.name}")
            return archive.getInputStream(entry).use { it.readBytes() }
        }

        fun classMajorVersion(archive: ZipFile, name: String): Int =
            DataInputStream(bytes(archive, name).inputStream()).use { input ->
                if (input.readInt() != 0xCAFEBABE.toInt()) {
                    throw GradleException("$name is not a JVM class file.")
                }
                input.readUnsignedShort()
                input.readUnsignedShort()
            }

        fun requireIdentical(source: ZipFile, universal: ZipFile, filter: (String) -> Boolean) {
            val names = source.entries().asSequence().filter { !it.isDirectory && filter(it.name) }.map { it.name }.toList()
            if (names.isEmpty()) {
                throw GradleException("No entries selected from ${source.name}.")
            }
            for (name in names) {
                if (!bytes(source, name).contentEquals(bytes(universal, name))) {
                    throw GradleException("Universal assembly changed $name from ${source.name}.")
                }
            }
        }

        ZipFile(universalFile).use { universal ->
            val names = universal.entries().asSequence().map { it.name }.toList()
            val duplicates = names.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
            if (duplicates.isNotEmpty()) {
                throw GradleException("Duplicate universal-jar entries: $duplicates")
            }

            val required = mutableListOf(
                "plugin.yml",
                "fabric.mod.json",
                "META-INF/neoforge.mods.toml",
                "META-INF/mods.toml",
                "META-INF/griefprevention3d/fabric-adapters.properties",
                "META-INF/griefprevention3d/neoforge-adapters.properties",
                "me/ryanhamshire/GriefPrevention/GriefPrevention.class",
                "com/griefprevention/fabric/bootstrap/UniversalFabricBootstrap.class",
                "com/griefprevention/fabric/bootstrap/AdapterMixinGate.class",
                "com/griefprevention/neoforge/bootstrap/UniversalNeoForgeBootstrap.class",
                "com/griefprevention/neoforge/bootstrap/NeoForgeAdapterMixinGate.class",
                "com/griefprevention/persistence/ClaimDocumentCodec.class",
                "com/griefprevention/internal/lib/snakeyaml/Yaml.class"
            )
            for (adapter in adapters) {
                required += adapter.entrypoint.replace('.', '/') + ".class"
                required += adapter.mixinConfig
                required += adapter.rootPath + "mixin/ServerExplosionMixin.class"
            }
            for (adapter in neoforgeAdapters) {
                required += adapter.entrypoint.replace('.', '/') + ".class"
                required += adapter.mixinConfig
                required += adapter.rootPath + "mixin/ServerExplosionMixin.class"
            }
            val missing = required.filterNot { it in names }
            if (missing.isNotEmpty()) {
                throw GradleException("Universal jar is missing required entries: $missing")
            }
            if (names.any { it.startsWith("META-INF/jars/") }) {
                throw GradleException("Universal jar contains a nested jar payload.")
            }
            if (names.any { it.startsWith("org/yaml/snakeyaml/") }) {
                throw GradleException("Universal jar exposes unrelocated SnakeYAML classes.")
            }
            for (prefix in listOf("legacy", "forge", "historical", "poseidon", "fixture")) {
                check(names.none { it.startsWith("com/griefprevention/$prefix/") }) {
                    "Experimental $prefix classes must stay out of the universal jar."
                }
            }

            @Suppress("UNCHECKED_CAST")
            val metadata = JsonSlurper().parse(bytes(universal, "fabric.mod.json")) as Map<String, Any?>
            @Suppress("UNCHECKED_CAST")
            val entrypoints = (metadata["entrypoints"] as Map<String, List<Any?>>)["main"]
            if (entrypoints != listOf("com.griefprevention.fabric.bootstrap.UniversalFabricBootstrap")) {
                throw GradleException("Universal Fabric metadata does not start the Java 8 bootstrap: $entrypoints")
            }
            if (metadata.containsKey("jars")) {
                throw GradleException("Universal Fabric metadata still references nested jars.")
            }
            if (metadata["version"] != projectVersion) {
                throw GradleException("Universal Fabric metadata version does not match the build.")
            }
            if (metadata["mixins"] != adapters.map { it.mixinConfig }) {
                throw GradleException("Universal Fabric metadata lists mixins ${metadata["mixins"]}.")
            }
            @Suppress("UNCHECKED_CAST")
            val minecraft = (metadata["depends"] as Map<String, Any?>)["minecraft"]
            if (minecraft != adapters.map { it.minecraftRange }) {
                throw GradleException("Universal Fabric metadata supports Minecraft $minecraft.")
            }

            val index = java.util.Properties().apply {
                load(bytes(universal, "META-INF/griefprevention3d/fabric-adapters.properties").inputStream())
            }
            if (index.getProperty("adapters") != adapters.joinToString(",") { it.tag }) {
                throw GradleException("Adapter index lists ${index.getProperty("adapters")}.")
            }
            for (adapter in adapters) {
                val expected = mapOf(
                    "minecraft" to adapter.minecraftRange,
                    "entrypoint" to adapter.entrypoint,
                    "mixins" to adapter.mixinPackage
                )
                for ((field, value) in expected) {
                    if (index.getProperty("adapter.${adapter.tag}.$field") != value) {
                        throw GradleException("Adapter index has the wrong $field for ${adapter.tag}.")
                    }
                }

                @Suppress("UNCHECKED_CAST")
                val mixins = JsonSlurper().parse(bytes(universal, adapter.mixinConfig)) as Map<String, Any?>
                if (mixins["package"] != adapter.mixinPackage) {
                    throw GradleException("${adapter.mixinConfig} targets package ${mixins["package"]}.")
                }
                if (mixins["plugin"] != "com.griefprevention.fabric.bootstrap.AdapterMixinGate") {
                    throw GradleException("${adapter.mixinConfig} is not gated to its Minecraft releases.")
                }

                if (classMajorVersion(universal, adapter.entrypoint.replace('.', '/') + ".class") != 44 + adapter.javaMajor) {
                    throw GradleException("${adapter.tag} is not Java ${adapter.javaMajor} bytecode.")
                }

                // An adapter must only name Minecraft classes in its own runtime namespace:
                // intermediary (net/minecraft/class_N) before 26.1, Mojang names from 26.1 on.
                // Intermediary keeps the names of the few launch entry classes. Mixins are left to
                // the linkage check: a @Pseudo mixin lists other releases' class names on purpose.
                val (rootPath, nested) = adapterPackages(adapter)
                val foreign = if (adapter.intermediary) {
                    Regex("net/minecraft/(?!server/MinecraftServer\\b|server/Main\\b|client/Minecraft\\b|client/main/Main\\b)[a-z]+/")
                } else {
                    Regex("net/minecraft/class_[0-9]+")
                }
                for (name in names) {
                    if (!name.endsWith(".class") || !name.startsWith(rootPath) || nested.any { name.startsWith(it) }
                        || name.startsWith(rootPath + "mixin/")) {
                        continue
                    }
                    val constantPool = String(bytes(universal, name), Charsets.ISO_8859_1)
                    val hit = foreign.find(constantPool)
                    if (hit != null) {
                        throw GradleException("$name (${adapter.tag}) references ${hit.value} from the wrong namespace.")
                    }
                }
            }

            val pluginMetadata = bytes(universal, "plugin.yml").toString(Charsets.UTF_8)
            if (!pluginMetadata.contains("version: \"$projectVersion\"")) {
                throw GradleException("Universal Bukkit metadata version does not match the build.")
            }
            if (classMajorVersion(universal, "me/ryanhamshire/GriefPrevention/GriefPrevention.class") != 52) {
                throw GradleException("Bukkit entrypoint is not Java 8 bytecode.")
            }
            if (classMajorVersion(universal, "com/griefprevention/fabric/bootstrap/UniversalFabricBootstrap.class") != 52) {
                throw GradleException("Fabric bootstrap is not Java 8 bytecode.")
            }

            ZipFile(bukkitJar.get().archiveFile.get().asFile).use { source ->
                requireIdentical(source, universal) { it != "META-INF/MANIFEST.MF" }
            }
            ZipFile(bootstrapJar.get().archiveFile.get().asFile).use { source ->
                requireIdentical(source, universal) { it.endsWith(".class") }
            }
            ZipFile(neoforgeBootstrapJar.get().archiveFile.get().asFile).use { source ->
                requireIdentical(source, universal) { it.endsWith(".class") }
            }
            val ownFiles = adapters.map { Triple(it.jar, it.rootPath, it.mixinConfig) } +
                neoforgeAdapters.map { Triple(it.jar, it.rootPath, it.mixinConfig) }
            for ((jar, rootPath, mixinConfig) in ownFiles) {
                ZipFile(jar.get()).use { source ->
                    requireIdentical(source, universal) {
                        it.startsWith(rootPath) && !it.startsWith("com/griefprevention/fabric/bootstrap/") || it == mixinConfig
                    }
                }
            }

            val neoforgeMetadata = bytes(universal, "META-INF/neoforge.mods.toml").toString(Charsets.UTF_8)
            if (!neoforgeMetadata.contains("version=\"$projectVersion\"")) {
                throw GradleException("Universal NeoForge metadata version does not match the build.")
            }
            val neoforgeIndex = java.util.Properties().apply {
                load(bytes(universal, "META-INF/griefprevention3d/neoforge-adapters.properties").inputStream())
            }
            if (neoforgeIndex.getProperty("adapters") != neoforgeAdapters.joinToString(",") { it.tag }) {
                throw GradleException("NeoForge adapter index lists ${neoforgeIndex.getProperty("adapters")}.")
            }
            for (adapter in neoforgeAdapters) {
                if (!neoforgeMetadata.contains("config=\"${adapter.mixinConfig}\"")) {
                    throw GradleException("Universal NeoForge metadata does not declare mixin config ${adapter.mixinConfig}.")
                }
                @Suppress("UNCHECKED_CAST")
                val mixins = JsonSlurper().parse(bytes(universal, adapter.mixinConfig)) as Map<String, Any?>
                if (mixins["package"] != adapter.mixinPackage) {
                    throw GradleException("${adapter.mixinConfig} targets package ${mixins["package"]}.")
                }
                if (mixins["plugin"] != "com.griefprevention.neoforge.bootstrap.NeoForgeAdapterMixinGate") {
                    throw GradleException("${adapter.mixinConfig} is not gated by NeoForgeAdapterMixinGate.")
                }
                if (classMajorVersion(universal, adapter.entrypoint.replace('.', '/') + ".class") != 44 + adapter.javaMajor) {
                    throw GradleException("NeoForge ${adapter.tag} is not Java ${adapter.javaMajor} bytecode.")
                }
            }
        }
        logger.lifecycle("Universal jar ${universalFile.name} is ${universalFile.length() / 1024} KiB.")
    }
}

// Keep the original check for anyone explicitly verifying a one-file distribution.
// A reference archive over the host limit must still pass every content check before splitting.
tasks.register("checkUniversalJar") {
    group = "verification"
    description = "Verify the combined jar for a legacy single-file upload, including the host size limit."
    dependsOn(checkUniversalContents)
    inputs.file(universalJar.flatMap { it.archiveFile })
    doLast {
        val universalFile = universalJar.get().archiveFile.get().asFile
        if (universalFile.length() > universalJarSizeLimit) {
            throw GradleException(
                "Universal jar is ${universalFile.length()} bytes, over the $universalJarSizeLimit byte limit. Use checkSplitJars for 20.x."
            )
        }
    }
}

val legacyClassLoadingChecks = listOf(
    "me.ryanhamshire.GriefPrevention.GriefPrevention",
    "me.ryanhamshire.GriefPrevention.BlockEventHandler",
    "me.ryanhamshire.GriefPrevention.EntityEventHandler",
    "me.ryanhamshire.GriefPrevention.EntityDamageHandler",
    "me.ryanhamshire.GriefPrevention.PlayerEventHandler",
    "me.ryanhamshire.GriefPrevention.PlayerEventHandler#construct",
    "me.ryanhamshire.GriefPrevention.RestoreNatureProcessingTask#restore-nature-biome"
)

val checkUniversalLegacyClassLoading = tasks.register<JavaExec>("checkUniversalLegacyClassLoading") {
    group = "verification"
    description = "Loads Bukkit entry classes from the universal jar on a real Java 8 runtime."
    dependsOn(universalJar)
    javaLauncher.set(toolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(8)) })
    classpath = files(universalJar.flatMap { it.archiveFile }) +
        rootSourceSets["compatLegacy"].runtimeClasspath.filter { it.isFile }
    mainClass.set("com.griefprevention.compat.legacy.LegacyClassLoadingCheck")
    args(legacyClassLoadingChecks)
}

// Servers stay in the Gradle cache for later builds. CI runners start from nothing every time and
// have little disk, so there each server is deleted once its release is checked.
val keepServers = providers.gradleProperty("griefprevention3d.keepServers").map(String::toBoolean)
    .orElse(providers.environmentVariable("CI").map { false }).orElse(true)

/** What a server printed, whether it started, and the exit code, or null where it was cut off while saving. */
class ServerRun(val log: String, val started: Boolean, val exitCode: Int?)

/**
 * Runs a server until it has started, asks it for GriefPrevention's status, which checks a permission
 * by calls that differ between releases, and then stops it from its console. Minecraft before 1.21.2
 * can spend minutes on chunks nobody asked for when it is stopped right after starting, with and
 * without mods, so with [cutOffSaving] it is only given ten seconds after it starts to save.
 */
fun startAndStop(directory: File, command: List<String>, cutOffSaving: Boolean): ServerRun {
    val process = ProcessBuilder(command).directory(directory).redirectErrorStream(true).start()
    // A server that neither finishes starting nor fails is stopped rather than left running.
    val timer = java.util.Timer(true)
    timer.schedule(object : java.util.TimerTask() {
        override fun run() { process.destroyForcibly() }
    }, 10 * 60 * 1000L)
    val log = StringBuilder()
    var started = false
    val cutOff = java.util.concurrent.atomic.AtomicBoolean()
    process.inputStream.bufferedReader().forEachLine { line ->
        log.appendLine(line)
        if (!started && line.contains("Done (")) {
            started = true
            runCatching {
                process.outputStream.write("gpstatus\nstop\n".toByteArray())
                process.outputStream.flush()
            }
        }
        if (cutOffSaving && started && line.contains("Saving worlds")) {
            timer.schedule(object : java.util.TimerTask() {
                override fun run() {
                    if (process.isAlive) {
                        cutOff.set(true)
                        process.destroyForcibly()
                    }
                }
            }, 10 * 1000L)
        }
    }
    val exitCode = process.waitFor()
    timer.cancel()
    return ServerRun(log.toString(), started, if (cutOff.get()) null else exitCode)
}

fun writeServerSettings(serverDir: File) {
    File(serverDir, "eula.txt").writeText("eula=true\n")
    val port = java.net.ServerSocket(0).use { it.localPort }
    File(serverDir, "server.properties").writeText(
        "server-ip=127.0.0.1\nlevel-type=flat\ngenerate-structures=false\nview-distance=3\nonline-mode=false\nserver-port=$port\n"
    )
}

/** Clears what an earlier run left in [serverDir] and installs the universal jar and [mods]. */
fun installMods(serverDir: File, mods: Iterable<File>) {
    for (transient in listOf("mods", "config", "defaultconfigs", "plugins", "logs", "world", "crash-reports")) {
        File(serverDir, transient).deleteRecursively()
    }
    val directory = File(serverDir, "mods").apply { mkdirs() }
    universalJar.get().archiveFile.get().asFile.copyTo(File(directory, "GriefPrevention3D.jar"))
    mods.forEach { it.copyTo(File(directory, it.name)) }
}

val bootFailureMarkers = listOf(
    "Could not execute entrypoint",
    "Failed to create mod instance",
    "Failed to start the minecraft server",
    "Mixin apply failed",
    "MixinApplyError",
    "InvalidMixinException",
    "InvalidInjectionException",
    "NoSuchMethodError",
    "NoSuchFieldError",
    "NoClassDefFoundError",
    "IllegalClassLoadError",
    "VerifyError",
    // Mixin reading a target class this release lacks: a @Pseudo name the gate should skip.
    "Error loading class"
)

/** Fails unless [run] started the adapter, verified it, and came up and went down cleanly. */
fun requireCleanRun(name: String, run: ServerRun, required: List<String>) {
    // Netty probes its macOS-only kqueue transport from a log4j appender on some releases.
    val text = run.log.lineSequence().filterNot { it.contains("io.netty.channel.kqueue") }.joinToString("\n")
    val missing = required.filterNot(text::contains)
    val failures = bootFailureMarkers.filter(text::contains)
    if ((run.exitCode ?: 0) != 0 || !run.started || missing.isNotEmpty() || failures.isNotEmpty()) {
        throw GradleException(
            "$name boot smoke failed (exit ${run.exitCode}). Missing markers: $missing; failure markers: $failures\n$text"
        )
    }
}

// Fabric servers are installed once per release by the official Fabric server launcher, exactly as
// operators install them.
val fabricServersRoot = File(gradle.gradleUserHomeDir, "caches/griefprevention3d/fabric-servers")
val linkageTool = project(":fabric-linkage-check")
val bootTasks = mutableListOf<TaskProvider<*>>()
val linkageTasks = mutableListOf<TaskProvider<*>>()

for (target in fabricTargets) {
    val adapter = adapterFor(target.adapter)
    val serverDir = File(fabricServersRoot, "${target.minecraft}-loader${target.loaderVersion}")
    val launcher = toolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(target.java)) }
    val fabricApi = configurations.create("fabricApi${target.taskSuffix}") {
        isCanBeResolved = true
        isCanBeConsumed = false
        // On Maven, Fabric API for old releases is only a list of its modules.
        isTransitive = target.legacy
        if (target.legacy) {
            exclude(group = "net.fabricmc", module = "fabric-loader")
            exclude(group = "net.fabricmc", module = "sponge-mixin")
        }
    }
    dependencies.add(fabricApi.name, "${target.fabricApiModule}:${target.fabricApi}")

    // Looked up here, not in the task's own block, which Gradle runs once every release is registered.
    val previousCheck = linkageTasks.lastOrNull()
    val boot = tasks.register("checkFabricBoot_${target.taskSuffix}") {
        group = "verification"
        description = "Boots the universal jar in a Fabric ${target.minecraft} server."
        dependsOn(universalJar)
        // One release at a time, so that CI never holds more than one server.
        previousCheck?.let { mustRunAfter(it) }
        inputs.file(universalJar.flatMap { it.archiveFile })
        inputs.files(fabricApi)
        outputs.upToDateWhen { false }

        doLast {
            serverDir.mkdirs()
            val launcherJar = File(serverDir, "fabric-server-launch.jar")
            if (!launcherJar.isFile) {
                val url = "https://meta.fabricmc.net/v2/versions/loader/${target.minecraft}/" +
                    "${target.loaderVersion}/$fabricInstallerVersion/server/jar"
                val partial = File(serverDir, "fabric-server-launch.jar.part")
                URI(url).toURL().openStream().use { input -> Files.copy(input, partial.toPath(), StandardCopyOption.REPLACE_EXISTING) }
                Files.move(partial.toPath(), launcherJar.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            installMods(serverDir, fabricApi.files)
            writeServerSettings(serverDir)
            val run = startAndStop(serverDir, listOf(
                launcher.get().executablePath.asFile.absolutePath,
                "-Dgriefprevention3d.verifyMixins=true", "-jar", launcherJar.name, "nogui"
            ), cutOffSaving = target.legacy)
            requireCleanRun("Fabric ${target.minecraft}", run, listOf(
                "Loading Minecraft ${target.minecraft} with Fabric Loader",
                "griefprevention3d $projectVersion",
                "GriefPrevention3D Fabric adapter loaded with native protection hooks.",
                "GriefPrevention3D Fabric claims: 0 loaded from",
                "mixin target(s) for ${adapter.tag} (Minecraft ${adapter.minecraftRange})",
                "class(es) for ${adapter.tag} (Minecraft ${adapter.minecraftRange})"
            ))
            logger.lifecycle("Fabric ${target.minecraft} booted the universal jar with the ${adapter.tag} adapter.")
        }
    }
    bootTasks += boot

    linkageTasks += tasks.register<JavaExec>("checkFabricLinkage_${target.taskSuffix}") {
        group = "verification"
        description = "Resolves every Minecraft and Fabric reference of the ${adapter.tag} adapter on ${target.minecraft}."
        // The boot smoke installs the server this resolves against.
        dependsOn(boot, linkageTool.tasks.named("classes"))
        mustRunAfter(boot)
        // The tool itself needs Java 21.
        javaLauncher.set(toolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(maxOf(21, target.java))) })
        classpath = linkageTool.the<SourceSetContainer>()["main"].runtimeClasspath
        mainClass.set("com.griefprevention.fabric.linkage.FabricLinkageCheck")

        doFirst {
            // Loader remaps obfuscated releases to intermediary on first launch; 26.x runs as shipped.
            val remapped = File(serverDir, ".fabric/remappedJars").walkTopDown()
                .firstOrNull { it.name == "server-intermediary.jar" }
            val minecraftJar = remapped ?: File(serverDir, "versions/${target.minecraft}/server-${target.minecraft}.jar")
            if (!minecraftJar.isFile) {
                throw GradleException("Fabric ${target.minecraft} server was not installed at $serverDir.")
            }
            val (rootPath, nested) = adapterPackages(adapter)
            val arguments = mutableListOf(
                "--label", target.minecraft,
                "--minecraft", target.minecraft,
                "--jar", universalJar.get().archiveFile.get().asFile.absolutePath,
                "--package", rootPath,
                "--package", "com/griefprevention/fabric/bootstrap/",
                "--classpath", minecraftJar.absolutePath,
                "--classpath", File(serverDir, "libraries").absolutePath,
                // LuckPerms is optional and only touched after its API class is found.
                "--optional", "net/luckperms/",
                // EconomyCraft is discovered only when its mod is installed.
                "--optional", "com/reazip/economycraft/",
                "--optional", "org/jetbrains/annotations/"
            )
            nested.filter { it != "com/griefprevention/fabric/bootstrap/" }.forEach { arguments += listOf("--exclude", it) }
            if (target.before1_21_11) {
                arguments += listOf("--exclude", rootPath + "FabricVersionCompat\$Modern")
            }
            fabricApi.files.forEach { arguments += listOf("--classpath", it.absolutePath) }
            args(arguments)
        }
        doLast {
            if (!keepServers.get()) {
                serverDir.deleteRecursively()
            }
        }
    }
}

val checkFabricBoot = tasks.register("checkFabricBoot") {
    group = "verification"
    description = "Boots the universal jar on every supported Fabric release."
    dependsOn(bootTasks)
}

val checkFabricLinkage = tasks.register("checkFabricLinkage") {
    group = "verification"
    description = "Linkage-checks each Fabric adapter against every release it claims."
    dependsOn(linkageTasks)
}

// Every NeoForge release the jar claims, each with the newest NeoForge build for it. NeoForge runs
// Minecraft under Mojang's names, so each adapter is proven against the names of every release it
// serves: booted in a real server, then linkage-checked against that server's patched Minecraft.
// 26.1 and 26.1.1 are absent: NeoForge only shipped early betas for them, which the adapters
// do not claim (see gradle.properties).
class NeoForgeTarget(val minecraft: String, val neoforge: String, val java: Int, val adapter: String) {
    val taskSuffix get() = minecraft.replace('.', '_')
    /** Built by platforms/legacy-adapters. */
    val legacy get() = adapter == "mc1_21_1"
}

val neoforgeTargets = listOf(
    NeoForgeTarget("1.20.2", "20.2.93", 17, "mc1_21_1"),
    NeoForgeTarget("1.20.3", "20.3.8-beta", 17, "mc1_21_1"),
    NeoForgeTarget("1.20.4", "20.4.253", 17, "mc1_21_1"),
    NeoForgeTarget("1.20.5", "20.5.21-beta", 21, "mc1_21_1"),
    NeoForgeTarget("1.20.6", "20.6.144", 21, "mc1_21_1"),
    NeoForgeTarget("1.21", "21.0.167", 21, "mc1_21_1"),
    NeoForgeTarget("1.21.1", "21.1.268", 21, "mc1_21_1"),
    NeoForgeTarget("1.21.2", "21.2.1-beta", 21, "mc1_21_10"),
    NeoForgeTarget("1.21.3", "21.3.100", 21, "mc1_21_10"),
    NeoForgeTarget("1.21.4", "21.4.161", 21, "mc1_21_10"),
    NeoForgeTarget("1.21.5", "21.5.101", 21, "mc1_21_10"),
    NeoForgeTarget("1.21.6", "21.6.20-beta", 21, "mc1_21_10"),
    NeoForgeTarget("1.21.7", "21.7.25-beta", 21, "mc1_21_10"),
    NeoForgeTarget("1.21.8", "21.8.57", 21, "mc1_21_10"),
    NeoForgeTarget("1.21.9", "21.9.16-beta", 21, "mc1_21_10"),
    NeoForgeTarget("1.21.10", "21.10.64", 21, "mc1_21_10"),
    NeoForgeTarget("1.21.11", "21.11.48", 21, "mc1_21_11"),
    NeoForgeTarget("26.1.2", "26.1.2.130", 25, "mc26_1"),
    NeoForgeTarget("26.2", "26.2.0.95", 25, "mc26_1"),
    NeoForgeTarget("26.3", "26.3.0.118", 25, "mc26_1"),
    NeoForgeTarget("26.4", "26.4.0.4-beta", 25, "mc26_1"),
    NeoForgeTarget("26.4.1", "26.4.1.5-beta", 25, "mc26_1")
)

fun neoforgeAdapterFor(tag: String) = neoforgeAdapters.single { it.tag == tag }

// NeoForge servers are installed once per release into the Gradle cache by the official NeoForge
// installer, as operators install them.
val neoforgeServersRoot = File(gradle.gradleUserHomeDir, "caches/griefprevention3d/neoforge-servers")
val neoforgeBootTasks = mutableListOf<TaskProvider<*>>()
val neoforgeLinkageTasks = mutableListOf<TaskProvider<*>>()

for (target in neoforgeTargets) {
    val adapter = neoforgeAdapterFor(target.adapter)
    val serverDir = File(neoforgeServersRoot, "${target.minecraft}-${target.neoforge}")
    val launcher = toolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(target.java)) }
    val argsFile = "libraries/net/neoforged/neoforge/${target.neoforge}/unix_args.txt"

    val previousCheck = neoforgeLinkageTasks.lastOrNull() ?: linkageTasks.last()
    val boot = tasks.register("checkNeoForgeBoot_${target.taskSuffix}") {
        group = "verification"
        description = "Boots the universal jar in a NeoForge ${target.neoforge} (Minecraft ${target.minecraft}) server."
        dependsOn(universalJar)
        mustRunAfter(previousCheck)
        inputs.file(universalJar.flatMap { it.archiveFile })
        outputs.upToDateWhen { false }

        doLast {
            val javaExecutable = launcher.get().executablePath.asFile.absolutePath
            serverDir.mkdirs()
            if (!File(serverDir, argsFile).isFile) {
                val installer = File(serverDir, "installer.jar")
                val url = "https://maven.neoforged.net/releases/net/neoforged/neoforge/${target.neoforge}/" +
                    "neoforge-${target.neoforge}-installer.jar"
                val partial = File(serverDir, "installer.jar.part")
                URI(url).toURL().openStream().use { input -> Files.copy(input, partial.toPath(), StandardCopyOption.REPLACE_EXISTING) }
                Files.move(partial.toPath(), installer.toPath(), StandardCopyOption.REPLACE_EXISTING)
                val install = ProcessBuilder(javaExecutable, "-jar", installer.name, "--installServer", ".")
                    .directory(serverDir).redirectErrorStream(true).start()
                val installLog = install.inputStream.bufferedReader().readText()
                if (install.waitFor() != 0 || !File(serverDir, argsFile).isFile) {
                    throw GradleException("NeoForge ${target.neoforge} server install failed.\n$installLog")
                }
            }
            installMods(serverDir, emptyList())
            writeServerSettings(serverDir)
            val run = startAndStop(
                serverDir,
                listOf(javaExecutable, "-Dgriefprevention3d.verifyMixins=true", "@$argsFile", "nogui"),
                cutOffSaving = target.legacy
            )
            requireCleanRun("NeoForge ${target.minecraft}", run, listOf(
                "griefprevention3d",
                "GriefPrevention3D NeoForge adapter loaded with native protection hooks.",
                "GriefPrevention3D NeoForge claims: 0 loaded from",
                "mixin target(s) for ${adapter.tag} (${adapter.minecraftRange})",
                "class(es) for ${adapter.tag} (${adapter.minecraftRange})"
            ))
            logger.lifecycle("NeoForge ${target.minecraft} booted the universal jar with the ${adapter.tag} adapter.")
        }
    }
    neoforgeBootTasks += boot

    neoforgeLinkageTasks += tasks.register<JavaExec>("checkNeoForgeLinkage_${target.taskSuffix}") {
        group = "verification"
        description = "Resolves every Minecraft and NeoForge reference of the ${adapter.tag} adapter on ${target.minecraft}."
        // The boot smoke installs the server this resolves against.
        dependsOn(boot, linkageTool.tasks.named("classes"))
        mustRunAfter(boot)
        javaLauncher.set(toolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(maxOf(21, target.java))) })
        classpath = linkageTool.the<SourceSetContainer>()["main"].runtimeClasspath
        mainClass.set("com.griefprevention.fabric.linkage.FabricLinkageCheck")

        doFirst {
            val libraries = File(serverDir, "libraries")
            // The installer writes Minecraft patched by NeoForge beside the vanilla jars it came from;
            // the first copy of a class wins, so the patched jar leads the classpath.
            val patched = libraries.walkTopDown()
                .filter { it.isFile && it.extension == "jar" && it.invariantSeparatorsPath.contains("/net/neoforged/") }
                .sortedBy { it.path }
                .firstOrNull { jar -> ZipFile(jar).use { it.getEntry("net/minecraft/server/MinecraftServer.class") != null } }
                ?: throw GradleException("NeoForge ${target.minecraft} server was not installed at $serverDir.")
            val arguments = mutableListOf(
                "--label", "NeoForge ${target.minecraft}",
                "--minecraft", target.minecraft,
                "--jar", universalJar.get().archiveFile.get().asFile.absolutePath,
                "--package", adapter.rootPath,
                "--package", "com/griefprevention/neoforge/bootstrap/",
                "--classpath", patched.absolutePath,
                // NeoForge's installer tools bring an ASM with everything they do not call removed.
                "--classpath", File(libraries, "org/ow2/asm").absolutePath,
                "--classpath", libraries.absolutePath,
                // NeoForge 26.2 merged this event into EntityInteract; it is only used once found.
                "--optional", "net/neoforged/neoforge/event/entity/player/PlayerInteractEvent\$EntityInteractSpecific",
                "--optional", "net/luckperms/",
                "--optional", "com/reazip/economycraft/",
                "--optional", "org/jetbrains/annotations/"
            )
            if (adapter.tag == "mc1_21_10") {
                // Calls 1.21.11 introduced, which FabricVersionCompat never loads before it.
                arguments += listOf("--exclude", adapter.rootPath + "FabricVersionCompat\$Modern")
            }
            args(arguments)
        }
        doLast {
            if (!keepServers.get()) {
                serverDir.deleteRecursively()
            }
        }
    }
}

val checkNeoForgeBoot = tasks.register("checkNeoForgeBoot") {
    group = "verification"
    description = "Boots the universal jar on every supported NeoForge release."
    dependsOn(neoforgeBootTasks)
}

val checkNeoForgeLinkage = tasks.register("checkNeoForgeLinkage") {
    group = "verification"
    description = "Linkage-checks each NeoForge adapter against every release it claims."
    dependsOn(neoforgeLinkageTasks)
}

val checkUniversal = tasks.register("checkUniversal") {
    group = "verification"
    description = "Checks the split distributions, reference jar, Java 8 isolation, server startup and adapter linkage."
    dependsOn(
        "checkSplitJars",
        checkUniversalLegacyClassLoading,
        checkFabricBoot,
        checkFabricLinkage,
        checkNeoForgeBoot,
        checkNeoForgeLinkage
    )
}

val neoForgeSplitDir = layout.buildDirectory.dir("intermediates/split/neoforge")
val neoForgeSplitName = "${project.name}-NeoForge-$projectVersion.jar"
run {
    val coreJar = project(":gp3d-core").tasks.named<Jar>("shadowJar").flatMap { it.archiveFile }
    val splitDirectory = layout.buildDirectory.dir("experimental/split")
    fun modJar(loader: String, suffix: String = "") = tasks.register<Jar>("split${loader}${suffix}Jar") {
        val family = loader.lowercase()
        archiveBaseName.set("${project.name}-$loader$suffix")
        archiveVersion.set(projectVersion)
        destinationDirectory.set(layout.buildDirectory.dir("intermediates/split/$family${suffix.lowercase()}"))
        from(coreJar.map { zipTree(it) }) { exclude("META-INF/MANIFEST.MF") }
        from(universalJar.flatMap { it.archiveFile }.map { zipTree(it) }) {
            include("com/griefprevention/$family/**", "META-INF/griefprevention3d/$family-adapters.properties",
                "alias.yml", "messages*.yml", "dev/faststats/**", "META-INF/faststats.properties",
                "META-INF/faststats/griefprevention3d.token", "META-INF/licenses/**")
            if (family == "fabric") {
                include("fabric.mod.json", "griefprevention3d*.mixins.json")
                exclude("griefprevention3d-neoforge-*.mixins.json")
            } else {
                include("META-INF/mods.toml", "META-INF/neoforge.mods.toml", "griefprevention3d-neoforge-*.mixins.json")
            }
        }
    }
    val fabricSplit = modJar("Fabric")
    val neoControl = modJar("NeoForge", "Base")
    evaluationDependsOn(":neoforge-26.4-compat")
    val compat = project(":neoforge-26.4-compat")
    val neoforgeSplit = tasks.register<Sync>("splitNeoForgeJar") {
        into(neoForgeSplitDir)
        from(compat.tasks.named<Jar>("rangedJar")) {
            rename { neoForgeSplitName }
        }
    }
    val splitJars = tasks.register<Sync>("splitJars") {
        into(splitDirectory)
        from(bukkitJar) { rename { "${project.name}-Bukkit-$projectVersion.jar" } }
        from(fabricSplit, neoforgeSplit)
    }
    tasks.register<Exec>("checkSplitJars") {
        group = "verification"
        description = "Verify the separate Bukkit, Fabric and NeoForge candidates against Universal and the 5 MB limit."
        dependsOn(checkUniversalContents, splitJars, compat.tasks.named("verifyLoginJars"))
        doFirst {
            commandLine("python3", "platforms/legacy-tests/split.py", projectVersion,
                universalJar.get().archiveFile.get().asFile, bukkitJar.get().archiveFile.get().asFile,
                coreJar.get().asFile, splitDirectory.get().asFile,
                fabricTargets.joinToString(",") { it.minecraft }, neoforgeTargets.joinToString(",") { it.minecraft },
                neoControl.get().archiveFile.get().asFile,
                compat.layout.buildDirectory.file("reports/login.json").get().asFile)
        }
    }
}

if (findProject(":legacy-common") != null) {
    // Use the exact same target list, JVM and server installation as the linkage matrix.
    // The client test always copies that installation to a separate loopback world.
    val clients = tasks.register("checkModernClients") {
        group = "verification"
        description = "Create a claim and verify the persisted balance after restart on every modern mod target."
    }
    fun registerClient(family: String, minecraft: String, java: Int, server: File) {
        val suffix = minecraft.replace('.', '_')
        val launcher = toolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(java)) }
        val task = tasks.register<Exec>("check${family}Client_$suffix") {
            group = "verification"
            dependsOn("check${family}Linkage_$suffix")
            val neoForge = family == "NeoForge"
            if (neoForge) dependsOn("splitNeoForgeJar")
            doFirst {
                val jar = if (neoForge) neoForgeSplitDir.get().file(neoForgeSplitName)
                          else universalJar.get().archiveFile.get()
                commandLine("python3", "-B", "platforms/legacy-tests/modern/smoke.py", minecraft,
                    jar.asFile, "--platform", family.lowercase(),
                    "--server-dir", server, "--java", launcher.get().executablePath.asFile)
                if (neoForge) args("--neo-ranged")
            }
        }
        clients.configure { dependsOn(task) }
    }
    fabricTargets.forEach {
        registerClient("Fabric", it.minecraft, it.java, File(fabricServersRoot, "${it.minecraft}-loader${it.loaderVersion}"))
    }
    neoforgeTargets.forEach {
        registerClient("NeoForge", it.minecraft, it.java, File(neoforgeServersRoot, "${it.minecraft}-${it.neoforge}"))
    }
}

tasks.named("assemble") {
    dependsOn(universalJar)
}
tasks.named("check") {
    dependsOn(checkUniversal)
}
