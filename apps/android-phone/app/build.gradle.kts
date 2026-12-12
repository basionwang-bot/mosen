plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val appIdProp = providers.gradleProperty("MOSEN_PHONE_APP_ID").orElse("com.mosen.phone").get()
val defaultServerUrlProp =
    providers.gradleProperty("MOSEN_PHONE_SERVER_URL")
        .orElse(providers.environmentVariable("MOSEN_PHONE_SERVER_URL"))
        .orElse("https://app.hermespet.cc")
        .get()
        .trim()
        .ifEmpty { "https://app.hermespet.cc" }
val releaseStoreFileProp =
    providers.gradleProperty("MOSEN_PHONE_STORE_FILE")
        .orElse(providers.environmentVariable("MOSEN_PHONE_STORE_FILE"))
        .orNull
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
val releaseStorePasswordProp =
    providers.gradleProperty("MOSEN_PHONE_STORE_PASSWORD")
        .orElse(providers.environmentVariable("MOSEN_PHONE_STORE_PASSWORD"))
        .orNull
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
val releaseKeyAliasProp =
    providers.gradleProperty("MOSEN_PHONE_KEY_ALIAS")
        .orElse(providers.environmentVariable("MOSEN_PHONE_KEY_ALIAS"))
        .orNull
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
val releaseKeyPasswordProp =
    providers.gradleProperty("MOSEN_PHONE_KEY_PASSWORD")
        .orElse(providers.environmentVariable("MOSEN_PHONE_KEY_PASSWORD"))
        .orNull
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

android {
    namespace = "com.mosen.phone"
    compileSdk = 36

    defaultConfig {
        applicationId = appIdProp
        minSdk = 29
        targetSdk = 36
        versionCode = 4
        versionName = "0.4.0"

        buildConfigField("String", "DEFAULT_SERVER_URL", "\"${defaultServerUrlProp.replace("\"", "\\\"")}\"")
    }

    val hasReleaseSigning =
        releaseStoreFileProp != null &&
            releaseStorePasswordProp != null &&
            releaseKeyAliasProp != null &&
            releaseKeyPasswordProp != null

    if (hasReleaseSigning) {
        signingConfigs {
            create("release") {
                storeFile = file(releaseStoreFileProp!!)
                storePassword = releaseStorePasswordProp
                keyAlias = releaseKeyAliasProp
                keyPassword = releaseKeyPasswordProp
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // Uses configured release keystore when provided, otherwise debug keystore for local sideloading.
            signingConfig =
                if (hasReleaseSigning) {
                    signingConfigs.getByName("release")
                } else {
                    signingConfigs.getByName("debug")
                }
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
        aidl = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("junit:junit:4.13.2")
}
