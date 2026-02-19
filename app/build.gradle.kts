import java.util.Properties

val props = Properties().apply {
    load(rootProject.file("local.properties").inputStream())
}
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    kotlin("plugin.serialization") version "2.1.0"
    id("androidx.navigation.safeargs.kotlin") version "2.9.5"
    id("com.google.gms.google-services") version "4.4.4"
}

android {
    namespace = "com.wasiprotect.camerawasi"
    compileSdk {
        version = release(36)
    }

    defaultConfig {
        applicationId = "com.wasiprotect.camerawasi"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Inject API keys and bucket id from local.properties
        buildConfigField("String", "APP_KEY_ID", "${props.getProperty("BACKBLAZE_APP_KEY_ID")}")
        buildConfigField("String", "APP_KEY", "${props.getProperty("BACKBLAZE_APP_KEY")}")
        buildConfigField("String", "BUCKET_ID", "${props.getProperty("BACKBLAZE_BUCKET_ID")}")
        val enableBackblaze = props.getProperty("ENABLE_BACKBLAZE", "false").toBoolean()
        buildConfigField("boolean", "ENABLE_BACKBLAZE", enableBackblaze.toString())
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        // Support for Java 8 and Amplify features
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    kotlinOptions {
        jvmTarget = "1.8"
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/license.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/notice.txt",
                "META-INF/ASL2.0",
                "META-INF/*.kotlin_module"
            )
        }
    }

    buildFeatures {
        viewBinding = true
        mlModelBinding = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.legacy.support.v4)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.camera.view)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.3")

    val lifecycleVersion = "2.9.4"
    val navVersion = "2.9.5"
    val cameraxVersion = "1.1.0-beta01"
    val tensorflowVersion = "0.4.0"
    val media3Version = "1.8.0"

    // ViewModel
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:${lifecycleVersion}")
    // LiveData
    implementation("androidx.lifecycle:lifecycle-livedata-ktx:${lifecycleVersion}")
    // Views/Fragments navigation
    implementation("androidx.navigation:navigation-fragment:${navVersion}")
    implementation("androidx.navigation:navigation-ui:${navVersion}")

    // CameraX dependencies
    implementation("androidx.camera:camera-core:${cameraxVersion}")
    implementation("androidx.camera:camera-camera2:${cameraxVersion}")
    implementation("androidx.camera:camera-lifecycle:${cameraxVersion}")
    implementation("androidx.camera:camera-video:${cameraxVersion}")

    implementation("androidx.camera:camera-view:${cameraxVersion}")
    implementation("androidx.camera:camera-extensions:${cameraxVersion}")

    // TensorFlow Lite dependencies
    implementation("org.tensorflow:tensorflow-lite:2.16.1")
    implementation("org.tensorflow:tensorflow-lite-task-vision:${tensorflowVersion}")
    implementation("org.tensorflow:tensorflow-lite-support:${tensorflowVersion}")
    implementation("org.tensorflow:tensorflow-lite-metadata:${tensorflowVersion}")

    // Firebase
    implementation(platform("com.google.firebase:firebase-bom:34.6.0"))
    implementation("com.google.firebase:firebase-firestore")

    // Google Play Services Location
    implementation("com.google.android.gms:play-services-location:21.3.0")

    // Coroutines for Firebase and Play Services
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.7.3")

    //Amplify dependencies
    implementation("com.amplifyframework:core:2.30.0")
    implementation("com.amplifyframework:aws-auth-cognito:2.30.0")
    implementation("com.amplifyframework:aws-storage-s3:2.30.0")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("com.aventrix.jnanoid:jnanoid:2.0.0")

    // Media3 for video compression
    implementation("androidx.media3:media3-transformer:${media3Version}")
    implementation("androidx.media3:media3-effect:${media3Version}")
    // MLKit Pose Detection
    implementation("com.google.mlkit:pose-detection:18.0.0-beta5")
    // Amazon Interactive Video Service
    implementation("com.amazonaws:ivs-broadcast:1.38.0:stages@aar")

    // Retrofit (Cliente HTTP)
    implementation("com.squareup.retrofit2:retrofit:2.9.0")
    // Convertidor Gson (Para pasar de JSON a Objetos Kotlin)
    implementation("com.squareup.retrofit2:converter-gson:2.9.0")

    implementation("com.rabbitmq:amqp-client:5.21.0")
}