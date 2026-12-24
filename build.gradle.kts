plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.compose) apply false
    alias(libs.plugins.serialization) apply false
    alias(libs.plugins.ktlint) apply false
}

// AGP's built-in Kotlin sources need an explicit include when using ktlint.
val kotlinSourceLint = configurations.create("kotlinSourceLint") {
    attributes.attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
    attributes.attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
    attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
    attributes.attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
}
dependencies {
    add(kotlinSourceLint.name, libs.ktlint.cli)
}

listOf("checkKotlinSources", "formatKotlinSources").forEach { taskName ->
    tasks.register<JavaExec>(taskName) {
        group = "verification"
        classpath = kotlinSourceLint
        mainClass.set("com.pinterest.ktlint.Main")
        if (taskName == "formatKotlinSources") args("--format")
        args("app/src/**/*.kt", "core/*/src/**/*.kt", "feature/*/src/**/*.kt")
    }
}
