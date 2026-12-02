// core: pure Java. No Bukkit, no Paper, no Netty. Everything here is unit-testable on a plain JVM.
// Gson and SnakeYAML are the only libraries, and both are provided by the Paper server at runtime
// (verified versions in gradle/libs.versions.toml), so they are compileOnly here and never shaded.
plugins {
    `java-library`
}

dependencies {
    compileOnly(libs.gson)
    compileOnly(libs.snakeyaml)
    compileOnly(libs.jspecify)

    testImplementation(libs.gson)
    testImplementation(libs.snakeyaml)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.launcher)
}

// The JSON Schema is the single source of truth and is shipped inside the core jar so the plugin can validate
// YAML against exactly the same document the web editor was built with.
tasks.processResources {
    from(rootProject.file("schema")) {
        include("uiforge.schema.json")
        into("uiforge/schema")
    }
}

// Shared validator test vectors (also consumed by the web editor's test suite).
tasks.processTestResources {
    from(rootProject.file("schema/test-vectors")) { into("uiforge/schema/test-vectors") }
}

tasks.test {
    // The example project and the schema directory are validated straight from the repository.
    systemProperty("uiforge.examples", rootProject.file("examples/project").absolutePath)
    systemProperty("uiforge.schemaDir", rootProject.file("schema").absolutePath)
    systemProperty("uiforge.buildDir", layout.buildDirectory.get().asFile.absolutePath)
    systemProperty("uiforge.regenerateVectors", System.getProperty("uiforge.regenerateVectors", "false"))
    inputs.dir(rootProject.file("examples/project"))
    inputs.dir(rootProject.file("schema"))
}
