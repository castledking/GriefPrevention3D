import org.gradle.api.attributes.java.TargetJvmVersion
import org.gradle.api.tasks.testing.logging.TestExceptionFormat

plugins {
    java
    `maven-publish`
    eclipse
}

group = "com.griefprevention"
version = providers.gradleProperty("version").get()

val minecraftVersion = providers.gradleProperty("minecraftVersion").get()
val paperMinecraftVersion = providers.gradleProperty("paperMinecraftVersion").get()
val legacyBukkitVersion = providers.gradleProperty("legacyBukkitVersion").get()
val targetJavaVersion = providers.gradleProperty("targetJavaVersion").get().toInt()
val legacyTargetJavaVersion = providers.gradleProperty("legacyTargetJavaVersion").get().toInt()
val gpFlagsRepo = providers.gradleProperty("gpFlagsRepo")
    .orElse("/mnt/storage/repos/GPFlags")
val gpExpansionRepo = providers.gradleProperty("gpExpansionRepo")
    .orElse("/mnt/storage/repos/GPExpansion")
val coreProject = project(":gp3d-core")

// The universal jar carries many adapters and hosts cap its size, so classes leave out the names of
// local variables. Source files and line numbers stay, which is what stack traces need.
allprojects {
    tasks.withType<JavaCompile>().configureEach {
        options.debugOptions.debugLevel = "source,lines"
    }
}

val shadedCore by configurations.creating {
    isCanBeResolved = true
    isCanBeConsumed = false
}

repositories {
    mavenCentral()
    maven("https://maven.fabricmc.net/")
    maven("https://hub.spigotmc.org/nexus/content/repositories/snapshots/")
    exclusiveContent {
        forRepository {
            maven("https://repo.papermc.io/repository/maven-public/") {
                name = "PaperApiSnapshotPom"
                // Paper serves this snapshot's POM and JAR even when its Gradle module metadata is unavailable.
                metadataSources {
                    mavenPom()
                    ignoreGradleMetadataRedirection()
                }
            }
        }
        filter {
            includeVersion("io.papermc.paper", "paper-api", "$paperMinecraftVersion-R0.1-SNAPSHOT")
        }
    }
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.faststats.dev/releases/")
    // Resolve the compile-only PlaceholderAPI jar, and one Fabric API to check against, from their Modrinth releases.
    exclusiveContent {
        forRepository { maven("https://api.modrinth.com/maven") }
        filter {
            includeModule("maven.modrinth", "placeholderapi")
            includeModule("maven.modrinth", "fabric-api")
        }
    }
    maven("https://jitpack.io")
    maven("https://repo.codemc.org/repository/maven-public")
    maven("https://repo.purpurmc.org/snapshots")
    maven("https://mvn.lumine.io/repository/maven-public/")
    maven("https://s01.oss.sonatype.org/content/repositories/snapshots")
    // GPExpansion's optional map integrations, for the addon compatibility check only.
    maven("https://repo.bluecolored.de/releases/") {
        content { includeGroup("de.bluecolored") }
    }
    maven("https://repo.mikeprimm.com/") {
        content { includeGroup("us.dynmap") }
    }
}

java {
    val javaVersion = JavaVersion.toVersion(targetJavaVersion)
    sourceCompatibility = javaVersion
    targetCompatibility = javaVersion
}

val paperApi by configurations.creating {
    isCanBeResolved = true
    isCanBeConsumed = false
}

val gpFlagsCompatCompileClasspath by configurations.creating {
    isCanBeResolved = true
    isCanBeConsumed = false
}

val gpExpansionCompatCompileClasspath by configurations.creating {
    isCanBeResolved = true
    isCanBeConsumed = false
}

eclipse {
    classpath {
        plusConfigurations.add(paperApi)
        containers.clear()
        containers.add("org.eclipse.jdt.launching.JRE_CONTAINER/org.eclipse.jdt.internal.debug.ui.launcher.StandardVMType/JavaSE-21")
    }
    jdt {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
        javaRuntimeName = "JavaSE-21"
    }
}

sourceSets {
    val main by getting

    create("compatLegacy") {
        java.srcDir("src/compat/legacy/java")
        resources.srcDir("src/compat/legacy/resources")
        compileClasspath += main.output
        runtimeClasspath += output + compileClasspath
    }

    create("compatModern") {
        java.srcDir("src/compat/modern/java")
        resources.srcDir("src/compat/modern/resources")
        compileClasspath += main.output + main.compileClasspath
        runtimeClasspath += output + compileClasspath
    }
}

