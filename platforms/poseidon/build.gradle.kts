plugins { java }

group = rootProject.group
version = rootProject.version

repositories {
    exclusiveContent {
        forRepository {
            maven("https://repository.johnymuffin.com/repository/maven-public/") {
                metadataSources { artifact() }
            }
        }
        filter { includeModule("com.legacyminecraft.poseidon", "poseidon-craftbukkit") }
    }
    mavenCentral()
}

// The published shaded server is the compile-time API. Its POM includes a local ModLoaderMP jar.
val poseidon = "com.legacyminecraft.poseidon:poseidon-craftbukkit:1.1.12-261108-0541-6943873"
val legacyPayload by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}

dependencies {
    legacyPayload(project(path = ":legacy-common", configuration = "shadowRuntimeElements"))
    // Compile and test with the same relocated SnakeYAML as the plugin. Beta Bukkit ships its own 1.x.
    implementation(files(legacyPayload))
    compileOnly(poseidon) { isTransitive = false }
    testImplementation(poseidon) { isTransitive = false }
    testImplementation("org.junit.jupiter:junit-jupiter:5.12.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.12.1")
}

java {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
}
tasks.withType<JavaCompile>().configureEach {
    options.release.set(8)
    options.encoding = "UTF-8"
}
tasks.processResources {
    inputs.property("version", project.version.toString())
    filesMatching("plugin.yml") { expand("version" to project.version.toString()) }
    val languages = rootProject.fileTree("src/main/resources") { include("messages_*.yml") }
    from(languages) { into("Lang") }
    filesMatching("gp3d-locales.txt") {
        expand("locales" to languages.files.map { it.name }.sorted().joinToString("\n"))
    }
}
tasks.jar {
    archiveFileName.set("GriefPrevention3D-Poseidon-b1.7.3.jar")
    dependsOn(legacyPayload)
    from({ legacyPayload.map(::zipTree) }) { exclude("META-INF/MANIFEST.MF") }
}
tasks.test { useJUnitPlatform() }

// Opt-in, never part of the publication. The probe modifies only a fresh, loopback-only test world.
val fixture by tasks.registering(Jar::class) {
    archiveFileName.set("fixture.jar")
    destinationDirectory.set(layout.buildDirectory.dir("smoke"))
    from(sourceSets["test"].output) { include("**/BetaFixture*.class") }
    from("src/smoke/plugin.yml")
}

tasks.register<JavaExec>("smokePoseidon") {
    group = "verification"
    description = "Exercises two protocol 14 clients, persistence and an incompatible identity restart over loopback."
    dependsOn(tasks.jar, fixture)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.griefprevention.poseidon.BetaSmoke")
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(8)) })
    val output = layout.buildDirectory.dir("smoke")
    val server = providers.gradleProperty("poseidonServerJar")
    val java = providers.gradleProperty("poseidonJava")
    val reject = providers.gradleProperty("poseidonRejectProtocol")
    doFirst {
        if (reject.isPresent) {
            require(server.isPresent && reject.get() in listOf("14", "17")) {
                "Negative controls need an explicit poseidonServerJar and protocol 14 or 17"
            }
            systemProperty("gp3d.test.rejectProtocol", reject.get())
        }
        args(output.get().asFile, tasks.jar.get().archiveFile.get().asFile, fixture.get().archiveFile.get().asFile,
            server.getOrElse(""), java.getOrElse(""))
    }
}
