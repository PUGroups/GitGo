plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Public identifier of your GitHub OAuth App (not a secret). Empty = the app asks for it.
val oauthClientId = (System.getenv("OAUTH_CLIENT_ID") ?: "").filter { it.isLetterOrDigit() || it == '.' }

// Release signing key, supplied by CI from repository secrets. The same key every time = updates install over the old app.
val keystorePath: String? = System.getenv("KEYSTORE_FILE")

android {
    namespace = "com.gitpusher.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.gitpusher.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 100 + (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0)
        versionName = "3.40.0"
        buildConfigField("String", "OAUTH_CLIENT_ID", "\"$oauthClientId\"")
    }
    if (keystorePath != null) {
        signingConfigs {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = "gitpusher"
                keyPassword = System.getenv("KEYSTORE_PASSWORD")
            }
        }
        buildTypes { getByName("release") { signingConfig = signingConfigs.getByName("release") } }
    }
    lint { checkReleaseBuilds = false }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation-core")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
}
