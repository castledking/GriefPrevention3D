// Adapters for Minecraft releases older than the API the shared sources are written against:
// Fabric 1.14 through 1.21.1 and NeoForge 1.20.2 through 1.21.1.
//
// There is one source tree, platforms/fabric-common, written against 1.21.11. It is compiled here to
// Java 8 and rewritten through Fabric's intermediary names, which do not change between releases, so
// most of it already links on every release back to 1.14. What an old release lacks is supplied by the
// shims in src/before<release>: each source set is compiled against the last release before the change
// it is named after, and the weaver (platforms/legacy-weaver) points the shared code at it. The
// boot and linkage checks in platforms/fabric-universal.gradle.kts prove the result on every release.
import groovy.json.JsonSlurper
import org.gradle.jvm.toolchain.JavaLanguageVersion
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption

plugins {
    java
}

evaluationDependsOn(":legacy-weaver")
evaluationDependsOn(":fabric-bootstrap")
evaluationDependsOn(":fabric-1.21.11")
evaluationDependsOn(":neoforge-1.21.11")
evaluationDependsOn(":neoforge-1.21.10")

group = rootProject.group
version = rootProject.version

repositories {
    mavenCentral()
    maven("https://maven.fabricmc.net/")
    maven("https://maven.neoforged.net/releases/")
}

val referenceMinecraft = providers.gradleProperty("minecraftVersion").get()
val cacheRoot = File(gradle.gradleUserHomeDir, "caches/griefprevention3d")
val referenceMojang = File(cacheRoot, "mojang-mappings/$referenceMinecraft-server.txt")
val referenceIntermediary = configurations.create("referenceIntermediary") { isTransitive = false }
val weaverClasspath = project(":legacy-weaver").the<SourceSetContainer>()["main"].runtimeClasspath
val weaverLauncher = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) }

dependencies {
    referenceIntermediary("net.fabricmc:intermediary:$referenceMinecraft:v2")
}

/**
 * One set of shims: what releases before [before] lack, compiled against [minecraft], the last
 * release that lacks it. [fabricApi] is only needed where a shim uses Fabric's events, and [loader]
 * and [loaderApi] where the shims are about one loader's own API.
 */
class ShimSet(
    val before: String, val minecraft: String, val fabricApi: String? = null,
    val loader: String? = null, val loaderApi: List<String> = emptyList()
) {
    val name get() = (loader?.let { it.lowercase() + "-" } ?: "") + "before" + before.replace('.', '_')
    val taskSuffix get() = minecraft.replace('.', '_')
    val hasSources get() = project.file("src/$name").isDirectory
}

/** 1.16.5 is 11605, so releases compare. */
fun releaseNumber(release: String) =
    release.split('.').map(String::toInt).let { it[0] * 10000 + it[1] * 100 + (it.getOrNull(2) ?: 0) }

val shimSets = listOf(
    ShimSet("1.15", "1.14.4", "0.28.5+1.14"),
    ShimSet("1.16", "1.15.2", "0.28.5+1.15"),
    ShimSet("1.16.2", "1.16.1", "0.18.0+build.387-1.16.1"),
    ShimSet("1.17", "1.16.5", "0.42.0+1.16"),
    ShimSet("1.18.2", "1.17.1"),
    ShimSet("1.19", "1.18.2", "0.77.0+1.18.2"),
    ShimSet("1.19.1", "1.19"),
    ShimSet("1.19.3", "1.19.2"),
    ShimSet("1.19.4", "1.19.3"),
    ShimSet("1.20", "1.19.4", "0.87.2+1.19.4"),
    ShimSet("1.20.2", "1.20.1"),
    ShimSet("1.20.3", "1.20.2"),
    ShimSet("1.20.5", "1.20.4"),
    ShimSet("1.21", "1.20.6"),
    ShimSet("1.21.2", "1.21.1", "0.116.19+1.21.1"),
    ShimSet("1.20.5", "1.20.4", loader = "NeoForge",
        loaderApi = listOf("net.neoforged:neoforge:20.4.253:universal", "net.neoforged:bus:7.2.0"))
)

// Bump when PrepareMinecraft writes something different for the same release.
val preparationFormat = 1
fun prepared(minecraft: String): File {
    val fabricApi = shimSets.first { it.minecraft == minecraft && it.loader == null }.fabricApi
    return File(cacheRoot, "legacy-minecraft/v$preparationFormat/$minecraft" + (fabricApi?.let { "-fabric-api-$it" } ?: ""))
}

