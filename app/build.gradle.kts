plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.styisme.voicevoxport"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.styisme.voicevoxport"
        minSdk = 26          // voicevoxcore-android 的 AAR 声明 minSdkVersion 26（OS.setenv 需要）
        targetSdk = 34
        versionCode = 19
        versionName = "0.18.0"

        // ABI 交给下面的 splits 处理：arm64-v8a 出真机包，x86_64 出模拟器包。
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // 未配置签名，release 仅用于验证打包；安装请用 debug 或自行补 signingConfig。
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    // .vvm 本身就是压缩容器，再压一遍没有意义，直接原样打包，加快首启拷贝。
    // 词典（sys.dic 有 100MB 左右）压缩率很高，必须让 aapt 正常压缩，否则包会白胖 60MB+。
    androidResources {
        noCompress += listOf("vvm")
    }

    // x86_64 只为模拟器存在，和 arm64 各自出一个包，别塞进同一个 APK。
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = false
        }
    }

    // 让 .so 落到 nativeLibraryDir，Onnxruntime 才能用绝对路径 dlopen。
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    buildFeatures {
        viewBinding = true
    }
}

dependencies {
    // VOICEVOX CORE 官方 Android 绑定（JNI 层已内置 libvoicevox_core）
    implementation("jp.hiroshiba.voicevoxcore:voicevoxcore-android:0.17.1@aar")

    // AAR 的运行时依赖（flatDir 拿不到 pom，必须手写）
    implementation("com.google.code.gson:gson:2.10.1")
    implementation("jakarta.validation:jakarta.validation-api:3.0.2")
    implementation("jakarta.annotation:jakarta.annotation-api:2.1.1")

    // VOICEVOX CORE 0.17.1 的 .vvm 是 "vv-bin" 量化格式，官方（微软）的 onnxruntime-android
    // 不认这个格式，必须用 VOICEVOX 自建的 voicevox_onnxruntime：
    //   https://github.com/VOICEVOX/onnxruntime-builder/releases/tag/voicevox_onnxruntime-1.17.3
    // 已按 ABI 放进 app/src/main/jniLibs/<abi>/libvoicevox_onnxruntime.so，
    // 因此这里不能再依赖 com.microsoft.onnxruntime:onnxruntime-android，否则包内会多一份 .so。

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    testImplementation("junit:junit:4.13.2")
}