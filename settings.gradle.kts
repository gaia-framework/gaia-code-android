pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        exclusiveContent {
            forRepository { maven { url = uri(providers.gradleProperty("pilotRepo").orElse("../android/sdk/code/build/repository").get()) } }
            filter { includeModule("com.gaiaframework", "gaia-code-sdk") }
        }
    }
}
rootProject.name = "GAIA Code"
include(":app")
