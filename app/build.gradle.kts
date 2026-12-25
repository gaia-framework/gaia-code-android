plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose)
    alias(libs.plugins.ktlint)
}

android {
    namespace = "com.gaiaframework.code.android"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.gaiaframework.code.android"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0-local"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(project(":core:data"))
    implementation(project(":core:designsystem"))
    implementation(project(":feature:session"))
    implementation(project(":feature:auth"))
    implementation(project(":feature:workbench"))
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.compose)
    implementation(libs.coroutines.android)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material)
    implementation(libs.compose.icons)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.serialization.json)
    androidTestImplementation(project(":feature:tasks"))
    androidTestImplementation(project(":feature:editor"))
    androidTestImplementation(project(":feature:review"))
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.test)
    androidTestImplementation(libs.androidTest.junit)
    androidTestImplementation(libs.androidTest.runner)
    androidTestImplementation(libs.androidTest.espresso)
    androidTestImplementation(libs.coroutines.test)
    androidTestImplementation(libs.androidTest.jsr305)
    debugImplementation(libs.compose.manifest)
}
