plugins { java }

group = rootProject.group
version = rootProject.version
repositories { mavenCentral() }

// The adapter is the Bukkit plugin itself. ASM and the conversion tool stay on the build host.
val tool = sourceSets.create("tool")
dependencies { add(tool.implementationConfigurationName, "org.ow2.asm:asm-tree:9.8") }
tasks.compileJava { options.release.set(8) }
val bukkit = rootProject.tasks.named<Jar>("jar").flatMap { it.archiveFile }
val converted = layout.buildDirectory.dir("thermos-classes")
val adaptPlugin by tasks.registering(JavaExec::class) {
    inputs.file(bukkit)
    outputs.dir(converted)
    classpath = tool.runtimeClasspath
    mainClass.set("com.griefprevention.thermos.AdaptPlugin")
    doFirst {
        project.delete(converted)
        args(bukkit.get().asFile, converted.get().asFile)
    }
}
tasks.jar {
    archiveBaseName.set("GriefPrevention3D-Thermos-1.7.10")
    from(adaptPlugin)
    from({ zipTree(bukkit) }) {
        exclude("**/*.class", "META-INF/MANIFEST.MF", "META-INF/versions/**")
    }
}
