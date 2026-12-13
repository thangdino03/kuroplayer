pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "KuroAudio"

include(":shared")
include(":desktopApp")

fun hasAndroidSdk(rootDir: File): Boolean {
    val envHome = System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
    if (!envHome.isNullOrBlank() && File(envHome).isDirectory) {
        return true
    }
    val localProps = File(rootDir, "local.properties")
    if (localProps.isFile) {
        val props = java.util.Properties()
        localProps.inputStream().use { props.load(it) }
        val sdkDir = props.getProperty("sdk.dir")
        if (!sdkDir.isNullOrBlank() && File(sdkDir).isDirectory) {
            return true
        }
    }
    return false
}

if (hasAndroidSdk(rootDir)) {
    include(":androidApp")
}
