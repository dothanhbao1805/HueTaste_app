plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.example.huetaste"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.example.huetaste"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    flavorDimensions += "environment"
    productFlavors {
        create("vps") {
            dimension = "environment"
            buildConfigField("String", "API_BASE_URL", "\"https://huetaste.duckdns.org/api/v1/\"")
        }
        create("local") {
            dimension = "environment"
            applicationIdSuffix = ".local"
            versionNameSuffix = "-local"
            // adb reverse tcp:8000 tcp:8000 forwards device loopback to the laptop.
            buildConfigField("String", "API_BASE_URL", "\"http://127.0.0.1:8000/api/v1/\"")
        }
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
}

androidComponents {
    beforeVariants(selector().withBuildType("release").withFlavor("environment" to "local")) {
        it.enable = false
    }
}

// Android Studio assembles the selected variant before deploying it.
val sdkAdb = androidComponents.sdkComponents.adb
val reverseLocalBackend = tasks.register<Exec>("reverseLocalBackend") {
    description = "Forward the device's port 8000 to the local HueTaste backend."
    commandLine(sdkAdb.get().asFile.absolutePath, "reverse", "tcp:8000", "tcp:8000")
    isIgnoreExitValue = true
    doLast {
        if ((this as Exec).executionResult.get().exitValue != 0) {
            logger.warn("HueTaste Local: adb reverse failed. Connect one authorized device or run adb -s <serial> reverse tcp:8000 tcp:8000.")
        }
    }
}

tasks.matching { it.name == "assembleLocalDebug" }.configureEach {
    dependsOn(reverseLocalBackend)
}

dependencies {
    implementation(project(":base"))
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    implementation(libs.androidx.viewpager2)
    implementation(libs.recycler.view)
    implementation(libs.rx.pref)
    implementation(libs.rx.kotlin)
    implementation(libs.lifecycle.viewmodel.ktx)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.kotlin.coroutines.android)
    implementation(libs.bundles.camera.libs)
    implementation(libs.bundles.retrofit.libs)
    implementation(libs.lottie)
    implementation(libs.coil)
    implementation(libs.hilt.android)
    ksp(libs.hilt.android.compiler)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}