for (set in shimSets.filter { it.loader == null }) {
    // Older Fabric API releases on Maven hold no classes themselves, only dependencies on their modules.
    val fabricApi = configurations.create("fabricApi${set.taskSuffix}") { exclude(group = "net.fabricmc") }
    if (set.fabricApi != null) {
        dependencies.add(fabricApi.name, "net.fabricmc.fabric-api:fabric-api:${set.fabricApi}")
    }
    tasks.register<JavaExec>("prepareMinecraft_${set.taskSuffix}") {
        group = "build"
        description = "Fetches Minecraft ${set.minecraft} and gives it $referenceMinecraft's names."
        dependsOn(":neoforge-1.21.10:downloadMojangMappings")
        val directory = prepared(set.minecraft)
        val marker = File(directory, "complete")
        // Everything it reads is published once and never changes, so one preparation serves for good.
        onlyIf { !marker.isFile }
        javaLauncher.set(weaverLauncher)
        classpath = weaverClasspath
        mainClass.set("com.griefprevention.legacy.weaver.PrepareMinecraft")
        maxHeapSize = "1500m"
        doFirst {
            val arguments = mutableListOf(
                "--minecraft", set.minecraft,
                "--output", directory.absolutePath,
                "--reference-mojang", referenceMojang.absolutePath,
                "--reference-intermediary", referenceIntermediary.singleFile.absolutePath
            )
            fabricApi.files.forEach { arguments += listOf("--mod", it.absolutePath) }
            args(arguments)
        }
    }
}


// ---------------------------------------------------------------------------------------------
// The shared sources, compiled to Java 8 against 1.21.11 and rewritten to intermediary names
// ---------------------------------------------------------------------------------------------

// Java 8 because that is what Minecraft 1.14 through 1.16.5 run on. NeoForge has always needed 17.
fun JavaCompile.compileTo(directory: String, release: Int = 8) {
    destinationDirectory.set(layout.buildDirectory.dir("classes/$directory"))
    javaCompiler.set(javaToolchains.compilerFor { languageVersion.set(JavaLanguageVersion.of(21)) })
    options.release.set(release)
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:-options", "-proc:none", "-nowarn"))
}

/** One loader's half: its bridge sources, and the module whose classpath they compile against. */
class Loader(val name: String, val sourceProject: Project, val java: Int, vararg val bridge: String)

val fabric = Loader("Fabric", project(":fabric-1.21.11"), 8, "platforms/fabric-loader/src/main/java")
val neoforge = Loader("NeoForge", project(":neoforge-1.21.11"), 17,
    "platforms/neoforge-loader/src/main/java", "platforms/neoforge-1.21.11/src/main/java")

val compileJavaStubs = tasks.register<JavaCompile>("compileJavaStubs") {
    source("src/stubs/java")
    classpath = files()
    compileTo("java-stubs")
}

