plugins {
    kotlin("jvm")
    application
}

repositories { mavenCentral() }

java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":fintech-domain"))
    implementation(project(":rag"))
    implementation(project(":guard"))
    implementation(project(":spend"))
    implementation(project(":genai"))
    testImplementation(kotlin("test"))
}

application { mainClass.set("assistant.MainKt") }
tasks.test { useJUnitPlatform(); testLogging { events("passed", "failed") } }