configurations {
    named("compatModernCompileOnly") {
        extendsFrom(compileOnly.get())
    }
}

// FastStats core/config, shaded once into the plugin and universal jars. Gson and the annotation
// libraries stay compile/runtime-provided by the platform (Paper, Fabric and NeoForge all bundle
// Gson), so they are excluded from this resolution.
val faststatsRuntime by configurations.creating {
    isCanBeConsumed = false
    // The FastStats artifacts are compiled for Java 17 while this project targets Java 8; the
    // shading resolution only copies their class files, it does not compile against them.
    attributes {
        // TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, spelled out for Gradle 9's script classpath.
        attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 17)
    }
    exclude(group = "com.google.code.gson")
    exclude(group = "org.jspecify")
    exclude(group = "org.jetbrains")
}

dependencies {
    implementation(coreProject)
    shadedCore(project(path = ":gp3d-core", configuration = "shadowRuntimeElements"))
    compileOnly("org.spigotmc:spigot-api:$minecraftVersion-R0.1-SNAPSHOT")
    paperApi("io.papermc.paper:paper-api:$paperMinecraftVersion-R0.1-SNAPSHOT")
    compileOnly("org.jetbrains:annotations:26.0.2")
    compileOnly("com.github.MilkBowl:VaultAPI:1.7.1")
    compileOnly("maven.modrinth:placeholderapi:2.11.6")

    add("compatLegacyCompileOnly", "org.bukkit:bukkit:$legacyBukkitVersion-R0.1-SNAPSHOT")
    add("compatModernCompileOnly", "dev.faststats.metrics:core:0.33.0")
    add("compatModernCompileOnly", "dev.faststats.metrics:config:0.33.0")
    add("compatModernCompileOnly", "com.google.code.gson:gson:2.15.0")
    add("faststatsRuntime", "dev.faststats.metrics:core:0.33.0")
    add("faststatsRuntime", "dev.faststats.metrics:config:0.33.0")
    add("compatLegacyCompileOnly", "org.jetbrains:annotations:26.0.2")

    testImplementation("org.spigotmc:spigot-api:$minecraftVersion-R0.1-SNAPSHOT")
    testImplementation("org.junit.jupiter:junit-jupiter:5.12.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.12.1")
    testImplementation("org.mockito:mockito-junit-jupiter:5.16.0")
    testImplementation("org.mockito:mockito-inline:5.2.0")
    testImplementation("org.jetbrains:annotations:26.0.2")
    testRuntimeOnly("com.h2database:h2:2.2.224")

    gpFlagsCompatCompileClasspath("org.purpurmc.purpur:purpur-api:1.21.11-R0.1-SNAPSHOT")
    gpFlagsCompatCompileClasspath("com.gmail.nossr50.mcMMO:mcMMO:2.1.227") {
        exclude(group = "com.sk89q.worldguard", module = "worldguard-core")
        exclude(group = "com.sk89q.worldguard", module = "worldguard-legacy")
    }
    gpFlagsCompatCompileClasspath("org.jetbrains:annotations:24.1.0")
    gpFlagsCompatCompileClasspath("com.github.MilkBowl:VaultAPI:1.7.1") {
        exclude(group = "org.bukkit", module = "bukkit")
    }
    gpFlagsCompatCompileClasspath("io.lumine:Mythic-Dist:5.6.2")
    gpFlagsCompatCompileClasspath("org.apache.maven:maven-artifact:3.9.8")
    gpFlagsCompatCompileClasspath("com.github.PlaceholderAPI:PlaceholderAPI:2.11.5")
    gpFlagsCompatCompileClasspath("org.bstats:bstats-bukkit:3.0.2")

    gpExpansionCompatCompileClasspath("io.papermc.paper:paper-api:26.1.2.build.18-alpha")
    gpExpansionCompatCompileClasspath("com.github.MilkBowl:VaultAPI:1.7") {
        exclude(group = "org.bukkit", module = "bukkit")
    }
    gpExpansionCompatCompileClasspath("net.kyori:adventure-text-minimessage:5.2.0")
    gpExpansionCompatCompileClasspath("net.kyori:adventure-text-serializer-legacy:5.2.0")
    gpExpansionCompatCompileClasspath("net.kyori:adventure-text-serializer-plain:5.2.0")
    gpExpansionCompatCompileClasspath("maven.modrinth:placeholderapi:2.11.6")
    gpExpansionCompatCompileClasspath("commons-lang:commons-lang:2.6")
    gpExpansionCompatCompileClasspath("org.jetbrains:annotations:26.0.2")
    // GPExpansion's optional BlueMap and Dynmap markers, as its pom.xml declares them.
    gpExpansionCompatCompileClasspath("de.bluecolored:bluemap-api:2.8.0")
    gpExpansionCompatCompileClasspath("us.dynmap:DynmapCoreAPI:3.8")
    gpExpansionCompatCompileClasspath("us.dynmap:dynmap-api:3.8")
}

