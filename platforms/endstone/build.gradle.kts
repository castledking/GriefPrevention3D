plugins {
    java
    id("com.gradleup.shadow")
}

group = rootProject.group
version = rootProject.version
repositories { mavenCentral() }

dependencies {
    implementation(project(":legacy-common"))
    implementation("com.google.code.gson:gson:2.13.2")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(17)
}

tasks.shadowJar {
    archiveFileName.set("claims.jar")
    manifest.attributes["Main-Class"] = "com.griefprevention.endstone.BedrockClaims"
    exclude("META-INF/versions/**", "module-info.class")
}

val python = providers.gradleProperty("endstonePython").orElse("python3")
val packageDir = layout.buildDirectory.dir("python")
val dist = layout.buildDirectory.dir("dist")
val prepareWheel by tasks.registering(Sync::class) {
    into(packageDir)
    from("src/main/python") { exclude("**/__pycache__/**") }
    from("pyproject.toml") { expand("version" to project.version.toString()) }
    from(tasks.shadowJar) { into("endstone_griefprevention3d") }
    from(rootProject.file("LICENSE.txt"))
}

val wheel by tasks.registering(Exec::class) {
    group = "distribution"
    description = "Build the experimental Endstone plugin with a private GP3D claim engine."
    dependsOn(prepareWheel)
    inputs.files(prepareWheel)
    outputs.dir(dist)
    workingDir(packageDir)
    environment("SOURCE_DATE_EPOCH", "1704067200")
    commandLine(python.get(), "-m", "build", "--wheel", "--no-isolation", "--outdir", dist.get().asFile)
}

val testWheel by tasks.registering(Exec::class) {
    group = "verification"
    dependsOn(wheel)
    environment("GP3D_WHEEL", dist.get().file("endstone_griefprevention3d-${project.version}-py3-none-any.whl").asFile)
    commandLine(python.get(), "-B", "-m", "unittest", "discover", "-s", "tests", "-v")
}
tasks.check { dependsOn(testWheel) }
tasks.assemble { dependsOn(wheel) }
