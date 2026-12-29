import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins { kotlin("jvm") }

java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    // Same Java API on desktop and Android. The android module supplies the Android build.
    compileOnly("com.microsoft.onnxruntime:onnxruntime:1.28.0")
    compileOnly("com.google.ai.edge.litertlm:litertlm-jvm:0.21.0")
    testImplementation("com.google.ai.edge.litertlm:litertlm-jvm:0.21.0")
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.28.0")
    testImplementation(kotlin("test-junit"))
    testImplementation("org.json:json:20240303")
}

tasks.test {
    systemProperty("matching.dir", rootProject.file("android/src/main/assets/matching").path)
    // Optional: -PlanguageModel=/path/to/model.litertlm also runs the language model tests.
    providers.gradleProperty("languageModel").orNull?.let {
        systemProperty("language.model", it)
        // The desktop build of LiteRT-LM needs Java 25; the Android build does not.
        javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) })
    }
    testLogging { events("failed"); showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
