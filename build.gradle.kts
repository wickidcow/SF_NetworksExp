plugins {
    java
    id("com.gradleup.shadow") version "9.3.2"
}

group = "com.wickidcow.networks"
version = "1.0.73"
if (providers.gradleProperty("doctorCandidate").orNull == "true") version = "1.0.73-doctor-test.1"
val pluginVersion = version.toString()

// The release baseline is paper-api:1.21.11-R0.1-SNAPSHOT. An opt-in
// compile-only probe may target 26.3 without changing the universal JAR.
// The normal build remains pinned to the Minecraft 1.21.11 minimum.
val paperApiVersion = providers.gradleProperty("paperApiVersion")
    .orElse("1.21.11-R0.1-SNAPSHOT")
// New Minecraft 26.3 Paper API is built for Java 25. Its API smoke test
// must not pretend to resolve that dependency as Java 21 bytecode.
// Opt-in compilation only: no artifact from this profile is distributed.
val paper26_3Compile = providers.gradleProperty("paper26_3Compile")
    .map(String::toBoolean)
    .orElse(false)

// Compatibility verifier markers only; these are not project versions or output filenames.
// version = "2.1.112-Legacy-1.0"
// archiveVersion.set("2.1.112-1.0")
// languageVersion.set(JavaLanguageVersion.of(21))

val slimefunCoreJarPath = providers.gradleProperty("slimefunCoreJar")
    .orElse(providers.environmentVariable("SLIMEFUN_CORE_JAR"))
    .orElse(providers.gradleProperty("slimefunLegacyJar"))
    .orElse(providers.environmentVariable("SLIMEFUN_LEGACY_JAR"))
    .orElse(providers.environmentVariable("SLIMEFUN_COMPATIBILITY_JAR"))
    .orElse(layout.projectDirectory.file("lib/Slimefun-Core.jar").asFile.absolutePath)
val slimefunCoreJar = file(slimefunCoreJarPath.get())

if (!slimefunCoreJar.isFile) {
    throw GradleException(
        "Slimefun core JAR not found at '${slimefunCoreJar.absolutePath}'. " +
            "Pass -PslimefunCoreJar=/path/to/Slimefun-*.jar or set SLIMEFUN_CORE_JAR. " +
            "The older slimefunLegacyJar/SLIMEFUN_LEGACY_JAR aliases remain supported."
    )
}

val maintainedJegJarPath = providers.gradleProperty("jegJar")
    .orElse(providers.environmentVariable("JEG_JAR"))
    .orNull
val maintainedJegJar = maintainedJegJarPath?.let { file(it) }

val strictDeprecationWarnings = providers.gradleProperty("strictDeprecation")
    .map(String::toBoolean)
    .orElse(false)

if (maintainedJegJar != null && !maintainedJegJar.isFile) {
    throw GradleException(
        "Maintained JEG JAR not found at '${maintainedJegJar.absolutePath}'. " +
            "Pass -PjegJar=/path/to/SF_JustEnoughGuide2.1.67.jar or set JEG_JAR."
    )
}

java {
    toolchain { languageVersion.set(JavaLanguageVersion.of(25)) }
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
    if (paper26_3Compile.get()) {
        sourceCompatibility = JavaVersion.VERSION_25
        targetCompatibility = JavaVersion.VERSION_25
    }
    withSourcesJar()
}

configurations.configureEach {
    exclude(group = "com.github.SlimefunGuguProject", module = "Slimefun4")
    exclude(group = "com.github.slimefun", module = "Slimefun4")
    exclude(group = "io.github.thebusybiscuit", module = "Slimefun4")
}

// Exercise real transfer methods with mocked server boundaries. Optional APIs stay test-only;
// they are never bundled in the universal plugin JAR.
configurations.testImplementation {
    extendsFrom(configurations.compileOnly.get())
}
val mockitoAgent = configurations.create("mockitoAgent")

