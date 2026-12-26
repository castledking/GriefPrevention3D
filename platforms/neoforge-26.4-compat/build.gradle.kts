plugins { java }

group = rootProject.group
version = rootProject.version
java.toolchain.languageVersion.set(JavaLanguageVersion.of(25))
tasks.compileJava { options.release.set(21) }

// The companion and the optional standalone experiment use the same filter
// mixin, but neither is a dependency of any public artifact.
val versions = mapOf(
    "version" to project.version.toString(),
    "neoforgeRange" to "[26.4.0.4-beta],[26.4.0.34-beta],[26.4.1.5-beta]",
    "minecraftRange" to "[26.4],[26.4.1]"
)
val neo = evaluationDependsOn(":neoforge-26.1")
sourceSets.main {
    compileClasspath += neo.extensions.getByType<SourceSetContainer>()["main"].compileClasspath
}
tasks.processResources {
    inputs.properties(versions)
    filesMatching("META-INF/neoforge.mods.toml") { expand(versions) }
}
tasks.jar {
    archiveBaseName.set("GriefPrevention3D-NeoForge-LoginCompat-26.4")
    destinationDirectory.set(layout.buildDirectory.dir("experimental"))
}

// Reuse the 26.x adapter and its own bootstrap index. Like the Quilt build,
// include the messages and FastStats classes needed by the runtime verifier.
val adapterJar = neo.tasks.named<Jar>("jar").flatMap { it.archiveFile }
val metrics = rootProject.configurations.getByName("faststatsRuntime")
val standaloneJar by tasks.registering(Jar::class) {
    archiveBaseName.set("GriefPrevention3D-NeoForge-26.4-LoginCompat")
    destinationDirectory.set(layout.buildDirectory.dir("standalone"))
    inputs.properties(versions)
    from(adapterJar.map { zipTree(it) }) {
        exclude("META-INF/MANIFEST.MF", "META-INF/neoforge.mods.toml")
    }
    from(sourceSets.main.get().output) {
        include("gp3d-neocompat.mixins.json", "com/griefprevention/neocompat/mixin/**")
    }
    from(rootProject.tasks.named("processResources")) { include("alias.yml", "messages*.yml") }
    dependsOn(metrics)
    from({ metrics.map(::zipTree) }) {
        include("dev/faststats/**", "META-INF/faststats.properties")
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    }
    from(rootProject.file("platforms/neoforge-loader/src/main/resources")) {
        include("META-INF/neoforge.mods.toml")
        val protection = neo.extra["neoforgeStandaloneMixinConfig"] as String
        inputs.property("protectionMixins", protection)
        // Loading the companion as well would register the same mixin twice.
        expand(versions + ("mixinsBlock" to """
            [[mixins]]
            config="$protection"

            [[mixins]]
            config="gp3d-neocompat.mixins.json"

            [[dependencies.griefprevention3d]]
            modId="gp3d_neocompat"
            type="incompatible"
            versionRange="[0,)"
            ordering="NONE"
            side="SERVER"
        """.trimIndent()))
    }
}

val verifyLoginJars by tasks.registering(Exec::class) {
    group = "verification"
    val companion = tasks.jar.flatMap { it.archiveFile }
    val standalone = standaloneJar.flatMap { it.archiveFile }
    inputs.files(adapterJar, companion, standalone, file("verify.py"))
    doFirst {
        commandLine("python3", "-B", "verify.py", adapterJar.get().asFile, companion.get().asFile, standalone.get().asFile)
    }
}
tasks.check { dependsOn(verifyLoginJars) }
