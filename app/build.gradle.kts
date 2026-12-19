import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

/**
 * Release aláírás saját kulccsal: signing/signing.properties + signing/release.jks (gitignore-olva).
 * Egy telepített app csak ugyanazzal a kulccsal aláírt APK-val frissíthető, ezért a kulcs nélkül
 * a release build helyben hibát ad, és nem ír alá csendben a (gépenként változó) debug kulccsal.
 * CI-ban (CI=true) kulcs nélkül a debug kulccsal ír alá: ott csak a build ellenőrzése a cél.
 */
val signingFile = rootProject.file("signing/signing.properties")
val signingProps: Properties? = signingFile.takeIf { it.isFile }?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }
val isCi = System.getenv("CI") == "true"

android {
    namespace = "hu.rmz.hometodo"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "hu.rmz.hometodo"
        minSdk = 26
        targetSdk = 37
        versionCode = 11
        versionName = "1.7.1"
    }

    signingConfigs {
        if (signingProps != null) {
            create("release") {
                storeFile = signingFile.parentFile.resolve(signingProps.getProperty("storeFile", "release.jks"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.maxHeapSize = "2g" }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.11.01")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// Kulcs nélkül helyben ne készüljön release APK, mert az nem frissítené a telepített appot.
val missingReleaseKey = signingProps == null && !isCi
val signingPath = signingFile.path
tasks.matching { it.name == "packageRelease" }.configureEach {
    doFirst {
        if (missingReleaseKey) {
            throw GradleException(
                "Hiányzik az aláíró kulcs: $signingPath (és a release.jks). Állítsd vissza a mentésből; " +
                    "új kulccsal aláírt APK nem frissíti a telepített alkalmazást. Lásd README → Aláírás.",
            )
        }
    }
}
