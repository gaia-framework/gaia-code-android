plugins {
    id("com.android.library")
    alias(libs.plugins.compose)
    alias(libs.plugins.ktlint)
}

android {
    namespace = "com.gaiaframework.code.android.feature.workbench"
    compileSdk = 37
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures.compose = true
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":feature:session"))
    implementation(libs.lifecycle.compose)
    implementation(libs.activity.compose)
    implementation(project(":feature:tasks"))
    implementation(project(":feature:review"))
    implementation(project(":feature:editor"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material)
    implementation(libs.compose.icons)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
