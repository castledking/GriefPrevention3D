import java.util.zip.ZipFile

plugins { java }

group = rootProject.group
version = rootProject.version
java.toolchain.languageVersion.set(JavaLanguageVersion.of(25))
tasks.compileJava { options.release.set(21) }

// Compile against the existing 26.x NeoForge API. Do not package the adapter,
// GP3D or any loader classes. This test companion has no downstream consumers.
val neo = evaluationDependsOn(":neoforge-26.1")
sourceSets.main {
    compileClasspath += neo.extensions.getByType<SourceSetContainer>()["main"].compileClasspath
}
tasks.processResources {
    inputs.property("version", project.version.toString())
    filesMatching("META-INF/neoforge.mods.toml") { expand("version" to project.version) }
}
tasks.jar {
    archiveBaseName.set("GriefPrevention3D-NeoForge-LoginCompat-26.4")
    destinationDirectory.set(layout.buildDirectory.dir("experimental"))
}

// Keep this narrowly scoped diagnostic separate from the production mod.
val verifyCompanion by tasks.registering {
    group = "verification"
    val archive = tasks.jar.flatMap { it.archiveFile }
    inputs.file(archive)
    doLast {
        val jar = archive.get().asFile
        check(jar.length() < 5_000_000)
        ZipFile(jar).use { zip ->
            val files = zip.entries().asSequence().filterNot { it.isDirectory }.map { it.name }.toList()
            check(files.sorted() == listOf(
                "META-INF/MANIFEST.MF",
                "META-INF/neoforge.mods.toml",
                "com/griefprevention/neocompat/NeoCompatibility.class",
                "com/griefprevention/neocompat/mixin/FilterRegistrationMixin.class",
                "gp3d-neocompat.mixins.json"
            )) { "Unexpected login companion contents: $files" }
            val metadata = zip.getInputStream(zip.getEntry("META-INF/neoforge.mods.toml"))
                .bufferedReader().use { it.readText() }
            val ranges = metadata.lineSequence().filter { it.startsWith("versionRange") }.toList()
            check(ranges == listOf(
                """versionRange="[26.4.0.4-beta],[26.4.0.34-beta],[26.4.1.5-beta]"""",
                """versionRange="[26.4],[26.4.1]""""
            )) { "Reverify loader compatibility before changing the allowlist" }
        }
    }
}
tasks.check { dependsOn(verifyCompanion) }
