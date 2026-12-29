import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.matguitarist.kamiro"
    compileSdk = 37
    defaultConfig {
        applicationId = "io.github.matguitarist.kamiro"
        minSdk = 33
        targetSdk = 37
        versionCode = 11
        versionName = "1.3.0"
        // The release's name; debug and test copies set their own below.
        manifestPlaceholders["appLabel"] = "@string/app_name"
    }
    // The release key lives outside the repo, in ~/Library/Developer/Kamiro/; keystore.properties
    // (git-ignored) points to it. Without the file, release builds come out unsigned.
    val keystoreFile = rootProject.file("keystore.properties")
    signingConfigs {
        if (keystoreFile.exists()) {
            val props = Properties().apply { keystoreFile.inputStream().use { load(it) } }
            create("release") {
                storeFile = file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // The test copy built like a release (R8, not debuggable), to judge speed; signed with the debug key so it
        // installs over the debug .test copy.
        create("daily") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            applicationIdSuffix = ".test"
            manifestPlaceholders["appLabel"] = "Kamiro Test"
        }
        debug {
            applicationIdSuffix = if (project.hasProperty("testCopy")) ".test" else ".debug"
            // Never mistaken for the release: its own name, and amber stripes behind the icon (src/debug/res).
            manifestPlaceholders["appLabel"] = if (project.hasProperty("testCopy")) "Kamiro Test" else "Kamiro Debug"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    implementation(libs.androidlib.shell)
    implementation(libs.androidlib.log)
    implementation(libs.androidlib.markdown)
    implementation(libs.androidlib.store)
    implementation(libs.androidlib.discovery)
    implementation(libs.androidlib.download)
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.navigation.compose)
    implementation(libs.coroutines.android)
    // Zips with a password, which Android can't read or make by itself.
    implementation(libs.zip4j)
    // SMB 2 and 3, which Android doesn't speak.
    implementation(libs.smbj)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
