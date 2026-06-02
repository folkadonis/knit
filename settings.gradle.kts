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
        // sherpa-onnx (on-device STT/TTS/VAD) publishes its prebuilt Android
        // AAR — with bundled arm64 .so — through JitPack.
        maven { url = uri("https://jitpack.io") }
    }
}
rootProject.name = "Knit"
include(":app")
include(":llama")
include(":mlc4j")
