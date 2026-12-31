plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "digital.bahram.ziruli"
    compileSdk = 36

    defaultConfig {
        applicationId = "digital.bahram.ziruli"
        minSdk = 23
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 1
        versionName = "0.1.0"
                buildConfigField("String", "SUPABASE_URL", "\"${providers.gradleProperty("SUPABASE_URL").orElse("https://nbnymappdkxwtmyeheyu.supabase.co").get()}\"")
                buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"${providers.gradleProperty("SUPABASE_PUBLISHABLE_KEY").orElse("sb_publishable_MmBigStBnWH896PvwnD8TA_eZcg3ZuG").get()}\"")
                buildConfigField("String", "TURN_URL", "\"${providers.gradleProperty("TURN_URL").orElse("").get()}\"")
                buildConfigField("String", "TURN_URLS", "\"${providers.gradleProperty("TURN_URLS").orElse("").get()}\"")
                buildConfigField("boolean", "TURN_ONLY", "${providers.gradleProperty("TURN_ONLY").orElse("false").get()}")
                buildConfigField("String", "TURN_USERNAME", "\"${providers.gradleProperty("TURN_USERNAME").orElse("").get()}\"")
                buildConfigField("String", "TURN_PASSWORD", "\"${providers.gradleProperty("TURN_PASSWORD").orElse("").get()}\"")
                buildConfigField("String", "FIREBASE_APP_ID", "\"${providers.gradleProperty("FIREBASE_APP_ID").orElse("").get()}\"")
                buildConfigField("String", "FIREBASE_API_KEY", "\"${providers.gradleProperty("FIREBASE_API_KEY").orElse("").get()}\"")
                buildConfigField("String", "FIREBASE_PROJECT_ID", "\"${providers.gradleProperty("FIREBASE_PROJECT_ID").orElse("").get()}\"")
                buildConfigField("String", "FIREBASE_SENDER_ID", "\"${providers.gradleProperty("FIREBASE_SENDER_ID").orElse("").get()}\"")
    }

    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.activity:activity-compose:1.12.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("com.squareup.okhttp3:okhttp:5.3.2")
    // Matrix Rust Crypto SDK (Apache-2.0): audited E2EE primitives and Olm/Megolm state machine.
    implementation("org.matrix.rustcomponents:crypto-android:26.12.17")
    implementation("com.google.firebase:firebase-messaging:24.1.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.github.webrtc-sdk:android:150.7871.10")
    debugImplementation("androidx.compose.ui:ui-tooling")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
}
