plugins {
    id("com.android.application")
}

android {
    namespace = "com.rounder.browser"
    compileSdk {
        version = release(37) { minorApiLevel = 2 } // the lowest GeckoView accepts
    }

    defaultConfig {
        applicationId = "com.rounder.browser"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = "1.7"
    }

    // The browser engine is large, so each phone type gets its own APK.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }

    signingConfigs {
        // A shared test key, so a newer test build installs over an older one. Not for the Play Store.
        getByName("debug") {
            storeFile = file("../app/debug.keystore")
        }
    }

    buildTypes {
        release {
            // What people install: faster than the debug build, and its saved sign-ins can't be read over USB.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
    }

    packaging {
        jniLibs.useLegacyPackaging = true // compress the engine: about half the download size
        jniLibs.excludes += "**/libcrashtools.so" // Mozilla's tool for reading crash files; nothing here or in the engine loads it
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation("org.mozilla.geckoview:geckoview:162.0.20261218144139")
    implementation("androidx.activity:activity-ktx:1.13.1")
    implementation("androidx.core:core-ktx:1.19.1")
    // The QR code scanner: the camera, and what reads the code on the phone itself.
    implementation("androidx.camera:camera-camera2:1.6.2")
    implementation("androidx.camera:camera-lifecycle:1.6.2")
    implementation("androidx.camera:camera-view:1.6.2")
    implementation("com.google.zxing:core:3.5.4")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
}
