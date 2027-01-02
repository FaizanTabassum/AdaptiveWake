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
        exclusiveContent {
            forRepository { maven { url = uri("https://maven.sdk.sleepcycle.com/releases") } }
            filter { includeGroup("com.sleepcycle.sdk") }
        }
    }
}

rootProject.name = "AdaptiveWake"
include(":wear", ":companion")
// The licensed phone SDK is never resolved by the standalone build.
if (providers.gradleProperty("stageAlarm").orNull == "true") include(":phone")
