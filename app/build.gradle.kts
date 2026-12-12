import groovy.json.JsonSlurper

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Sync switches on automatically when app/google-services.json is present.
// We read the two values we need instead of using the Firebase SDK.
// Fallback: values in gradle.properties (they ship inside every APK anyway, so they aren't secret;
// access is protected by the Firestore rules in firestore.rules).
var fbApiKey = (findProperty("fbApiKey") as String?) ?: ""
var fbProjectId = (findProperty("fbProjectId") as String?) ?: ""
val gs = file("google-services.json")
if (gs.exists()) {
    @Suppress("UNCHECKED_CAST")
    val json = JsonSlurper().parse(gs) as Map<String, Any?>
    fbProjectId = ((json["project_info"] as Map<String, Any?>)["project_id"] as String?) ?: ""
    val client = (json["client"] as List<Map<String, Any?>>).firstOrNull()
    val keys = client?.get("api_key") as List<Map<String, Any?>>?
    fbApiKey = (keys?.firstOrNull()?.get("current_key") as String?) ?: ""
}

android {
    namespace = "com.amirfatima.habit"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.amirfatima.habit"
        minSdk = 26
        targetSdk = 35
        versionCode = 6
        versionName = "0.6"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "FB_API_KEY", "\"$fbApiKey\"")
        buildConfigField("String", "FB_PROJECT_ID", "\"$fbProjectId\"")
    }
    // Fixed key from CI (see build-apk.yml), so each new APK installs over the old one.
    val famirKey = file("famir.jks")
    val famirPass = System.getenv("FAMIR_KEY_PASS") ?: ""
    signingConfigs {
        if (famirKey.exists() && famirPass.isNotEmpty()) {
            create("famir") {
                storeFile = famirKey
                storePassword = famirPass
                keyAlias = "famir"
                keyPassword = famirPass
            }
        }
    }
    buildTypes {
        release { isMinifyEnabled = false }
        debug { signingConfigs.findByName("famir")?.let { signingConfig = it } }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isReturnDefaultValues = true }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(bom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation(bom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
