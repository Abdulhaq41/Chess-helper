plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.chessassistant"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.chessassistant"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk.abiFilters += listOf("arm64-v8a", "x86_64")
    }

    ndkVersion = "28.2.13676358"
    buildFeatures { compose = true }
    sourceSets["main"].jniLibs.srcDir(layout.buildDirectory.dir("stockfish/jniLibs"))
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("stockfish/assets"))
    packaging {
        jniLibs.useLegacyPackaging = true
        jniLibs.keepDebugSymbols += "**/libstockfish.so"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

val prepareStockfish by tasks.registering(Exec::class) {
    val sdk = androidComponents.sdkComponents.sdkDirectory
    val output = layout.buildDirectory.dir("stockfish")
    inputs.file(rootProject.file("scripts/build-stockfish.sh"))
    outputs.dir(output)
    commandLine("bash", rootProject.file("scripts/build-stockfish.sh"),
        sdk.get().asFile.resolve("ndk/${android.ndkVersion}"), output.get().asFile)
}

tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(prepareStockfish) }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.02.00"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("org.opencv:opencv:4.12.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}
