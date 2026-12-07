pluginManagement {
  repositories {
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
        includeGroupByRegex("androidx.*")
      }
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    mavenCentral()
    // JitPack (v1.9): InnerTubeX + QuackJS, la librería de streaming
    // que usa BitChord. Solo esos dos grupos salen de JitPack.
    maven("https://jitpack.io") {
      content {
        includeGroup("com.github.MetrolistGroup.innertubex")
        includeGroup("com.github.MetrolistGroup.quackjs")
      }
    }
  }
}

rootProject.name = "LiquidDrop"

include(":app")
