import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Runs only on the organisation's computer. Never part of the app.
plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget = JvmTarget.JVM_17 }
}

application {
    mainClass = "org.sanket.tools.TrustToolKt"
}

dependencies {
    implementation(project(":core"))
    implementation(libs.zxing.core)
}
