// web-server: embedded HTTP + WebSocket server on the Netty that Paper 26.3 already ships
// (netty-codec-http 4.2.16.Final is in the server's libraries/ directory; see docs/adr/0003-embedded-web-server.md).
// No Bukkit types here: the plugin module wires sessions, permissions and the pack bytes in.
plugins {
    `java-library`
}

dependencies {
    api(project(":core"))
    compileOnly(libs.netty.transport)
    compileOnly(libs.netty.handler)
    compileOnly(libs.netty.codec.http)
    compileOnly(libs.gson)
    compileOnly(libs.jspecify)

    testImplementation(libs.netty.transport)
    testImplementation(libs.netty.handler)
    testImplementation(libs.netty.codec.http)
    testImplementation(libs.gson)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.launcher)
}
