// Root build: shared Java settings for every module. Module-specific dependencies live in each module.
plugins {
    java
}

val javaRelease = (findProperty("uiforge.javaRelease") as String).toInt()

allprojects {
    group = findProperty("uiforge.group") as String
    version = findProperty("uiforge.version") as String
}

subprojects {
    apply(plugin = "java")

    tasks.withType<JavaCompile>().configureEach {
        options.release.set(javaRelease)
        options.encoding = "UTF-8"
        options.compilerArgs.addAll(listOf("-Xlint:deprecation", "-Xlint:unchecked", "-parameters"))
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        testLogging {
            events("failed", "skipped")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }

    tasks.withType<Javadoc>().configureEach {
        (options as StandardJavadocDocletOptions).addStringOption("Xdoclint:none", "-quiet")
    }

    tasks.withType<Jar>().configureEach {
        // Deterministic jars: same inputs, same bytes.
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }
}
