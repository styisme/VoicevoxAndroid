pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // VOICEVOX CORE 的 Android 版 AAR 没有发布到 Maven Central，
        // 这里直接以本地 flatDir 形式引用 app/libs/*.aar。
        flatDir { dirs("app/libs") }
    }
}

rootProject.name = "VoicevoxAndroid"
include(":app")