tasks {
    withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.release.set(targetJavaVersion)
    }

    named<JavaCompile>("compileCompatLegacyJava") {
        options.release.set(legacyTargetJavaVersion)
        options.compilerArgs.add("-Xlint:-options")
    }

    processResources {
        inputs.property("version", project.version.toString())
        filesMatching("plugin.yml") {
            expand("project" to mapOf("version" to project.version.toString()))
        }

        // FastStats token, injected at build time so forks don't report to GP3D's project:
        // FASTSTATS_TOKEN env (CI secret), -Pfaststats.token, or the git-ignored faststats.token file.
        val faststatsToken = providers.environmentVariable("FASTSTATS_TOKEN")
            .orElse(providers.gradleProperty("faststats.token"))
            .orElse(providers.fileContents(layout.projectDirectory.file("faststats.token")).asText.map { it.trim() })
            .orElse("")
        inputs.property("faststatsToken", faststatsToken)
        doLast {
            val tokenFile = destinationDir.resolve("META-INF/faststats/GriefPrevention3D.token")
            tokenFile.parentFile.mkdirs()
            tokenFile.writeText(faststatsToken.get())
        }
    }

    jar {
        archiveBaseName.set(project.name)
        archiveVersion.set("")
        dependsOn(coreProject.tasks.named("shadowJar"))
        from({ shadedCore.map(::zipTree) })
        from({ faststatsRuntime.map(::zipTree) }) {
            duplicatesStrategy = DuplicatesStrategy.EXCLUDE
            exclude("module-info.class")
            exclude("META-INF/*.SF", "META-INF/*.RSA", "META-INF/*.DSA")
        }
        from(sourceSets["compatLegacy"].output)
        from(sourceSets["compatModern"].output)
    }

    test {
        useJUnitPlatform()
        jvmArgs("-Xshare:off", "-Dnet.bytebuddy.experimental=true")
        testLogging {
            exceptionFormat = TestExceptionFormat.FULL
        }
    }

    val checkPomVersion by registering {
        group = "verification"
        description = "Fails if pom.xml and Gradle project versions drift apart."

        inputs.file("pom.xml")
        inputs.property("gradleVersion", project.version.toString())

        doLast {
            val document = javax.xml.parsers.DocumentBuilderFactory.newInstance()
                .newDocumentBuilder()
                .parse(file("pom.xml"))
            val projectNode = document.documentElement
            val children = projectNode.childNodes
            var pomVersion: String? = null

            for (index in 0 until children.length) {
                val child = children.item(index)
                if (child.nodeType == org.w3c.dom.Node.ELEMENT_NODE && child.nodeName == "version") {
                    pomVersion = child.textContent.trim()
                    break
                }
            }

            val gradleVersion = project.version.toString()
            if (pomVersion == null) {
                throw GradleException("pom.xml does not declare a project <version>.")
            }
            if (pomVersion != gradleVersion) {
                throw GradleException(
                    "pom.xml version $pomVersion does not match Gradle version $gradleVersion."
                )
            }
        }
    }

    named("check") {
        dependsOn(checkPomVersion)
    }

    val compileGpFlagsCompatibility by registering(JavaCompile::class) {
        group = "verification"
        description = "Compiles GPFlags against this checkout's Bukkit-facing API."

        val repoDir = file(gpFlagsRepo.get())
        val sourceDir = repoDir.resolve("src/main/java")

        onlyIf {
            if (!sourceDir.isDirectory) {
                logger.lifecycle("Skipping GPFlags compatibility check; source directory not found: $sourceDir")
                false
            } else {
                true
            }
        }

        dependsOn(jar)
        source(sourceDir)
        source("src/addonCompatibility/stubs/java")
        include("**/*.java")
        destinationDirectory.set(layout.buildDirectory.dir("compat-check/gpflags/classes"))
        classpath = files(jar.flatMap { it.archiveFile }) + gpFlagsCompatCompileClasspath
        options.encoding = "UTF-8"
        // GPFlags 5.14 uses String.isBlank(). This only sets the addon compile check.
        options.release.set(11)
    }

    val compileGpExpansionCompatibility by registering(JavaCompile::class) {
        group = "verification"
        description = "Compiles GPExpansion against this checkout's Bukkit-facing API."

        val repoDir = file(gpExpansionRepo.get())
        val sourceDir = repoDir.resolve("src/main/java")

        onlyIf {
            if (!sourceDir.isDirectory) {
                logger.lifecycle("Skipping GPExpansion compatibility check; source directory not found: $sourceDir")
                false
            } else {
                true
            }
        }

        dependsOn(jar)
        source(sourceDir)
        include("**/*.java")
        destinationDirectory.set(layout.buildDirectory.dir("compat-check/gpexpansion/classes"))
        classpath = files(jar.flatMap { it.archiveFile }) + gpExpansionCompatCompileClasspath
        // Paper 26.1.2 ships Java 25 classes. Keep the addon's Java 21 target
        // even when the Gradle daemon itself runs on JDK 21.
        javaCompiler.set(project.extensions.getByType<JavaToolchainService>().compilerFor {
            languageVersion.set(JavaLanguageVersion.of(25))
        })
        options.encoding = "UTF-8"
        options.release.set(21)
    }

    register("checkAddonCompatibility") {
        group = "verification"
        description = "Runs local addon compatibility checks for maintained GP3D addons."
        dependsOn(compileGpFlagsCompatibility, compileGpExpansionCompatibility)
    }

    val checkWorldHeightCompatUsage by registering {
        group = "verification"
        description = "Ensures direct Bukkit world-height calls stay isolated to the compat layer."

        doLast {
            val allowedFiles = setOf(
                file("src/main/java/com/griefprevention/compat/WorldHeightCompatProvider.java").canonicalFile,
                file("src/compat/legacy/java/com/griefprevention/compat/legacy/LegacyWorldHeightCompat.java").canonicalFile,
                file("src/compat/modern/java/com/griefprevention/compat/modern/ModernWorldHeightCompat.java").canonicalFile
            )
            val sourceFiles = files(
                fileTree("src/main/java") { include("**/*.java") },
                fileTree("src/compat") { include("**/*.java") }
            )

            val violations = sourceFiles.files
                .filter { it.isFile && it.canonicalFile !in allowedFiles }
                .flatMap { sourceFile ->
                    sourceFile.readLines().mapIndexedNotNull { index, line ->
                        if (line.contains(".getMinHeight(") || line.contains(".getMaxHeight(")) {
                            "${sourceFile.relativeTo(projectDir)}:${index + 1}: ${line.trim()}"
                        } else {
                            null
                        }
                    }
                }

            if (violations.isNotEmpty()) {
                throw GradleException(
                    "Use GriefPrevention.getWorldMinY/getWorldMaxY instead of direct Bukkit world-height calls:\n" +
                        violations.joinToString("\n")
                )
            }
        }
    }

    val checkLegacyClassLoading by registering(JavaExec::class) {
        group = "verification"
        description = "Initializes key plugin classes with only legacy Bukkit on the runtime classpath."
        dependsOn(named("classes"), named("compatLegacyClasses"), coreProject.tasks.named("classes"))
        classpath = sourceSets["compatLegacy"].runtimeClasspath + files(coreProject.layout.buildDirectory.dir("classes/java/main"))
        mainClass.set("com.griefprevention.compat.legacy.LegacyClassLoadingCheck")
        args(
            "me.ryanhamshire.GriefPrevention.GriefPrevention",
            "me.ryanhamshire.GriefPrevention.BlockEventHandler",
            "me.ryanhamshire.GriefPrevention.BlockPlaceClimbProtection",
            "com.griefprevention.compat.BlockCollisionCompat#collision-boxes",
            "me.ryanhamshire.GriefPrevention.EntityEventHandler",
            "me.ryanhamshire.GriefPrevention.EntityDamageHandler",
            "me.ryanhamshire.GriefPrevention.PlayerEventHandler",
            "me.ryanhamshire.GriefPrevention.PlayerEventHandler#construct",
            "me.ryanhamshire.GriefPrevention.RestoreNatureProcessingTask#restore-nature-biome",
            "com.griefprevention.protection.InteractionProtectionHandler",
            "com.griefprevention.metrics.Metrics",
            "com.griefprevention.metrics.MetricsHandler"
        )
    }

    register("checkLegacyCompatibility") {
        group = "verification"
        description = "Compiles legacy-server compatibility sources with the configured legacy Java target."
        dependsOn(named("compileCompatLegacyJava"), checkWorldHeightCompatUsage, checkLegacyClassLoading)
    }
}

