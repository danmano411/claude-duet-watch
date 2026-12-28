pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "duet-watch"
include(":shared", ":mobile", ":wear", ":face")
// Only where Samsung's kit has been put: see docs/setup.md, "Your scores".
if (file("scores/libs").list().orEmpty().any { it.endsWith(".aar") }) include(":scores")
