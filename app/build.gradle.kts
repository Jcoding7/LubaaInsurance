plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.example.lubaainsurance"
    compileSdk {
        version = release(36)
    }

    defaultConfig {
        applicationId = "com.example.lubaainsurance"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Inject Google Maps API key from root map.xml (not committed to VCS)
        val mapFile = rootProject.file("map.xml")
        val keyFromMapXml = mapFile.takeIf { it.exists() }?.readText()?.trim() ?: ""
        println("[Gradle] map.xml path: ${mapFile.absolutePath} exists=${mapFile.exists()} length=${if (mapFile.exists()) mapFile.readText().length else 0}")
        if (keyFromMapXml.isEmpty()) {
            println("[Gradle] GOOGLE_MAPS_API_KEY not found or empty. Maps will not render.")
        } else {
            println("[Gradle] GOOGLE_MAPS_API_KEY detected. Length=${keyFromMapXml.length}")
        }
        manifestPlaceholders["GOOGLE_MAPS_API_KEY"] = keyFromMapXml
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
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.play.services.maps)
    implementation(libs.play.services.location)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}