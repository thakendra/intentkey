import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

fun stringProperty(name: String): String =
    (project.findProperty(name) as String?) ?: error("Missing Gradle property $name")

fun quoted(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

android {
    namespace = "ai.intentkey"
    compileSdk = 36

    defaultConfig {
        // The application id matches Google Play Console.
        applicationId = "com.intentkeyboard"
        minSdk = 26
        targetSdk = 36
        versionCode = 5
        versionName = "1.2.2"

        buildConfigField("boolean", "ENABLE_SUBSCRIPTIONS", stringProperty("intentkeyEnableSubscriptions"))
        buildConfigField("String", "PLUS_PRODUCT_ID", quoted(stringProperty("intentkeyPlusProductId")))
        buildConfigField("String", "SUPPORT_EMAIL", quoted(stringProperty("intentkeySupportEmail")))
        buildConfigField("String", "PRIVACY_POLICY_URL", quoted(stringProperty("intentkeyPrivacyPolicyUrl")))
    }

    signingConfigs {
        // Release signing comes from properties or the environment, never from the repository.
        val storeFile = (project.findProperty("intentkeyKeystore") as String?) ?: System.getenv("INTENTKEY_KEYSTORE")
        if (storeFile != null) {
            create("release") {
                this.storeFile = file(storeFile)
                storePassword = (project.findProperty("intentkeyKeystorePassword") as String?) ?: System.getenv("INTENTKEY_KEYSTORE_PASSWORD")
                keyAlias = (project.findProperty("intentkeyKeyAlias") as String?) ?: System.getenv("INTENTKEY_KEY_ALIAS")
                keyPassword = (project.findProperty("intentkeyKeyPassword") as String?) ?: System.getenv("INTENTKEY_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "API_BASE_URL", quoted(stringProperty("intentkeyDebugApiUrl")))
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("String", "API_BASE_URL", quoted(stringProperty("intentkeyReleaseApiUrl")))
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    androidResources {
        // Per-app language list is generated from the translated resources that exist.
        generateLocaleConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/versions/9/OSGI-INF/MANIFEST.MF")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.emoji2.emojipicker)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.kotlinx.coroutines.android)
    // Gemini Nano on supported phones, through Android AICore.
    implementation(libs.mlkit.genai.proofreading)
    implementation(libs.mlkit.genai.rewriting)
    implementation(libs.kotlinx.coroutines.guava)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.billing.ktx)

    testImplementation(libs.junit)
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
