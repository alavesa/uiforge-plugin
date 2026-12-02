import java.net.URI
import java.security.MessageDigest
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

// plugin: the Paper plugin. Depends on every other module and produces the single jar that goes into plugins/.
// The web editor (web-editor/, Vite) is built by `npm run build` and copied into the jar under web/ when present.
plugins {
    java
}

val pluginName = findProperty("uiforge.name") as String

dependencies {
    implementation(project(":core"))
    implementation(project(":nms"))
    implementation(project(":web-server"))
    compileOnly(libs.paper.api)
    compileOnly(libs.netty.transport)
    compileOnly(libs.jspecify)

    testImplementation(libs.paper.api)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.launcher)
}

tasks.test {
    systemProperty("uiforge.examples", rootProject.file("examples/project").absolutePath)
}

tasks.processResources {
    val props = mapOf(
        "name" to pluginName,
        "version" to project.version.toString(),
        "group" to project.group.toString(),
    )
    inputs.properties(props)
    filesMatching("paper-plugin.yml") { expand(props) }

    // The example project ships inside the jar and is installed on first start (plugin/project/Defaults.java).
    from(rootProject.file("examples/project")) {
        exclude("README.md", "glyphs.lock.yml", "players/**")
        into("defaults")
    }

    // Web editor bundle, if it has been built. `./gradlew build` works without it; the plugin then serves a
    // "editor not built" page from the web server (see docs/GETTING_STARTED.md once Phase 6 lands).
    val editorDist = rootProject.file("web-editor/dist")
    if (editorDist.isDirectory) {
        from(editorDist) { into("web") }
    }
}

tasks.jar {
    archiveBaseName.set(pluginName)
    // Fat jar of our own modules only. Third-party libraries are all provided by the server.
    from(project(":core").sourceSets.main.get().output)
    from(project(":nms").sourceSets.main.get().output)
    from(project(":web-server").sourceSets.main.get().output)
    duplicatesStrategy = DuplicatesStrategy.FAIL
    manifest {
        attributes(
            "Implementation-Title" to pluginName,
            "Implementation-Version" to project.version,
        )
    }
}

// Convenience: copy the built jar to run/plugins for the local Paper test server (Phase 2+ adds the server task).
val installToRun by tasks.registering(Copy::class) {
    group = "uiforge"
    description = "Copies the plugin jar into run/plugins/"
    from(tasks.jar)
    into(rootProject.file("run/plugins"))
}

// ---------------------------------------------------------------------------------------------------------------------
// Local test server: `./gradlew runServer` downloads Paper 26.3 (Fill v3 API) into run/, installs the jar and starts
// the server in the foreground with the console attached. Accepts the EULA for you; the server is for local testing.
// ---------------------------------------------------------------------------------------------------------------------
val paperVersion = "26.3"
val runDir = rootProject.file("run")

val downloadPaper by tasks.registering {
    group = "uiforge"
    description = "Downloads the latest stable Paper $paperVersion build into run/paper.jar"
    val target = runDir.resolve("paper.jar")
    outputs.file(target)
    doLast {
        if (target.exists()) {
            println("Paper already present: $target")
            return@doLast
        }
        runDir.mkdirs()
        val client = HttpClient.newHttpClient()
        val builds = client.send(
            HttpRequest.newBuilder(URI.create("https://fill.papermc.io/v3/projects/paper/versions/$paperVersion/builds"))
                .header("User-Agent", "UIForge-build/${project.version}").build(),
            HttpResponse.BodyHandlers.ofString())
        require(builds.statusCode() == 200) { "Fill API returned ${builds.statusCode()}" }
        val url = Regex("\"server:default\"\\s*:\\s*\\{[^}]*?\"url\"\\s*:\\s*\"([^\"]+)\"").find(builds.body())?.groupValues?.get(1)
            ?: error("could not find the server:default download in the Fill response")
        println("Downloading $url")
        val jar = client.send(
            HttpRequest.newBuilder(URI.create(url)).header("User-Agent", "UIForge-build/${project.version}").build(),
            HttpResponse.BodyHandlers.ofByteArray())
        require(jar.statusCode() == 200) { "download returned ${jar.statusCode()}" }
        target.writeBytes(jar.body())
    }
}

val prepareRun by tasks.registering(Copy::class) {
    group = "uiforge"
    description = "Installs the plugin jar and server config into run/"
    dependsOn(tasks.jar, downloadPaper)
    from(tasks.jar) { into("plugins") }
    into(runDir)
    doLast {
        runDir.resolve("eula.txt").writeText("eula=true\n")
        val props = runDir.resolve("server.properties")
        if (!props.exists()) {
            props.writeText("online-mode=false\nlevel-type=minecraft\\:flat\nspawn-protection=0\nmotd=UIForge dev server\n")
        }
        // Remove stale copies of our jar so Paper never loads an old one next to the new.
        runDir.resolve("plugins").listFiles { f -> f.name.startsWith(pluginName) && f.name.endsWith(".jar") && f.name != tasks.jar.get().archiveFileName.get() }
            ?.forEach { it.delete() }
    }
}

val runServer by tasks.registering(JavaExec::class) {
    group = "uiforge"
    description = "Runs a local Paper $paperVersion server with the plugin installed (run/)"
    dependsOn(prepareRun)
    workingDir = runDir
    classpath = files(runDir.resolve("paper.jar"))
    mainClass.set("io.papermc.paperclip.Main")
    args("nogui")
    jvmArgs("-Xmx2G", "-Dcom.mojang.eula.agree=true")
    standardInput = System.`in`
}

// Release artefacts: the plugin jar plus a SHA-256 file, in build/release/. `./gradlew release` after `npm run build`.
val release by tasks.registering(Copy::class) {
    group = "uiforge"
    description = "Copies the jar and its SHA-256 into build/release/"
    dependsOn(tasks.jar, tasks.test)
    from(tasks.jar)
    into(layout.buildDirectory.dir("release"))
    doLast {
        val jar = layout.buildDirectory.dir("release").get().asFile.listFiles { f -> f.name.endsWith(".jar") }!!.first()
        val digest = MessageDigest.getInstance("SHA-256").digest(jar.readBytes()).joinToString("") { b -> "%02x".format(b) }
        File(jar.parentFile, jar.name + ".sha256").writeText("$digest  ${jar.name}\n")
        println("Release: ${jar.absolutePath}")
        println("SHA-256: $digest")
    }
}
