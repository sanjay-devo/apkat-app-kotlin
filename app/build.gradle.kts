import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.google.services) apply false
}

// app/google-services.json is committed (Firebase project "apkat-app", Android app "com.apkat.app").
// It contains only public client identifiers; access is enforced by the Realtime Database rules.
// If it is missing, the project still compiles, but the app shows a "Firebase is not configured"
// screen at runtime.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
} else {
    logger.warn(
        "Apkat: app/google-services.json is missing. Copy it from the Firebase console " +
            "(see google-services.json.template and README.md). Building without Firebase config."
    )
}

// Release signing comes from keystore.properties (git-ignored) or environment variables.
// Nothing secret is ever stored in this repository.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(key: String, env: String): String? =
    (keystoreProps.getProperty(key) ?: System.getenv(env))?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingValue("storeFile", "APKAT_KEYSTORE_FILE")
val hasReleaseSigning = releaseStoreFile != null &&
    signingValue("storePassword", "APKAT_KEYSTORE_PASSWORD") != null &&
    signingValue("keyAlias", "APKAT_KEY_ALIAS") != null &&
    signingValue("keyPassword", "APKAT_KEY_PASSWORD") != null

android {
    namespace = "com.apkat.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.apkat.app"
        minSdk = 24
        targetSdk = 34
        versionCode = 20
        versionName = "1.0.19"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true

        buildConfigField("String", "RTDB_URL", "\"https://apkat-app-default-rtdb.firebaseio.com\"")
        buildConfigField("String", "FIREBASE_PROJECT_ID", "\"apkat-app\"")
        buildConfigField("String", "PRIVACY_POLICY_VERSION", "\"2026-01\"")
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile!!)
                storePassword = signingValue("storePassword", "APKAT_KEYSTORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "APKAT_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "APKAT_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth.ktx)
    implementation(libs.firebase.database.ktx)
    implementation(libs.firebase.messaging.ktx)
    implementation(libs.play.services.location)

    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
}
