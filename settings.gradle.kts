pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
val repository = providers.gradleProperty("pilotRepo").orNull
val source = providers.gradleProperty("pilotSdk").orNull
require(repository == null || source == null) { "Choose either -PpilotRepo or -PpilotSdk." }

if (repository == null) {
    // Include only the Kotlin module, leaving the Assistant app and its plugins out of this build.
    val candidates = source?.let { listOf(file(it)) } ?: listOf(file("../gaia-android/sdk/code"), file("../android/sdk/code"))
    val sdk = candidates.filter { it.resolve("settings.gradle.kts").isFile }
    require(sdk.size == 1) {
        "Expected one sibling GAIA Android SDK. Set -PpilotSdk=<gaia-android>/sdk/code or -PpilotRepo=<local Maven directory>."
    }
    includeBuild(sdk.single())
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        if (repository != null) {
            exclusiveContent {
                forRepository { maven { url = uri(repository) } }
                filter { includeModule("com.gaiaframework", "gaia-code-sdk") }
            }
        }
    }
}
rootProject.name = "GAIA Code"

include(":app")
include(":core:model")
include(":core:domain")
include(":core:data")
include(":core:designsystem")
include(":feature:session")
include(":feature:auth")
include(":feature:review")
include(":feature:tasks")
include(":feature:editor")
include(":feature:workbench")
