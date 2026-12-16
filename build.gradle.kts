import java.security.MessageDigest
import java.util.Properties
import groovy.json.JsonSlurper

plugins {
    kotlin("jvm") version "2.3.0"
    application
    id("com.gradleup.shadow") version "9.3.1"
}

group = "archi.linked"
version = "0.2.0"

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
    // -Pgolden.update=true rewrites the golden files instead of comparing with them.
    systemProperty("golden.update", (findProperty("golden.update") ?: "false").toString())
}

kotlin {
    // RDF4J 6.x is compiled for Java 25, so this is set by the dependency rather than by choice.
    jvmToolchain(25)
}

application {
    mainClass.set("archi.linked.generate.MainKt")
}

tasks.withType<Jar>().configureEach {
    from(listOf("LICENSE", "NOTICE")) { into("META-INF/la-generate") }
}

tasks.shadowJar {
    archiveBaseName.set("la-generate")
    archiveClassifier.set("all")
    mergeServiceFiles()
    // RDF4J finds its parsers and SPARQL functions through the ServiceLoader, and each rio module
    // ships its own META-INF/services/org.eclipse.rdf4j.rio.RDFParserFactory. Shadow 9 keeps only
    // the first of a duplicate path unless told otherwise, so the jar could read TriG and not
    // Turtle; INCLUDE hands every copy to the merge.
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
}

tasks.register<Exec>("checkJar") {
    group = "verification"
    description = "Run the packaged generator with each RDF parser and verify output preservation."
    val jar = tasks.shadowJar.flatMap { it.archiveFile }
    dependsOn(tasks.shadowJar)
    commandLine("python3", "ci/check_jar.py", jar.get().asFile)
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
