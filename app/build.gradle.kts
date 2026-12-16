import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

/**
 * 发布签名（可选）。
 *
 * 仓库里**不放** keystore：一旦公开，任何人都能签同包名覆盖安装。
 * 本地发版时手写一份 `keystore.properties`（已在 .gitignore 里）：
 *
 * ```
 * storeFile=/绝对路径/release.jks
 * storePassword=...
 * keyAlias=...
 * keyPassword=...
 * ```
 *
 * 没有这份文件时，release 构建照常能跑，只是不签名（CI 会退回 debug 包）。
 */
val keystoreProps = Properties()
val keystorePropsFile = rootProject.file("keystore.properties")
val hasKeystore = keystorePropsFile.isFile
if (hasKeystore) {
    FileInputStream(keystorePropsFile).use { keystoreProps.load(it) }
}

// ---------------------------------------------------------------------------
// 许可文档单点来源（0.19.0）
//
// 法务文本只维护仓库根目录一份：LICENSE / LICENSE-SCOPE.md / THIRD-PARTY-NOTICES.md。
// 构建时复制进 assets/legal/，App 的「许可与署名」页直接读这些文件，
// 因此 APK 里呈现的条款与仓库里的永远是同一份，不会各自漂移。
// ---------------------------------------------------------------------------
val copyLegalDocs by tasks.registering(Copy::class) {
    from(rootProject.file("LICENSE")) { rename { "LICENSE-MIT.txt" } }
    from(rootProject.file("LICENSE-SCOPE.md"))
    from(rootProject.file("THIRD-PARTY-NOTICES.md"))
    // 落到 assets/legal/ 下，和 LicenseActivity 里读取的路径一致
    into(layout.buildDirectory.dir("generated/legalDocs/legal"))
}

// ずん子系音源規約（voicevox_vvm_TERMS.txt 只是链接到它，本体必须随包，否则离线看不到）。
// 注意 Copy 的 per-source into 是相对任务 into 的，塞进上面那个任务会落到 legal/licenses/，
// 而 LicenseActivity 读的是 licenses/，所以单独一个任务。
val copyZunkoTerms by tasks.registering(Copy::class) {
    from(rootProject.file("licenses/ZUNKO-VOICE-TERMS.txt"))
    into(layout.buildDirectory.dir("generated/legalDocs/licenses"))
}

// jump3r 的 LGPL-2.1 全文。LGPL 要求「随二进制提供许可副本」，所以正文必须进包；
// 落点是 assets/legal/licenses/（LicenseActivity 的 Doc 表按这个路径读）。
val copyJump3rLicense by tasks.registering(Copy::class) {
    from(rootProject.file("licenses/JUMP3R-LGPL-2.1.txt"))
    into(layout.buildDirectory.dir("generated/legalDocs/legal/licenses"))
}

// 0.47.10：assets/models 与 assets/dict 被 .gitignore 忽略，干净检出/CI 构建会静默产出
// 「一个声库都加载不出来」的包（.low 实验包就是这么翻车的）。缺资产直接让构建失败。
listOf("models", "dict").forEach { name ->
    val dir = file("src/main/assets/$name")
    require(dir.isDirectory && dir.listFiles()?.isNotEmpty() == true) {
        "缺少 app/src/main/assets/$name：先取资产再打包，否则 APK 无法加载声库/词典"
    }
}

android {
    namespace = "com.styisme.voicevoxport"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.styisme.voicevoxport"
        minSdk = 26          // voicevoxcore-android 的 AAR 声明 minSdkVersion 26（OS.setenv 需要）
        targetSdk = 34
        versionCode = 77
        versionName = "0.47.10"

        // ABI 交给下面的 splits 处理：arm64-v8a 出真机包，x86_64 出模拟器包。
    }

    signingConfigs {
        if (hasKeystore) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    sourceSets {
        // 用显式 File 而不是 Provider：AGP 的 assets.srcDir 对懒加载目录支持不一致，
        // 显式路径 + preBuild 依赖最稳（已实测会进 APK）。
        getByName("main").assets.srcDir(
            layout.buildDirectory.dir("generated/legalDocs").get().asFile,
        )
    }

    // release 会把 lintVital 挂在打包链上，但它要额外下载 lint-gradle，离线环境编不动；
    // 本项目没有 lint baseline，且从未在 gate 里跑过 lint（见 docs/DEVELOPMENT-CONSTRAINTS.md），
    // 所以这里显式关掉，保证 `assembleRelease` 在离线环境也能出包。
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // 没配 keystore 时保持未签名：只用于验证打包，不能直接安装。
            if (hasKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    // 生成目录必须在打包前就绪
    tasks.named("preBuild") { dependsOn(copyLegalDocs, copyZunkoTerms, copyJump3rLicense) }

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

    // MP3 导出：LAME 3.98.4 的纯 Java 移植（LGPL-2.1），见 THIRD-PARTY-NOTICES.md。
    // 不进 Maven 依赖而是放 app/libs：CI 是 --offline 构建，外部仓库拉不到就会直接失败。
    implementation(files("libs/jump3r-1.0.5.jar"))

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
    // 单测里要真跑 JSON：android.jar 的 org.json 是 mock 过的，put/opt 全抛 not mocked。
    // 只为单元测试编译路径服务，不会进 APK（release 只依赖 libs/ 里的 jar）。
    testImplementation(files("testlibs/json-20240303.jar"))
}