sourceSets {
    named("main") {
        compileClasspath += paperApi
    }
    named("test") {
        compileClasspath += paperApi
    }
    named("compatModern") {
        compileClasspath += paperApi
        runtimeClasspath += paperApi
    }
}

// The modern compat sources compile against FastStats' Java 17 artifacts (loaded reflectively at
// runtime only), so this classpath resolves as a Java 17 consumer even though the project's
// bytecode target is Java 8.
configurations.named("compatModernCompileClasspath") {
    attributes {
        attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 17)
    }
}

apply(from = "platforms/bukkit-1.7.10/verification.gradle.kts")
if (findProject(":historical-fabric") != null) {
    // Preserve one Bukkit entry point and one copy of the core. The two older event
    // implementations share tools and storage, but compile against incompatible APIs.
    val earlyBukkitPayload by configurations.creating {
        isCanBeConsumed = false
        isTransitive = false
    }
    dependencies.add(earlyBukkitPayload.name, dependencies.project(mapOf("path" to ":poseidon", "configuration" to "runtimeElements")))
    val classicBukkit = sourceSets.create("classicBukkit") {
        java.srcDir("platforms/poseidon/src/classic/java")
        compileClasspath += earlyBukkitPayload
    }
    dependencies.add(classicBukkit.compileOnlyConfigurationName, "org.bukkit:bukkit:$legacyBukkitVersion-R0.1-SNAPSHOT")
    // Layer the release download over the checked Bukkit split. Keep the modern Maven
    // artifact, the Thermos converter and the multi-loader reference archive isolated.
    val releaseBukkitJar by tasks.registering(Jar::class) {
        archiveFileName.set("GriefPrevention3D.jar")
        destinationDirectory.set(layout.buildDirectory.dir("combined-bukkit"))
        duplicatesStrategy = DuplicatesStrategy.FAIL
        from(tasks.jar.flatMap { it.archiveFile }.map { zipTree(it.asFile) }) {
            exclude("META-INF/MANIFEST.MF")
        }
        from(classicBukkit.output)
        dependsOn(earlyBukkitPayload)
        from({ earlyBukkitPayload.map(::zipTree) }) {
            include("com/griefprevention/poseidon/**", "com/griefprevention/legacy/**",
                "gp3d-locales.txt", "gp3d-legacy.properties", "legacy-messages.yml", "beta-config.yml", "Lang/**")
            exclude("com/griefprevention/poseidon/PoseidonPlugin.class")
        }
    }

    tasks.register<Exec>("checkLegacyPlatforms") {
        group = "verification"
        description = "Test shared legacy behavior and verify isolated server artifacts and candidate metadata."
        dependsOn(":legacy-common:check", ":poseidon:check", ":poseidon:jar", ":historical-fabric:assemble",
            ":forge-1.7.10:jar", ":forge-1.7.10:crucibleJar", ":thermos:jar",
            ":forge-1.7.10:probeJar", ":forge-1.7.10:hybridProbeJar", ":forge-1.7.10-compat:check")
        commandLine("python3", "-B", "platforms/legacy-tests/artifacts.py", project.version.toString())
    }
    if (findProject(":quilt-26.4") != null) {
        tasks.register<Exec>("stageReleaseAssets") {
            group = "distribution"
            description = "Stage checked server JARs and offline Modrinth metadata for CASTLEDCODEX."
            dependsOn("checkPomVersion", "checkSplitJars", "checkLegacyPlatforms", releaseBukkitJar,
                ":historical-fabric:checkRangedOrnithe", ":quilt-26.4:checkRangedQuilt")
            commandLine("python3", "-B", "platforms/legacy-tests/release_assets.py", project.version.toString())
        }
    }
    tasks.register("checkLegacyServers") {
        group = "verification"
        description = "Run the loopback Poseidon, historical loader and Forge suites with -PlegacyEula=..."
        dependsOn("checkLegacyPlatforms", ":poseidon:smokeMergedBukkit", ":historical-fabric:checkHistoricalServers",
            ":forge-1.7.10:checkForgeServer", ":forge-1.7.10:checkForgeTools")
    }
}

// The Fabric modules are left out of JitPack builds; everything universal-jar related lives with them.
if (findProject(":fabric-1.21.11") != null) {
    apply(from = "platforms/fabric-universal.gradle.kts")
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            artifact(tasks.named<Jar>("jar").flatMap { it.archiveFile })
            groupId = project.group.toString()
            artifactId = project.name
            version = project.version.toString()
        }
    }
}
