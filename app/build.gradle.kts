plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.example.djirc2joysender"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.example.djirc2joysender"
        minSdk = 30
        targetSdk = 36
        // v0.1.4 补丁修复版：版本名仍是 0.1.4，versionCode 16 方便覆盖安装
        versionCode = 16
        versionName = "0.1.4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            // v0.1.3：开启代码压缩 + 资源压缩，并沿用 debug 签名（当前 v0.1.2 也是 debug 证书签的，可直接覆盖安装）
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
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
}

dependencies {
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)

    // v0.1.3：已移除大疆 MSDK V5（dji-sdk-v5-aircraft / provided / networkImp）
    // 摇杆改走 RC2 本机 127.0.0.1:40007（见 Rc331Input.kt），不再依赖大疆 SDK / AppKey。
}

