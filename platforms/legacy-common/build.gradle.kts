plugins {
    `java-library`
    id("com.gradleup.shadow")
}

group = rootProject.group
version = rootProject.version
repositories { mavenCentral() }

java {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
}

dependencies {
    api(project(":gp3d-core"))
    compileOnly("org.yaml:snakeyaml:2.6") // runtime comes from the shaded core
    testImplementation("org.junit.jupiter:junit-jupiter:5.12.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.12.1")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(8)
}
tasks.processResources {
    val languages = rootProject.fileTree("src/main/resources") { include("messages_*.yml") }
    from(languages) { into("Lang") }
    filesMatching("gp3d-locales.txt") {
        expand("locales" to languages.files.map { it.name }.sorted().joinToString("\n"))
    }
}
tasks.test { useJUnitPlatform() }
tasks.shadowJar {
    relocate("org.yaml.snakeyaml", "com.griefprevention.internal.lib.snakeyaml")
    exclude("META-INF/versions/**", "module-info.class")
}

tasks.register<JavaExec>("migrateIdentities") {
    group = "application"
    description = "Export a stopped name-mode store to a new UUID-mode directory. Pass --args='source destination mapping'."
    workingDir = rootProject.projectDir
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.griefprevention.legacy.IdentityMigration")
}
