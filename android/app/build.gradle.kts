plugins {
    id("com.android.application")
    // The Flutter Gradle Plugin must be applied after the Android and Kotlin Gradle plugins.
    id("dev.flutter.flutter-gradle-plugin")
}

android {
    // applicationId NUEVO (decisión del usuario 2026-12-08 19:30 CST):
    // djfaraon.pocoyitube.music — app DISTINTA en Android, NO instala
    // encima de la versión Kotlin (com.aistudio.liquiddrop.vrmxkp).
    // Misma firma (keystore SHA-256 72:6B:…:90:42), así que Play Protect
    // la trata igual que a la Kotlin (diálogo "Instalar de todos modos").
    namespace = "djfaraon.pocoyitube.music"
    compileSdk = flutter.compileSdkVersion
    ndkVersion = flutter.ndkVersion

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        applicationId = "djfaraon.pocoyitube.music"
        // minSdk 24: lo exige el motor nativo (InnerTubeX / yt-dlp) en fase 2.
        minSdk = 24
        targetSdk = flutter.targetSdkVersion
        // versionCode/versionName vienen de pubspec.yaml (2.0.0+1).
        versionCode = flutter.versionCode
        versionName = flutter.versionName
    }

    signingConfigs {
        // FIRMA FIJA (mismo patrón que la versión Kotlin v1.5.1+):
        // el workflow decodifica el secreto KEYSTORE_BASE64 en
        // ~/.android/debug.keystore antes de compilar. Sin ese archivo,
        // el build local usa el debug keystore por defecto de Flutter.
        create("fixedDebug") {
            storeFile = file("${System.getProperty("user.home")}/.android/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            val fixedKeystore = File(System.getProperty("user.home"), ".android/debug.keystore")
            if (fixedKeystore.exists()) {
                signingConfig = signingConfigs.getByName("fixedDebug")
            }
        }
        release {
            // TODO (fase 6, release 2.0 pública): signingConfig release
            // con el mismo keystore. Por ahora la 2.0 pública es debug,
            // como todas las versiones 1.x.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

flutter {
    source = "../.."
}
