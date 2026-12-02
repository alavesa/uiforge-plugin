// nms: the ONLY module allowed to touch version-fragile server internals. It compiles against paper-api plus
// Netty (provided by the server at runtime) and reaches Mojang-mapped server classes through MethodHandles
// resolved once at startup (see docs/adr/0002-nms-access.md). If a name is missing on a future Paper build,
// NmsAccess.probe() reports exactly which one, and the plugin falls back to the API-only cursor strategy.
plugins {
    `java-library`
}

dependencies {
    api(project(":core"))
    compileOnly(libs.paper.api)
    compileOnly(libs.netty.transport)
    compileOnly(libs.netty.handler)
    compileOnly(libs.jspecify)

    testImplementation(libs.paper.api)
    testImplementation(libs.netty.transport)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.launcher)
}
