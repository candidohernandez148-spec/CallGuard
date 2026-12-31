plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val buildRust by tasks.registering(Exec::class) {
    group = "build"
    description = "Builds the Rust call-filtering library for Android ABIs."
    workingDir(rootProject.projectDir.resolve("rust"))
    commandLine("bash", rootProject.file("scripts/build-rust.sh").absolutePath)
    // Paths are relative to the root project; this script lives in :app, so be explicit.
    inputs.files(rootProject.fileTree("rust") { exclude("target/**") })
    inputs.file(rootProject.file("scripts/build-rust.sh"))
    outputs.dir(layout.projectDirectory.dir("src/main/jniLibs"))
}

tasks.named("preBuild").configure {
    dependsOn(buildRust)
}

android {
    namespace = "com.callguard"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.callguard"
        minSdk = 29
        targetSdk = 35
        versionCode = 9
        versionName = "0.6.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            storeFile = System.getenv("KEYSTORE_PATH")?.let { file(it) }
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS")
            keyPassword = System.getenv("KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "2g"
            it.testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; events("failed", "skipped", "passed") }
            it.useJUnit()
            if (System.getenv("CALLGUARD_REQUIRE_JNI") == "1") {
                it.systemProperty("java.library.path", rootProject.file("rust/target/debug").absolutePath)
            }
            it.systemProperty("robolectric.dependency.repo.url", System.getenv("ANDROID_TEST_MAVEN") ?: "https://repo.maven.apache.org/maven2")
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    // Offline phone-number metadata; no network permission or runtime lookup is used.
    implementation("com.googlecode.libphonenumber:libphonenumber:9.0.45")

    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
}
