plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val muninnApiBaseUrl = providers.gradleProperty("muninnApiBaseUrl").orElse("http://10.0.2.2:5000")
val muninnOidcIssuerUrl = providers.gradleProperty("muninnOidcIssuerUrl").orElse("http://10.0.2.2:18180/realms/master")
val muninnOidcClientId = providers.gradleProperty("muninnOidcClientId").orElse("muninn-android")
val muninnOidcRedirectUri = providers.gradleProperty("muninnOidcRedirectUri").orElse("com.muninn.app:/oauth2redirect")

android {
    namespace = "app.muninn.capture"
    compileSdk = 35

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        applicationId = "app.muninn.capture"
        buildConfigField("String", "MUNINN_API_BASE_URL", "\"${muninnApiBaseUrl.get()}\"")
        buildConfigField("String", "MUNINN_OIDC_ISSUER_URL", "\"${muninnOidcIssuerUrl.get()}\"")
        buildConfigField("String", "MUNINN_OIDC_CLIENT_ID", "\"${muninnOidcClientId.get()}\"")
        buildConfigField("String", "MUNINN_OIDC_REDIRECT_URI", "\"${muninnOidcRedirectUri.get()}\"")
        manifestPlaceholders["appAuthRedirectScheme"] = "com.muninn.app"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui:1.7.8")
    implementation("androidx.compose.ui:ui-tooling-preview:1.7.8")
    implementation("androidx.compose.material3:material3:1.3.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("net.openid:appauth:0.11.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
}
