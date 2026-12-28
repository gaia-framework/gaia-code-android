plugins {
    id("com.android.library")
    alias(libs.plugins.compose)
    alias(libs.plugins.ktlint)
}

android {
    namespace = "com.gaiaframework.code.android.feature.editor"
    compileSdk = 37
    defaultConfig {
        minSdk = 26
        val extensionId =
            providers
                .gradleProperty("GAIA_CODE_CHROME_EXTENSION_ID")
                .orElse(providers.environmentVariable("GAIA_CODE_CHROME_EXTENSION_ID"))
                .getOrElse("gdmfihlgaffpcdicfglppceflbikpmhg")
                .takeIf { it.matches(Regex("[a-p]{32}")) }
        val listing = extensionId?.let { "https://chromewebstore.google.com/detail/$it" }.orEmpty()
        buildConfigField("String", "CHROME_LISTING", "\"$listing\"")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures.compose = true
    buildFeatures.buildConfig = true
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":feature:session"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material)
    implementation(libs.compose.icons)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.compose)
    implementation(libs.markdown.core)
    implementation(libs.markdown.tables)
    implementation(libs.markdown.strike)
    implementation(libs.markdown.tasks)
    implementation(libs.jsoup)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
