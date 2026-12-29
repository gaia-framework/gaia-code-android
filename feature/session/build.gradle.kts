plugins {
    id("com.android.library")
    alias(libs.plugins.ktlint)
}

android {
    namespace = "com.gaiaframework.code.android.feature.session"
    compileSdk = 37
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core:domain"))
    api(libs.lifecycle.vm)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
