plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "org.xinutec.volume"
    compileSdk = 36
    // Pin to the build-tools the nix SDK provides; AGP's default is not present and cannot
    // be installed into the read-only SDK.
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "org.xinutec.volume"
        // minSdk 33: the GATT calls Gatt.kt uses (writeCharacteristic(char, value, type),
        // writeDescriptor(desc, value), onCharacteristicChanged(g, c, value)) arrive in 33;
        // the older forms pass the payload through mutable state on the characteristic, which
        // races. The target phone runs Android 17.
        minSdk = 33
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
    }

    buildFeatures {
        compose = true
    }

    buildTypes {
        // Sideloaded probe: no shrinking, debug key.
        release {
            isMinifyEnabled = false
        }
    }

    testOptions {
        unitTests {
            // Robolectric reads the merged manifest and resources.
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "2g"
                it.maxParallelForks = 2
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

// Compose for VolumeActivity. MainActivity (the probe) stays a plain TextView: it is
// driven by intent and read from logcat. No AppCompat: Material 3 in Compose does not
// need it.
dependencies {
    // The wire formats and the thoth contract are in :protocol (no Android, tested on the
    // JVM); :app is transports, scanning and screens.
    implementation(project(":protocol"))
    implementation(platform(libs.compose.bom))
    implementation(libs.activity.compose)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.core.ktx)
    testImplementation(libs.junit)
    // The mockable android.jar's `org.json` throws on every call, so the real one goes on
    // the test classpath ahead of it.
    testImplementation(libs.json)
    // The screen, tapped and drawn on the JVM (`ControlsTest`, `PicturesTest`).
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}
