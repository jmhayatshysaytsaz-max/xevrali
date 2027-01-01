import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Escape Gradle-provided secrets and endpoints before embedding them in generated Java strings.
fun buildConfigString(value: String): String =
    "\"" + value.replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "\\r") + "\""

android {
    namespace = "digital.bahram.ziruli"
    compileSdk = 36

    defaultConfig {
        applicationId = "digital.bahram.gconnect"
        minSdk = 23
        targetSdk = 36
        // ARM64-only test APK for Galaxy A15.
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 1
        versionName = "0.1.0"
                buildConfigField("String", "SUPABASE_URL", buildConfigString(providers.gradleProperty("SUPABASE_URL").orElse("https://nbnymappdkxwtmyeheyu.supabase.co").get()))
                buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", buildConfigString(providers.gradleProperty("SUPABASE_PUBLISHABLE_KEY").orElse("sb_publishable_MmBigStBnWH896PvwnD8TA_eZcg3ZuG").get()))
                buildConfigField("String", "TURN_URL", buildConfigString(providers.gradleProperty("TURN_URL").orElse("").get()))
                buildConfigField("String", "TURN_URLS", buildConfigString(providers.gradleProperty("TURN_URLS").orElse("").get()))
                val turnOnlySetting = providers.gradleProperty("TURN_ONLY").orElse("false").get().toBooleanStrictOrNull()
                    ?: throw GradleException("TURN_ONLY must be exactly true or false.")
                buildConfigField("boolean", "TURN_ONLY", turnOnlySetting.toString())
                buildConfigField("String", "TURN_USERNAME", buildConfigString(providers.gradleProperty("TURN_USERNAME").orElse("").get()))
                buildConfigField("String", "TURN_PASSWORD", buildConfigString(providers.gradleProperty("TURN_PASSWORD").orElse("").get()))
                buildConfigField("String", "FIREBASE_APP_ID", buildConfigString(providers.gradleProperty("FIREBASE_APP_ID").orElse("").get()))
                buildConfigField("String", "FIREBASE_API_KEY", buildConfigString(providers.gradleProperty("FIREBASE_API_KEY").orElse("").get()))
                buildConfigField("String", "FIREBASE_PROJECT_ID", buildConfigString(providers.gradleProperty("FIREBASE_PROJECT_ID").orElse("").get()))
                buildConfigField("String", "FIREBASE_SENDER_ID", buildConfigString(providers.gradleProperty("FIREBASE_SENDER_ID").orElse("").get()))
    }


    val releaseRequested = gradle.startParameter.taskNames.any {
        it.contains("assembleRelease", ignoreCase = true) ||
            it.contains("bundleRelease", ignoreCase = true) ||
            it.endsWith(":app:packageRelease", ignoreCase = true)
    }
    val keystoreBase64 = providers.environmentVariable("GCONNECT_KEYSTORE_BASE64").orNull
    val keystorePassword = providers.environmentVariable("GCONNECT_KEYSTORE_PASSWORD").orNull
    val keyAliasValue = providers.environmentVariable("GCONNECT_KEY_ALIAS").orNull
    val keyPasswordValue = providers.environmentVariable("GCONNECT_KEY_PASSWORD").orNull
    val signingValuesPresent = listOf(
        keystoreBase64, keystorePassword, keyAliasValue, keyPasswordValue
    ).all { !it.isNullOrBlank() }

    if (releaseRequested && !signingValuesPresent) {
        throw GradleException(
            "Signed GConnect release requires GCONNECT_KEYSTORE_BASE64, " +
                "GCONNECT_KEYSTORE_PASSWORD, GCONNECT_KEY_ALIAS and GCONNECT_KEY_PASSWORD."
        )
    }

    val releaseKeystore = layout.buildDirectory.file("secure/gconnect-release.jks").get().asFile
    if (signingValuesPresent) {
        releaseKeystore.parentFile.mkdirs()
        releaseKeystore.writeBytes(Base64.getDecoder().decode(requireNotNull(keystoreBase64)))
    }

    signingConfigs {
        create("release") {
            if (signingValuesPresent) {
                storeFile = releaseKeystore
                storePassword = keystorePassword
                keyAlias = keyAliasValue
                keyPassword = keyPasswordValue
            }
        }
    }
    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
        }
    }

    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.activity:activity-compose:1.12.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("com.squareup.okhttp3:okhttp:5.3.2")
    implementation("com.google.firebase:firebase-messaging:24.1.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.github.webrtc-sdk:android:150.7871.10")
    debugImplementation("androidx.compose.ui:ui-tooling")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
}
