rootProject.name = "UIForge"

include("core", "nms", "web-server", "plugin")

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        // Paper 26.x API is published as <mc>.build.<n>-<channel>; there is no -R0.1-SNAPSHOT any more.
        maven("https://repo.papermc.io/repository/maven-public/")
    }
}
