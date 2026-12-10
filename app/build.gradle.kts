plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.highwaydash.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.highwaydash.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 20
        versionName = "0.9.4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    // 기존 SLG·TCG·기록장·게임통·홈트와 같은 고정 debug keystore(SHA256 1C:DB:4F:63…)로 서명해
    // 이후 업데이트가 이 데모 위에 그대로 설치되게 한다.
    signingConfigs {
        val repoKeystore = file("debug.keystore")
        val homeDir = System.getenv("HOME") ?: System.getProperty("user.home")
        val homeKeystore = file("$homeDir/.android/debug.keystore")
        val keystore = when {
            repoKeystore.exists() -> repoKeystore
            homeKeystore.exists() -> homeKeystore
            else -> null
        }
        if (keystore != null) {
            getByName("debug") {
                storeFile = keystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildFeatures {
        compose = true
    }

    // v0.9.4: BGM 10곡(mp3, 약 32MB)을 assets 에 넣는다. mp3 는 압축 저장하면
    // assets.openFd() 로 바로 재생할 수 없으므로 무압축으로 포장한다.
    androidResources {
        noCompress += listOf("mp3")
    }

    testOptions {
        unitTests.all {
            it.maxHeapSize = "1024m"
            it.maxParallelForks = 1
            it.jvmArgs("-XX:ActiveProcessorCount=1", "-XX:MaxMetaspaceSize=320m")
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.activity:activity-compose:1.9.1")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material3:material3")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
}
