import java.security.MessageDigest
import java.util.Properties
import groovy.json.JsonSlurper

plugins {
    kotlin("jvm") version "2.3.0"
    application
    id("com.gradleup.shadow") version "9.3.1"
}

group = "archi.linked"
version = "0.4.0"

repositories {
    mavenCentral()
}

dependencies {
    // RDF4J — SPARQL engine and the Turtle, TriG and N-Quads parsers. Version in gradle.properties.
    implementation(platform("org.eclipse.rdf4j:rdf4j-bom:${property("rdf4jVersion")}"))
    implementation("org.eclipse.rdf4j:rdf4j-rio-turtle")
    implementation("org.eclipse.rdf4j:rdf4j-rio-trig")
    implementation("org.eclipse.rdf4j:rdf4j-rio-nquads")
    implementation("org.eclipse.rdf4j:rdf4j-rio-ntriples")
    implementation("org.eclipse.rdf4j:rdf4j-model")
    implementation("org.eclipse.rdf4j:rdf4j-query")
    implementation("org.eclipse.rdf4j:rdf4j-repository-sail")
    implementation("org.eclipse.rdf4j:rdf4j-sail-memory")
    // For remote SPARQL endpoint support
    implementation("org.eclipse.rdf4j:rdf4j-repository-sparql")

    // Handlebars template engine
    implementation("com.github.jknack:handlebars:4.5.2")

    // JSON (--meta, --params, the json helper)
    implementation("com.fasterxml.jackson.core:jackson-databind:2.17.2")

    // CLI
    implementation("info.picocli:picocli:4.7.7")

    // Logging
    implementation("org.slf4j:slf4j-api:2.0.16")
    implementation("ch.qos.logback:logback-classic:1.5.16")

    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
    inputs.dir("examples/reviews")
    inputs.dir("examples/modules")
    // Fork real workloads in the cancellation tests, including their test-only entry point.
    doFirst { systemProperty("worker.test.classpath", classpath.asPath) }
    // -Pgolden.update=true rewrites the golden files instead of comparing with them.
    systemProperty("golden.update", (findProperty("golden.update") ?: "false").toString())
    // Issued documents name the version in Main.kt. It has to be this one.
    systemProperty("project.version", version.toString())
}

kotlin {
    // RDF4J 6.x is compiled for Java 25, so this is set by the dependency rather than by choice.
    jvmToolchain(25)
}

application {
    mainClass.set("archi.linked.generate.MainKt")
}

distributions {
    main {
        contents {
            from("LICENSE", "NOTICE", "README.md", "CHANGELOG.md")
            from("examples/reviews") { into("examples/reviews") }
            from("examples/modules") { into("examples/modules") }
            // The documentation as Markdown, where the README's links expect it. The release
            // notes page only includes CHANGELOG.md, which is at the root of the ZIP.
            from("docs") {
                into("docs")
                include("**/*.md")
                exclude("changelog.md")
                includeEmptyDirs = false
            }
            from("src/main/resources/document-run.schema.json") { into("src/main/resources") }
        }
    }
}

tasks.startScripts {
    // cmd.exe reads at most 8191 characters in one line. The generated script names every JAR
    // with the installation path, which passes that length at a path of about 70 characters.
    // Java expands the wildcard itself, and no class is in two of the JARs, so their order is free.
    doLast {
        val line = Regex("(?m)^set CLASSPATH=.*$")
        val script = windowsScript.readText()
        require(line.findAll(script).count() == 1) { "Expected one class path line in ${windowsScript.name}" }
        windowsScript.writeText(line.replace(script, Regex.escapeReplacement("set CLASSPATH=%APP_HOME%\\lib\\*")))
    }
}

tasks.withType<Jar>().configureEach {
    from(listOf("LICENSE", "NOTICE")) { into("META-INF/la-generate") }
}

tasks.shadowJar {
    // Shadow updates the inherited manifest during execution. When packaging both
    // variants, write the distribution's plain library JAR before those updates.
    mustRunAfter(tasks.jar)
    archiveBaseName.set("la-generate")
    archiveClassifier.set("all")
    mergeServiceFiles()
    // RDF4J finds its parsers and SPARQL functions through the ServiceLoader, and each rio module
    // ships its own META-INF/services/org.eclipse.rdf4j.rio.RDFParserFactory. Shadow 9 keeps only
    // the first of a duplicate path unless told otherwise, so the jar could read TriG and not
    // Turtle; INCLUDE hands every copy to the merge.
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
    // Keep every dependency's text under a single, unambiguous archive entry per path.
    for (name in listOf(
        "LICENSE", "LICENSE.txt", "NOTICE", "NOTICE.txt", "DEPENDENCIES",
        "FastDoubleParser-LICENSE", "FastDoubleParser-ThirdParty-LICENSE", "Schubfach-LICENSE"
    )) append("META-INF/$name", "\n\n")
    for (name in listOf("base", "cache", "collect", "concurrent", "hash", "primitives")) {
        append("META-INF/proguard/$name.pro", "\n")
    }
    failOnDuplicateEntries.set(true)
}

