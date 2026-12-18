/** Gemma 3 1B, 4-bit, from https://huggingface.co/litert-community/Gemma3-1B-IT */
val AI_MODEL = "gemma3-1b-it-int4.litertlm"

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "org.sanket.app"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "org.sanket.app"
        minSdk = 31
        targetSdk = 37
        versionCode = 1
        versionName = "0.1"
    }

    buildFeatures { compose = true }

    // The AI model is never committed. If models/ holds it, it is packed into the APK uncompressed,
    // so that every phone that installs the app has it. Without it, the app runs on the rules alone.
    androidResources { noCompress += "litertlm" }
    if (rootProject.file("models/$AI_MODEL").exists()) {
        sourceSets.getByName("main").assets.directories.add(rootProject.file("models").path)
    }
    defaultConfig { buildConfigField("String", "AI_MODEL", "\"$AI_MODEL\"") }
    buildFeatures { buildConfig = true }

    testOptions {
        unitTests.all { it.useJUnitPlatform() }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":mesh"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.room.ktx)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    implementation(libs.zxing.core)
    implementation(libs.litertlm.android)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.coroutines.test)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}
