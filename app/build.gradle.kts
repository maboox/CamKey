import java.net.URL

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val runNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

android {
    namespace = "com.maboox.camkey"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.maboox.camkey"
        minSdk = 28
        targetSdk = 34
        versionCode = runNumber
        versionName = "1.0.$runNumber"
    }

    signingConfigs {
        create("camkey") {
            storeFile = rootProject.file("keystore/camkey.p12")
            storePassword = "camkey123"
            keyAlias = "camkey"
            keyPassword = "camkey123"
            storeType = "pkcs12"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("camkey")
        }
        debug {
            signingConfig = signingConfigs.getByName("camkey")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    androidResources { noCompress += listOf("task", "tflite") }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

// Downloads the MediaPipe hand model if it is not already present.
val modelFile = file("src/main/assets/hand_landmarker.task")
val downloadModel by tasks.registering {
    outputs.file(modelFile)
    doLast {
        if (!modelFile.exists()) {
            modelFile.parentFile.mkdirs()
            val url = URL("https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task")
            url.openStream().use { input -> modelFile.outputStream().use { out -> input.copyTo(out) } }
        }
    }
}
tasks.named("preBuild") { dependsOn(downloadModel) }

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    val camerax = "1.3.4"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("com.google.mediapipe:tasks-vision:0.10.14")
    testImplementation("junit:junit:4.13.2")
}