for (loader in listOf(fabric, neoforge)) {
    val sources = loader.sourceProject.the<SourceSetContainer>()["main"].compileClasspath
    val compile = tasks.register<JavaCompile>("compile${loader.name}Shared") {
        source(rootProject.file("platforms/fabric-common/src/main/java"), loader.bridge.map(rootProject::file))
        classpath = (if (loader.java < 16) files(compileJavaStubs) else files()) + sources
        compileTo("shared-${loader.name.lowercase()}", loader.java)
    }
    tasks.register<JavaExec>("remap${loader.name}Shared") {
        // Only read to find which class declares an inherited member. NeoForge's own copy of Minecraft
        // has members added that clash once renamed, so this is always the unpatched one.
        val minecraft = fabric.sourceProject.the<SourceSetContainer>()["main"].compileClasspath
        val output = layout.buildDirectory.file("shared/${loader.name.lowercase()}-intermediary.jar")
        dependsOn(":neoforge-1.21.10:downloadMojangMappings", compile)
        inputs.files(compile, minecraft, referenceIntermediary, weaverClasspath)
        outputs.file(output)
        javaLauncher.set(weaverLauncher)
        classpath = weaverClasspath
        mainClass.set("com.griefprevention.legacy.weaver.RemapClasses")
        maxHeapSize = "1g"
        doFirst {
            val arguments = mutableListOf(
                "--input", compile.get().destinationDirectory.get().asFile.absolutePath,
                "--output", output.get().asFile.absolutePath,
                "--mojang", referenceMojang.absolutePath,
                "--intermediary", referenceIntermediary.singleFile.absolutePath
            )
            minecraft.filter { it.isFile }.forEach { arguments += listOf("--classpath", it.absolutePath) }
            args(arguments)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Shims
// ---------------------------------------------------------------------------------------------

val shimTools = configurations.create("shimTools")
dependencies {
    shimTools(project(":gp3d-core"))
    shimTools(project(":fabric-bootstrap"))
    shimTools("net.fabricmc:fabric-loader:${providers.gradleProperty("fabricLoaderVersion").get()}")
    shimTools("net.fabricmc:sponge-mixin:0.17.0+mixin.0.8.7")
    shimTools("io.github.llamalad7:mixinextras-fabric:0.5.0")
    shimTools("org.jetbrains:annotations:26.0.2")
    shimTools("net.luckperms:api:5.5")
}

// The annotations shims are written with, and the running release's number.
val compileLegacyCommon = tasks.register<JavaCompile>("compileLegacyCommon") {
    source("src/common/java")
    classpath = files()
    compileTo("legacy-common")
}
val versionTasks = listOf(fabric, neoforge).associateWith { loader ->
    tasks.register<JavaCompile>("compile${loader.name}Version") {
        source("src/${loader.name.lowercase()}/java")
        classpath = shimTools + loader.sourceProject.the<SourceSetContainer>()["main"].compileClasspath
        compileTo("version-${loader.name.lowercase()}")
    }
}

for (set in shimSets) {
    val directory = prepared(set.minecraft)
    val prepare = tasks.named("prepareMinecraft_${set.taskSuffix}")
    val minecraftClasspath = files(File(directory, "named.jar")) +
        fileTree(File(directory, "libraries")) { include("*.jar") } + fileTree(File(directory, "mods")) { include("*.jar") }
    val loader = if (set.loader == neoforge.name) neoforge else fabric
    val loaderApi = configurations.create("loaderApi_${set.name}") { isTransitive = false }
    set.loaderApi.forEach { dependencies.add(loaderApi.name, it) }
    val compile = tasks.register<JavaCompile>("compileShims_${set.name}") {
        dependsOn(prepare)
        source("src/${set.name}/java")
        classpath = files(compileJavaStubs, compileLegacyCommon, versionTasks.getValue(loader)) + minecraftClasspath + loaderApi +
            files(tasks.named("compile${loader.name}Shared")) + shimTools
        compileTo("shims-${set.name}", loader.java)
    }
    tasks.register<JavaExec>("remapShims_${set.name}") {
        val output = layout.buildDirectory.file("shims/${set.name}.jar")
        val shared = tasks.named<JavaCompile>("compile${loader.name}Shared")
        dependsOn(compile, shared)
        inputs.files(compile, shared, weaverClasspath)
        outputs.file(output)
        javaLauncher.set(weaverLauncher)
        classpath = weaverClasspath
        mainClass.set("com.griefprevention.legacy.weaver.RemapClasses")
        maxHeapSize = "1g"
        doFirst {
            val arguments = mutableListOf(
                "--input", compile.get().destinationDirectory.get().asFile.absolutePath,
                "--output", output.get().asFile.absolutePath,
                "--names", File(directory, "names.tsv").absolutePath,
                "--classpath", shared.get().destinationDirectory.get().asFile.absolutePath
            )
            minecraftClasspath.forEach { arguments += listOf("--classpath", it.absolutePath) }
            args(arguments)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Adapters
// ---------------------------------------------------------------------------------------------

/** A range of releases served by one woven adapter, first and last included. */
class LegacyAdapter(
    val loader: Loader, val tag: String, val from: String, val to: String,
    val targetPackage: String, val mixinConfig: String, val output: String
)

fun fabricAdapter(tag: String, from: String, to: String) = LegacyAdapter(
    fabric, tag, from, to, "com/griefprevention/fabric/$tag", "griefprevention3d-$tag.mixins.json", "adapters/fabric-$tag.jar"
)

val neoforgeTag = "mc1_21_1"
val adapters = listOf(
    fabricAdapter("mc1_18_2", "1.18.2", "1.21.1"),
    fabricAdapter("mc1_16", "1.16", "1.18.1"),
    fabricAdapter("mc1_14", "1.14", "1.15.2"),
    LegacyAdapter(
        neoforge, neoforgeTag, "1.20.2", "1.21.1", "com/griefprevention/neoforge/$neoforgeTag",
        "griefprevention3d-neoforge-$neoforgeTag.mixins.json", "woven/neoforge-$neoforgeTag-intermediary.jar"
    )
)

// The mixin list is shared; the class that decides which of them apply is each loader's own.
val sharedMixins = mapOf(
    fabric to files(rootProject.file("platforms/fabric-common/src/main/resources/griefprevention3d.mixins.json")),
    neoforge to project(":neoforge-1.21.11").tasks.named("generateStandaloneMixinConfig").get().outputs.files.asFileTree
)

for (adapter in adapters) {
    val loader = adapter.loader
    tasks.register<JavaExec>("weave${loader.name}_${adapter.tag}") {
        group = "build"
        description = "Builds the ${loader.name} adapter for Minecraft ${adapter.from} through ${adapter.to}."
        val output = layout.buildDirectory.file(adapter.output)
        val base = tasks.named("remap${loader.name}Shared")
        // A set only matters to an adapter that runs on some release before the one it is named after.
        val shims = shimSets.filter {
            releaseNumber(it.before) > releaseNumber(adapter.from) && it.hasSources && (it.loader == null || it.loader == loader.name)
        }.map { tasks.named("remapShims_${it.name}") }
        val version = versionTasks.getValue(loader)
        val mixins = sharedMixins.getValue(loader)
        dependsOn(base, shims, compileLegacyCommon, version)
        inputs.files(base, shims, version, mixins, weaverClasspath)
        inputs.property("range", "${adapter.from}-${adapter.to}")
        outputs.file(output)
        javaLauncher.set(weaverLauncher)
        classpath = weaverClasspath
        mainClass.set("com.griefprevention.legacy.weaver.LegacyWeaver")
        maxHeapSize = "1g"
        doFirst {
            val arguments = mutableListOf(
                "--base", base.get().outputs.files.singleFile.absolutePath,
                "--shims", version.get().destinationDirectory.get().asFile.absolutePath,
                "--reference-mojang", referenceMojang.absolutePath,
                "--reference-intermediary", referenceIntermediary.singleFile.absolutePath,
                "--from", adapter.from,
                "--to", adapter.to,
                "--package", adapter.targetPackage,
                "--mixins", mixins.singleFile.absolutePath,
                "--mixins-output", adapter.mixinConfig,
                "--output", output.get().asFile.absolutePath
            )
            shims.forEach { arguments += listOf("--shims", it.get().outputs.files.singleFile.absolutePath) }
            args(arguments)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// NeoForge runs Minecraft under Mojang's names, which differ between releases
// ---------------------------------------------------------------------------------------------

// The last release before each change a shim set is named after, and the last one served.
val namedReleases = listOf("1.20.2", "1.20.4", "1.20.6", "1.21.1")
val namedIntermediary = namedReleases.associateWith { release ->
    configurations.create("intermediary${release.replace('.', '_')}") { isTransitive = false }.also {
        dependencies.add(it.name, "net.fabricmc:intermediary:$release:v2")
    }
}
fun mojangNames(release: String) = File(cacheRoot, "mojang-mappings/$release-server.txt")

val downloadMojangNames = tasks.register("downloadMojangNames") {
    group = "build"
    description = "Fetches Mojang's server mappings for ${namedReleases.joinToString()}."
    outputs.files(namedReleases.map(::mojangNames))
    // They never change once published, so they are fetched once into the Gradle cache.
    onlyIf { namedReleases.any { !mojangNames(it).isFile } }
    doLast {
        fun json(url: String) = URI(url).toURL().openStream().use { JsonSlurper().parse(it) } as Map<*, *>
        val versions = json("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json")["versions"] as List<*>
        for (release in namedReleases.filter { !mojangNames(it).isFile }) {
            val entry = versions.map { it as Map<*, *> }.single { it["id"] == release }
            val downloads = json(entry["url"] as String)["downloads"] as Map<*, *>
            val file = mojangNames(release)
            file.parentFile.mkdirs()
            val partial = File(file.parentFile, file.name + ".part")
            URI((downloads["server_mappings"] as Map<*, *>)["url"] as String).toURL().openStream().use {
                Files.copy(it, partial.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            Files.move(partial.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

tasks.register<JavaExec>("nameNeoForge_$neoforgeTag") {
    group = "build"
    description = "Gives the woven NeoForge adapter Mojang's names for the releases it serves."
    val woven = tasks.named("weaveNeoForge_$neoforgeTag")
    val output = layout.buildDirectory.file("adapters/neoforge-$neoforgeTag.jar")
    dependsOn(woven, downloadMojangNames)
    inputs.files(woven, namedIntermediary.values, weaverClasspath)
    outputs.file(output)
    javaLauncher.set(weaverLauncher)
    classpath = weaverClasspath
    mainClass.set("com.griefprevention.legacy.weaver.NameForReleases")
    maxHeapSize = "1g"
    doFirst {
        val arguments = mutableListOf(
            "--input", woven.get().outputs.files.singleFile.absolutePath,
            "--output", output.get().asFile.absolutePath
        )
        for ((release, intermediary) in namedIntermediary) {
            arguments += listOf(
                "--release", release,
                "--mojang", mojangNames(release).absolutePath,
                "--intermediary", intermediary.singleFile.absolutePath
            )
        }
        args(arguments)
    }
}

tasks.named("jar") {
    enabled = false
}
