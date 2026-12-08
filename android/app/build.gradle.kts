plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.chaquo.python")
}

android {
    namespace = "com.pyusic.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.pyusic.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "0.3.1"
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    buildTypes {
        release {
            // Not debuggable (no run-as, no debug intents). Signed with the same key as the debug builds on purpose:
            // a different key would make Android refuse to update an installed copy (and uninstalling loses its data).
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
            isMinifyEnabled = false
        }
        // The video work in progress as a separate app ("Pyusic Video"): the installed Pyusic and its data are never touched.
        create("videoproto") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".videoproto"
            matchingFallbacks += "debug"
        }
    }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

// The Python core is shared with the Linux TUI: copy only the UI-free package (pyusic/core) at build time.
val stagePython = tasks.register<Copy>("stagePython") {
    from(rootProject.file("../pyusic")) {
        include("__init__.py", "core/**")
        exclude("**/__pycache__/**")
    }
    into(layout.buildDirectory.dir("pysrc/pyusic"))
}
tasks.matching { it.name.endsWith("PythonSources") }.configureEach { dependsOn(stagePython) }

chaquopy {
    defaultConfig {
        version = "3.14"
        buildPython("/usr/bin/python3")
        pip { install("yt-dlp"); install("certifi") }
    }
    sourceSets { getByName("main") { srcDir(layout.buildDirectory.dir("pysrc")) } }
}

dependencies {
    val compose = platform("androidx.compose:compose-bom:2025.10.01")
    implementation(compose)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.animation:animation")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.appcompat:appcompat:1.7.1")   // per-app language (AppCompatDelegate.setApplicationLocales)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")

    val media3 = "1.11.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-datasource:$media3")
    implementation("androidx.media3:media3-session:$media3")
    implementation("androidx.media3:media3-ui:$media3")
}