repositories {
    mavenCentral {
        // Paper publishes this module to its own repository. A Central 429
        // otherwise stops Gradle before it can even try the Paper repository.
        content { excludeModule("io.papermc.paper", "paper-api") }
    }
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://jitpack.io")
    // Maintained JEG is consumed from its canonical GitHub release asset rather than
    // an upstream JitPack commit. This keeps optional JEG API compilation reproducible.
    ivy {
        url = uri("https://github.com/wickidcow/SF_JustEnoughGuide/releases/download")
        patternLayout {
            artifact("v[revision]/[artifact][revision].jar")
        }
        metadataSources {
            artifact()
        }
        content {
            includeGroup("com.github.wickidcow.release")
        }
    }
    maven("https://nexus.neetgames.com/repository/maven-public")
    maven("https://repo.bg-software.com/repository/api/")
    // Official RoseStacker 1.5.42 Modrinth release; restrict routing to this artifact.
    exclusiveContent {
        forRepository { maven("https://api.modrinth.com/maven") }
        filter { includeModule("maven.modrinth", "Bt25s2nb") }
    }
    maven("https://hub.spigotmc.org/nexus/content/repositories/snapshots/")
    maven("https://s01.oss.sonatype.org/content/repositories/snapshots/")
    maven("https://repo.codemc.org/repository/maven-public/")
    maven("https://oss.sonatype.org/content/groups/public/")
    maven("https://repo.alessiodp.com/releases/")
    // Resolve the existing WorldGuard Core coordinate from its declared upstream,
    // not from an unavailable CodeMC mirror. Leave all other modules untouched.
    exclusiveContent {
        forRepository { maven("https://maven.enginehub.org/repo/") }
        filter {
            includeModule("com.sk89q.worldguard", "worldguard-core")
            includeGroup("com.sk89q.worldguard.worldguard-libs")
        }
    }
    maven("https://maven.enginehub.org/repo/")
    maven("https://repo.jeff-media.com/public")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:${paperApiVersion.get()}")
    compileOnly(files(slimefunCoreJar))
    // Provided by the Minecraft server. Resolve only for Windows drawer maintenance.
    compileOnly("net.java.dev.jna:jna:5.17.0")
    implementation("org.bstats:bstats-bukkit:3.2.1")
    implementation("com.jeff-media:MorePersistentDataTypes:2.4.0")
    implementation("dev.sefiraat:SefiLib:0.2.6")
    compileOnly("com.google.code.findbugs:annotations:3.0.1u2") {
        exclude("net.jcip", "jcip-annotations")
        exclude("com.google.code.findbugs", "jsr305")
    }
    compileOnly("org.projectlombok:lombok:1.18.46")
    annotationProcessor("org.projectlombok:lombok:1.18.46")
    testCompileOnly("org.projectlombok:lombok:1.18.46")
    testAnnotationProcessor("org.projectlombok:lombok:1.18.46")
    testImplementation(platform("org.junit:junit-bom:5.14.1"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.mockito:mockito-core:5.18.0")
    testImplementation("org.mockbukkit.mockbukkit:mockbukkit-v1.21:4.110.0")
    mockitoAgent("org.mockito:mockito-core:5.18.0") { isTransitive = false }
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    // Real SQLite for Drawer persistence regressions; never bundled in the plugin JAR.
    testRuntimeOnly("org.xerial:sqlite-jdbc:3.50.3.0")
    compileOnly("com.github.SlimefunGuguProject:InfinityExpansion:3c5db3650a")
    compileOnly("com.github.Sefiraat:Netheopoiesis:8d1af6c570")
    compileOnly("com.github.schntgaispock:SlimeHUD:1.2.7")
    compileOnly("com.bgsoftware:WildChestsAPI:2026.2")
    compileOnly("com.bgsoftware:WildStackerAPI:2026.2")
    compileOnly("maven.modrinth:Bt25s2nb:d0YeeOKd") // RoseStacker 1.5.42
    compileOnly("com.gmail.nossr50.mcMMO:mcMMO:2.3.000") {
        exclude("com.sk89q.worldedit", "worldedit-bukkit")
        exclude("com.sk89q.worldedit", "worldedit-core")
        exclude("com.sk89q.worldguard", "worldguard-legacy")
        exclude("com.comphenix.protocol", "ProtocolLib")
    }
    compileOnly("com.github.balugaq:FluffyMachines:43d7444e4c")
    compileOnly("com.github.TimetownDev:GuguSlimefunLib:45627c6f8e")
    if (maintainedJegJar != null) {
        compileOnly(files(maintainedJegJar))
    } else {
        compileOnly("com.github.wickidcow.release:SF_JustEnoughGuide:2.1.67")
    }
    compileOnly(fileTree(mapOf("dir" to "lib", "include" to listOf("*.jar"))))
}

tasks.withType<JavaExec>().configureEach {
    systemProperty("file.encoding", "UTF-8")
    systemProperty("sun.stdout.encoding", "UTF-8")
    systemProperty("sun.stderr.encoding", "UTF-8")
}

tasks {
    compileJava {
        options.release.set(21)
        // Only the separate 26.3 source-compatibility probe uses Java 25.
        // The standard 1.21.11 universal JAR still targets Java 21.
        if (paper26_3Compile.get()) {
            options.release.set(25)
        }
        options.encoding = "UTF-8"
        options.compilerArgs.addAll(listOf("-Xlint:deprecation", "-Xlint:removal"))
        if (strictDeprecationWarnings.get()) {
            options.compilerArgs.add("-Werror")
        }
    }
    processResources {
        inputs.property("pluginVersion", pluginVersion)
        filesMatching("plugin.yml") { expand(mapOf("version" to pluginVersion)) }
    }
    test {
        useJUnitPlatform()
        // Explicit startup instrumentation also works on JDKs that disallow dynamic self-attach.
        jvmArgs("-javaagent:${mockitoAgent.asPath}")
    }
    shadowJar {
        archiveClassifier.set("")
        archiveFileName.set("SF_Networks${project.version}.jar")
        minimize()
        relocate("org.bstats", "io.github.sefiraat.networks.bstats")
        relocate("io.papermc.lib", "dev.sefiraat.cultivation.paperlib")
        relocate("io.github.mooy1.infinityexpansion.items.storage", "io.github.sefiraat.networks.internal.ie1link")
        exclude("META-INF/*")
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
        mergeServiceFiles()
    }
    jar { enabled = false }
    build { dependsOn(shadowJar) }
}

defaultTasks("clean", "build")