tasks.register<Exec>("checkJar") {
    group = "verification"
    description = "Verify packaged discovery, review selection, RDF parsers and output preservation."
    val jar = tasks.shadowJar.flatMap { it.archiveFile }
    dependsOn(tasks.shadowJar)
    val results = layout.buildDirectory.file("reports/cli-results.json")
    commandLine("python3", "ci/check_jar.py", jar.get().asFile, results.get().asFile)
}

tasks.register<Exec>("checkDistribution") {
    group = "verification"
    description = "Run the distribution ZIP through its launcher and record what it writes."
    val archive = tasks.distZip.flatMap { it.archiveFile }
    dependsOn(tasks.distZip)
    val outcomes = layout.buildDirectory.file("reports/distribution.json")
    inputs.file(archive)
    inputs.file("ci/check_distribution.py")
    outputs.file(outcomes)
    commandLine("python3", "ci/check_distribution.py", archive.get().asFile, "--write", outcomes.get().asFile)
}

tasks.register<Exec>("checkDocs") {
    group = "verification"
    description = "Hold the documentation to the installed distribution: help text, examples and links."
    dependsOn(tasks.installDist)
    val installed = layout.buildDirectory.dir("install/la-generate")
    inputs.dir("docs")
    inputs.files("README.md", "examples/reviews/README.md", "examples/modules/README.md", "ci/check_docs.py")
    inputs.dir(installed)
    commandLine("python3", "ci/check_docs.py", installed.get().asFile)
}

// Resolve test inputs from a prepared, checksum-locked Meta tree.
val metaLock = file("gradle/meta.properties")
val pins = Properties().apply { metaLock.inputStream().use { load(it) } }
val fixtureDir = file("src/test/resources/meta")
val fixtureNames = pins.stringPropertyNames().filter { it.startsWith("fixture.") }
    .map { it.removePrefix("fixture.") }.sorted()

fun verifyFile(input: File, key: String, expected: String = pins.getProperty(key)) {
    require(input.isFile) { "Missing $input" }
    val actual = MessageDigest.getInstance("SHA-256").digest(input.readBytes()).toHexString()
    require(actual == expected) { "Meta checksum mismatch: $input" }
}

val verifyMeta = tasks.register("verifyMeta") {
    description = "Verify the bundled Meta inputs against gradle/meta.properties."
    inputs.files(metaLock, fixtureDir)
    doLast {
        require(fixtureNames.isNotEmpty()) { "Empty Meta fixture list" }
        val present = fixtureDir.walkTopDown().filter { it.isFile && it.extension == "ttl" }
            .map { it.relativeTo(fixtureDir).invariantSeparatorsPath }.toList().sorted()
        require(fixtureNames == present) { "The fixture list differs from $metaLock" }
        fixtureNames.forEach { verifyFile(fixtureDir.resolve(it), "fixture.$it") }
    }
}

// Make the same locked Core and ArchiMate documents available offline in both JARs.
tasks.processResources {
    dependsOn(verifyMeta)
    from(metaLock) { into("catalogue") }
    from(fixtureDir) {
        include(fixtureNames.filterNot { it.startsWith("examples/") })
        into("catalogue/tree")
    }
}

tasks.test {
    dependsOn(verifyMeta)
    exclude("**/CatalogueTest.class")
}

tasks.register<Test>("qualifyMeta") {
    description = "Check the complete template and example catalogue in the prepared Meta tree."
    group = "verification"
    dependsOn(verifyMeta)
    useJUnitPlatform()
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    include("**/CatalogueTest.class")
    val tree = providers.gradleProperty("meta").map { file(it) }
    inputs.dir(tree)
    inputs.file(tree.map { it.parentFile.resolve("inventory.json") })
    inputs.file(metaLock)
    val report = layout.buildDirectory.file("reports/catalogue.tsv")
    outputs.file(report)
    outputs.file(layout.buildDirectory.file("reports/catalogue-cells.tsv"))
    outputs.file(layout.buildDirectory.file("reports/question-cases.json"))
    systemProperty("catalogue.output", report.get().asFile)
    doFirst {
        val source = tree.get()
        val inventory = source.parentFile.resolve("inventory.json")
        verifyFile(inventory, "inventory.sha256")
        val files = (JsonSlurper().parse(inventory) as Map<*, *>)["files"] as Map<*, *>
        for ((path, expected) in files) {
            if (path is String && path.startsWith("tree/")) {
                verifyFile(source.parentFile.resolve(path), path, expected.toString())
            }
        }
        for (key in pins.stringPropertyNames().filter { it.startsWith("example.") || it.startsWith("fixture.") }) {
            verifyFile(source.resolve(key.substringAfter('.')), key)
        }
        systemProperty("catalogue.tree", source)
    }
}

tasks.register("syncMeta") {
    description = "Verify a prepared Meta tree, then refresh just the locked test fixtures."
    val source = providers.gradleProperty("meta").map { file(it) }
    doLast {
        val tree = requireNotNull(source.orNull) { "Specify -Pmeta=<prepared stage>/tree" }
        verifyFile(tree.parentFile.resolve("inventory.json"), "inventory.sha256")
        // Validate every input before replacing any fixture.
        fixtureNames.forEach { verifyFile(tree.resolve(it), "fixture.$it") }
        fixtureNames.forEach { name ->
            tree.resolve(name).copyTo(fixtureDir.resolve(name), overwrite = true)
        }
    }
}
