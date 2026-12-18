plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.arpit.bankingassistant"
    compileSdk = 37

    defaultConfig {
        applicationId = "dev.arpit.bankingassistant"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    // The five pure-Kotlin modules plus the integration module, compiled into the app from the same source
    // the JVM build and its 100 tests use. Nothing is copied.
    val mods = "../../modules"
    sourceSets["main"].java.srcDirs(
        "$mods/fintech-domain/src/main/kotlin",
        "$mods/rag/src/main/kotlin",
        "$mods/guard/src/main/kotlin",
        "$mods/spend/src/main/kotlin",
        "$mods/genai/src/main/kotlin",
        "$mods/assistant/src/main/kotlin",
    )
    sourceSets["main"].resources.srcDir("$mods/rag/src/main/resources")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}
