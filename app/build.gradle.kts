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
    inputs.files(fileTree("rust"))
    outputs.dir(layout.projectDirectory.dir("app/src/main/jniLibs"))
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
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("KEYSTORE_PATH")
                ?: throw GradleException("KEYSTORE_PATH is required to build a signed Release APK.")
            storeFile = file(keystorePath)
            storePassword = System.getenv("KEYSTORE_PASSWORD")
                ?: throw GradleException("KEYSTORE_PASSWORD is required.")
            keyAlias = System.getenv("KEY_ALIAS")
                ?: throw GradleException("KEY_ALIAS is required.")
            keyPassword = System.getenv("KEY_PASSWORD")
                ?: throw GradleException("KEY_PASSWORD is required.")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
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
        unitTests.all {
            it.useJUnit()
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
    // Offline phone-number metadata; no network permission or runtime lookup is used.
    implementation("com.googlecode.libphonenumber:libphonenumber:9.0.45")

    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}
