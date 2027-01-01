plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("androidx.room")
}

// The version lives in version.txt. 1.2.3 becomes version code 10203. CI overrides it to test updating.
val appVersion = System.getenv("WALLY_VERSION") ?: rootProject.file("version.txt").readText().trim()
val appVersionCode = appVersion.split(".").map { it.toInt() }.let { (major, minor, patch) ->
    require(minor < 100 && patch < 100) { "Version parts after the first must be below 100" }
    major * 10_000 + minor * 100 + patch
}
val keystore: String? = System.getenv("WALLY_KEYSTORE")

android {
    namespace = "io.github.sayururehan.wally"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.sayururehan.wally"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersion
        manifestPlaceholders["appLabel"] = "Wally"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Forks: point this at your own repository.
        buildConfigField("String", "UPDATE_REPO", "\"SayuruRehan/wally\"")
        // docs/split, as GitHub Pages serves it. Must be lower case.
        buildConfigField("String", "SPLIT_PAGE", "\"https://sayururehan.github.io/wally/split/\"")
    }
    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = file(keystore)
            storePassword = System.getenv("WALLY_KEYSTORE_PASSWORD")
            keyAlias = "wally"
            keyPassword = System.getenv("WALLY_KEYSTORE_PASSWORD")
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug" // Installs beside the real app.
            manifestPlaceholders["appLabel"] = "Wally Test"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Without the release key you get a test build that can't update a real install.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    // Run the parser tests on a real Android regex engine too, as it differs from the desktop one.
    sourceSets["androidTest"].kotlin.srcDir("../core/src/test/kotlin")
    dependenciesInfo { includeInApk = false; includeInBundle = false }
}

// Commit these files: they are how migrations between versions get checked.
room { schemaDirectory("$projectDir/schemas") }

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
