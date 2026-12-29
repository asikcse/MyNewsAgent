import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
    kotlin("android")
}

android {
    namespace = "com.mynewsagent.ml"
    compileSdk = 36
    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    api(project(":core"))
    // Do not upgrade. From 1.29.0 the Android build adds a telemetry provider that reports to Microsoft, plus the
    // INTERNET permission. This app must not send usage data, and 1.28.0 is the last version without it.
    implementation("com.microsoft.onnxruntime:onnxruntime-android") { version { strictly("1.28.0") } }
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.21.0")
}
