plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.vpngate.android"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.vpngate.android"
        minSdk = 24
        targetSdk = 37
        versionCode = (project.findProperty("VERSION_CODE") as String?)?.toIntOrNull() ?: 1
        versionName = (project.findProperty("VERSION_NAME") as String?) ?: "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Required by ai.bongotech:bongovpn so native OpenVPN executables are extracted to disk
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    val keystorePath = System.getenv("ANDROID_KEYSTORE_PATH")
        ?: project.findProperty("ANDROID_KEYSTORE_PATH") as String?
    val keystorePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
        ?: project.findProperty("ANDROID_KEYSTORE_PASSWORD") as String?
    val keyAliasProp = System.getenv("ANDROID_KEY_ALIAS")
        ?: project.findProperty("ANDROID_KEY_ALIAS") as String?
    val keyPasswordProp = System.getenv("ANDROID_KEY_PASSWORD")
        ?: project.findProperty("ANDROID_KEY_PASSWORD") as String?

    val enableMinify = (System.getenv("ENABLE_MINIFY")
        ?: project.findProperty("ENABLE_MINIFY") as String?)
        ?.equals("true", ignoreCase = true) ?: true

    signingConfigs {
        if (!keystorePath.isNullOrBlank() &&
            !keystorePassword.isNullOrBlank() &&
            !keyAliasProp.isNullOrBlank() &&
            !keyPasswordProp.isNullOrBlank() &&
            file(keystorePath).exists()
        ) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = keystorePassword
                keyAlias = keyAliasProp
                keyPassword = keyPasswordProp
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = enableMinify
            // Keep AAR resources intact so BongoVpn/OpenVPN dynamic resource lookups never fail
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfigs.findByName("release")?.let {
                signingConfig = it
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    // OpenVPN client library (built on ics-openvpn)
    implementation(libs.bongovpn)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    debugImplementation(libs.androidx.compose.ui.tooling)
}
