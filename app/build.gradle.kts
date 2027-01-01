plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "ir.gooshyar"
    compileSdk = 36
    defaultConfig {
        applicationId = "ir.gooshyar"
        minSdk = 26
        targetSdk = 35
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 1
        versionName = "1.0.2"
        ndk { abiFilters += "arm64-v8a" }
    }
    signingConfigs {
        getByName("debug") {
            System.getenv("KEYSTORE_FILE")?.let {
                storeFile = file(it); storeType = "PKCS12"
                storePassword = System.getenv("KEYSTORE_PASS"); keyPassword = System.getenv("KEYSTORE_PASS")
                keyAlias = "gooshyar"
            }
        }
    }
    buildTypes { getByName("release") { signingConfig = signingConfigs.getByName("debug") } }
    lint { checkReleaseBuilds = false }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    testImplementation("junit:junit:4.13.2")
    // Android's org.json methods are stubs in local JVM unit tests.
    // Use the real JSON implementation so AgentHarness tests exercise parsing.
    testImplementation("org.json:json:20250517")
    implementation("net.java.dev.jna:jna:5.17.0@aar")
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.21.0")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
}
