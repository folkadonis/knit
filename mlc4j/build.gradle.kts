// STUB — replace this entire mlc4j/ directory with the output of:
//   pip install mlc_llm
//   mlc_llm package --package-config mlc-package-config.json
// The real mlc4j built by that command drops a gradle subproject at dist/lib/mlc4j.
// Copy that folder here and the app will use the native GPU-accelerated engine.

plugins {
    id("java-library")
    alias(libs.plugins.kotlin.android) apply false
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    jvmToolchain(17)
}
