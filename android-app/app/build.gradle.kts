import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val localProps = Properties().apply {
    val moduleLocal = project.file("../local.properties")
    val rootLocal = rootProject.file("local.properties")
    val targetFile = if (moduleLocal.exists()) moduleLocal else rootLocal
    if (targetFile.exists()) {
        targetFile.inputStream().use { load(it) }
    }
}

fun configProp(key: String, defaultValue: String = ""): String {
    val fromLocal = localProps.getProperty(key)
    val fromGradle = project.findProperty(key) as String?
    val fromEnv = System.getenv("MONLYCEE_$key") ?: System.getenv(key)
    return (fromLocal ?: fromGradle ?: fromEnv ?: defaultValue).trim()
}

fun escapeBuildConfig(value: String): String {
    val escaped = value.replace("\\", "\\\\").replace("\"", "\\\"")
    return "\"$escaped\""
}

android {
    namespace = "fr.monlycee.kiosk"
    compileSdk = 35

    base {
        archivesName.set("monlycee")
    }

    defaultConfig {
        applicationId = "fr.monlycee.kiosk"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"

        buildConfigField("String", "SERVER_URL", escapeBuildConfig(configProp("SERVER_URL")))
        buildConfigField("String", "API_KEY", escapeBuildConfig(configProp("API_KEY")))
        buildConfigField("String", "PARENT_PIN", escapeBuildConfig(configProp("PARENT_PIN", "0000")))
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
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
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
