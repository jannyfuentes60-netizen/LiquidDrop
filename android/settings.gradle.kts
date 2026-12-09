pluginManagement {
    val flutterSdkPath =
        run {
            val properties = java.util.Properties()
            file("local.properties").inputStream().use { properties.load(it) }
            val flutterSdkPath = properties.getProperty("flutter.sdk")
            require(flutterSdkPath != null) { "flutter.sdk not set in local.properties" }
            flutterSdkPath
        }

    includeBuild("$flutterSdkPath/packages/flutter_tools/gradle")

    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("dev.flutter.flutter-plugin-loader") version "1.0.0"
    id("com.android.application") version "9.1.0" apply false
    id("org.jetbrains.kotlin.android") version "2.4.0" apply false
    // KSP (Room) y kotlinx-serialization (DTOs del motor): KSP ya NO
    // usa el formato <kotlin>-<ksp> (2.4.0-2.0.2 no existe, 404 en
    // Maven Central; tampoco existe 2.4.0-1.0.0). La línea actual es
    // 2.3.x; se usa 2.3.14, la misma que la app Kotlin con Kotlin
    // 2.4.21 (verde en CI, runs 86-90). Verificado en Maven Central
    // (POM 2.3.14 → HTTP 200).
    id("com.google.devtools.ksp") version "2.3.14" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.0" apply false
}

include(":app")
