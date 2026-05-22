# Plan 1: Runtime Spike & Skeleton — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a minimal Android app that downloads a GGUF model, loads it via llama.cpp in an isolated process, and streams a generated response to a typed message — proving on-device inference is fast enough before building anything else.

**Architecture:** Single-module Android app (Kotlin + Jetpack Compose + Hilt). A `:inference` process hosts a foreground service that owns the loaded model behind an `InferenceBackend` interface. Pure-Kotlin logic (catalog parsing, model recommendation, download pre-checks, prompt building) is unit-tested with strict TDD; native model loading and token streaming are verified on a real device.

**Tech Stack:** Kotlin 2.0, Jetpack Compose (Material 3), Hilt, Coroutines/Flow, kotlinx.serialization, WorkManager, llama.cpp Android bindings (vendored from the llama.cpp repo's `examples/llama.android` module), JUnit4 + kotlin.test + Robolectric.

---

## Prerequisites (one-time, before Task 1)

- [ ] **Install Android Studio** (Ladybug or newer) with the Android SDK (API 34+) and the **NDK** (r26+) and **CMake** via SDK Manager. The NDK is required because the llama.cpp bindings compile native code.
- [ ] **Confirm a test device or emulator.** A *physical* arm64 device with 6 GB+ RAM is strongly preferred — emulators do not represent real inference latency. Enable USB debugging.
- [ ] **Verify `git` is configured** (`git config user.name` and `user.email` set).

> NOTE: This plan assumes development happens inside Android Studio. The `./gradlew` commands below run from the project root on the command line; Windows users use `gradlew.bat`.

---

## File Structure (created across this plan)

```
app/
  build.gradle.kts                         # module config, dependencies
  src/main/
    AndroidManifest.xml                    # declares :inference process + FGS
    assets/
      model_catalog.json                   # static list of downloadable models
    java/com/privateai/gallery/
      App.kt                               # @HiltAndroidApp Application
      di/AppModule.kt                      # Hilt providers
      model/
        ModelSpec.kt                       # catalog entry data class
        ModelCatalog.kt                    # loads + parses model_catalog.json
        ModelRecommender.kt                # picks model by device RAM
        DownloadPreCheck.kt               # storage + network gating logic
        ModelDownloadWorker.kt             # WorkManager download (resumable)
      inference/
        InferenceBackend.kt                # interface our code depends on
        LlamaCppBackend.kt                 # wraps vendored llama.cpp bindings
        InferenceService.kt                # foreground service in :inference
        PromptBuilder.kt                   # assembles the prompt string
      ui/
        chat/ChatViewModel.kt              # streaming chat state
        chat/ChatScreen.kt                 # minimal Compose chat UI
        MainActivity.kt                    # @AndroidEntryPoint host
  src/test/java/com/privateai/gallery/     # JVM unit tests
  src/androidTest/java/com/privateai/gallery/  # instrumented tests
build.gradle.kts                           # root
settings.gradle.kts
gradle/libs.versions.toml                  # version catalog
```

---

## Task 1: Project skeleton

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`
- Create: `app/build.gradle.kts`
- Create: `app/src/main/AndroidManifest.xml`
- Create: `app/src/main/java/com/privateai/gallery/App.kt`
- Create: `app/src/main/java/com/privateai/gallery/ui/MainActivity.kt`

- [ ] **Step 1: Generate the base project in Android Studio**

Use Android Studio: New Project → "Empty Activity (Compose)" → package `com.privateai.gallery`, min SDK 26 (Android 8.0), language Kotlin, build config Kotlin DSL. This generates the Gradle wrapper, `settings.gradle.kts`, root `build.gradle.kts`, and `app/`.

- [ ] **Step 2: Add the version catalog**

Create `gradle/libs.versions.toml`:

```toml
[versions]
agp = "8.5.2"
kotlin = "2.0.20"
compose-bom = "2024.09.02"
hilt = "2.52"
ksp = "2.0.20-1.0.25"
coroutines = "1.9.0"
serialization = "1.7.3"
workmanager = "2.9.1"
lifecycle = "2.8.6"
robolectric = "4.13"
truth = "1.4.4"

[libraries]
androidx-core-ktx = { module = "androidx.core:core-ktx", version = "1.13.1" }
androidx-lifecycle-runtime-ktx = { module = "androidx.lifecycle:lifecycle-runtime-ktx", version.ref = "lifecycle" }
androidx-lifecycle-viewmodel-compose = { module = "androidx.lifecycle:lifecycle-viewmodel-compose", version.ref = "lifecycle" }
androidx-activity-compose = { module = "androidx.activity:activity-compose", version = "1.9.2" }
compose-bom = { module = "androidx.compose:compose-bom", version.ref = "compose-bom" }
compose-ui = { module = "androidx.compose.ui:ui" }
compose-material3 = { module = "androidx.compose.material3:material3" }
compose-ui-tooling-preview = { module = "androidx.compose.ui:ui-tooling-preview" }
compose-ui-tooling = { module = "androidx.compose.ui:ui-tooling" }
hilt-android = { module = "com.google.dagger:hilt-android", version.ref = "hilt" }
hilt-compiler = { module = "com.google.dagger:hilt-compiler", version.ref = "hilt" }
hilt-navigation-compose = { module = "androidx.hilt:hilt-navigation-compose", version = "1.2.0" }
coroutines-android = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-android", version.ref = "coroutines" }
coroutines-test = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-test", version.ref = "coroutines" }
serialization-json = { module = "org.jetbrains.kotlinx:kotlinx-serialization-json", version.ref = "serialization" }
workmanager = { module = "androidx.work:work-runtime-ktx", version.ref = "workmanager" }
junit = { module = "junit:junit", version = "4.13.2" }
truth = { module = "com.google.truth:truth", version.ref = "truth" }
robolectric = { module = "org.robolectric:robolectric", version.ref = "robolectric" }
androidx-test-core = { module = "androidx.test:core", version = "1.6.1" }
androidx-test-ext-junit = { module = "androidx.test.ext:junit", version = "1.2.1" }

[plugins]
android-application = { id = "com.android.application", version.ref = "agp" }
kotlin-android = { id = "org.jetbrains.kotlin.android", version.ref = "kotlin" }
kotlin-serialization = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }
ksp = { id = "com.google.devtools.ksp", version.ref = "ksp" }
hilt = { id = "com.google.dagger.hilt.android", version.ref = "hilt" }
```

- [ ] **Step 3: Configure `app/build.gradle.kts`**

```kotlin
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.privateai.gallery"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.privateai.gallery"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
    implementation(libs.workmanager)

    testImplementation(libs.junit)
    testImplementation(libs.truth)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.coroutines.test)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
```

- [ ] **Step 4: Create the Application class**

`app/src/main/java/com/privateai/gallery/App.kt`:

```kotlin
package com.privateai.gallery

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class App : Application()
```

- [ ] **Step 5: Wire the Application + permissions in the manifest**

Edit `app/src/main/AndroidManifest.xml` so the `<application>` uses `android:name=".App"` and add, above `<application>`:

```xml
<uses-permission android:name="android.permission.INTERNET" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
```

- [ ] **Step 6: Build to verify the skeleton compiles**

Run: `./gradlew :app:assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 7: Commit**

```bash
git add -A
git commit -m "feat: android project skeleton with compose + hilt"
```

---

## Task 2: Model catalog data model & parsing (TDD)

**Files:**
- Create: `app/src/main/java/com/privateai/gallery/model/ModelSpec.kt`
- Create: `app/src/main/java/com/privateai/gallery/model/ModelCatalog.kt`
- Create: `app/src/main/assets/model_catalog.json`
- Test: `app/src/test/java/com/privateai/gallery/model/ModelCatalogTest.kt`

- [ ] **Step 1: Write the failing test**

`app/src/test/java/com/privateai/gallery/model/ModelCatalogTest.kt`:

```kotlin
package com.privateai.gallery.model

import com.google.common.truth.Truth.assertThat
import kotlin.test.Test

class ModelCatalogTest {
    private val sampleJson = """
        {
          "models": [
            {
              "model_id": "qwen2.5-1.5b-instruct-q4_k_m",
              "display_name": "Qwen2.5 1.5B Instruct",
              "family": "qwen",
              "parameters_b": 1.5,
              "quantization": "Q4_K_M",
              "download_url": "https://example.com/qwen.gguf",
              "file_size_bytes": 1073741824,
              "context_length": 32768,
              "checksum_sha256": "abc123",
              "min_ram_gb": 4.0,
              "license": "Apache-2.0"
            }
          ]
        }
    """.trimIndent()

    @Test
    fun `parses catalog json into model specs`() {
        val catalog = ModelCatalog.parse(sampleJson)
        assertThat(catalog).hasSize(1)
        val spec = catalog.first()
        assertThat(spec.modelId).isEqualTo("qwen2.5-1.5b-instruct-q4_k_m")
        assertThat(spec.parametersB).isEqualTo(1.5)
        assertThat(spec.minRamGb).isEqualTo(4.0)
        assertThat(spec.license).isEqualTo("Apache-2.0")
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "*ModelCatalogTest*"`
Expected: FAIL — `ModelSpec` / `ModelCatalog` unresolved.

- [ ] **Step 3: Implement `ModelSpec`**

`app/src/main/java/com/privateai/gallery/model/ModelSpec.kt`:

```kotlin
package com.privateai.gallery.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ModelSpec(
    @SerialName("model_id") val modelId: String,
    @SerialName("display_name") val displayName: String,
    val family: String,
    @SerialName("parameters_b") val parametersB: Double,
    val quantization: String,
    @SerialName("download_url") val downloadUrl: String,
    @SerialName("file_size_bytes") val fileSizeBytes: Long,
    @SerialName("context_length") val contextLength: Int,
    @SerialName("checksum_sha256") val checksumSha256: String,
    @SerialName("min_ram_gb") val minRamGb: Double,
    val license: String,
)

@Serializable
data class CatalogRoot(val models: List<ModelSpec>)
```

- [ ] **Step 4: Implement `ModelCatalog`**

`app/src/main/java/com/privateai/gallery/model/ModelCatalog.kt`:

```kotlin
package com.privateai.gallery.model

import android.content.Context
import kotlinx.serialization.json.Json

object ModelCatalog {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(raw: String): List<ModelSpec> = json.decodeFromString<CatalogRoot>(raw).models

    fun loadFromAssets(context: Context): List<ModelSpec> =
        context.assets.open("model_catalog.json").bufferedReader().use { parse(it.readText()) }
}
```

- [ ] **Step 5: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "*ModelCatalogTest*"`
Expected: PASS.

- [ ] **Step 6: Create the real catalog asset**

`app/src/main/assets/model_catalog.json` (the 5-model launch set from the design; replace `download_url` and `checksum_sha256` with real HuggingFace GGUF URLs and computed SHA-256 values when finalizing):

```json
{
  "models": [
    {
      "model_id": "qwen2.5-1.5b-instruct-q4_k_m",
      "display_name": "Qwen2.5 1.5B Instruct",
      "family": "qwen",
      "parameters_b": 1.5,
      "quantization": "Q4_K_M",
      "download_url": "https://huggingface.co/REPLACE/qwen2.5-1.5b-instruct-q4_k_m.gguf",
      "file_size_bytes": 1073741824,
      "context_length": 32768,
      "checksum_sha256": "REPLACE_WITH_REAL_SHA256",
      "min_ram_gb": 4.0,
      "license": "Apache-2.0"
    },
    {
      "model_id": "llama-3.2-1b-instruct-q4_k_m",
      "display_name": "Llama 3.2 1B Instruct",
      "family": "llama",
      "parameters_b": 1.0,
      "quantization": "Q4_K_M",
      "download_url": "https://huggingface.co/REPLACE/llama-3.2-1b-instruct-q4_k_m.gguf",
      "file_size_bytes": 807403520,
      "context_length": 131072,
      "checksum_sha256": "REPLACE_WITH_REAL_SHA256",
      "min_ram_gb": 4.0,
      "license": "Llama-3.2-Community"
    },
    {
      "model_id": "gemma-2-2b-instruct-q4_k_m",
      "display_name": "Gemma 2 2B Instruct",
      "family": "gemma",
      "parameters_b": 2.0,
      "quantization": "Q4_K_M",
      "download_url": "https://huggingface.co/REPLACE/gemma-2-2b-it-q4_k_m.gguf",
      "file_size_bytes": 1717986918,
      "context_length": 8192,
      "checksum_sha256": "REPLACE_WITH_REAL_SHA256",
      "min_ram_gb": 6.0,
      "license": "Gemma-Terms"
    },
    {
      "model_id": "phi-3.5-mini-instruct-q4_k_m",
      "display_name": "Phi-3.5 Mini Instruct",
      "family": "phi",
      "parameters_b": 3.8,
      "quantization": "Q4_K_M",
      "download_url": "https://huggingface.co/REPLACE/phi-3.5-mini-instruct-q4_k_m.gguf",
      "file_size_bytes": 2469606195,
      "context_length": 131072,
      "checksum_sha256": "REPLACE_WITH_REAL_SHA256",
      "min_ram_gb": 6.0,
      "license": "MIT"
    },
    {
      "model_id": "qwen2.5-7b-instruct-q4_k_m",
      "display_name": "Qwen2.5 7B Instruct",
      "family": "qwen",
      "parameters_b": 7.0,
      "quantization": "Q4_K_M",
      "download_url": "https://huggingface.co/REPLACE/qwen2.5-7b-instruct-q4_k_m.gguf",
      "file_size_bytes": 4683075584,
      "context_length": 131072,
      "checksum_sha256": "REPLACE_WITH_REAL_SHA256",
      "min_ram_gb": 8.0,
      "license": "Apache-2.0"
    }
  ]
}
```

- [ ] **Step 7: Commit**

```bash
git add -A
git commit -m "feat: model catalog parsing + launch catalog asset"
```

---

## Task 3: Model recommendation by device RAM (TDD)

**Files:**
- Create: `app/src/main/java/com/privateai/gallery/model/ModelRecommender.kt`
- Test: `app/src/test/java/com/privateai/gallery/model/ModelRecommenderTest.kt`

- [ ] **Step 1: Write the failing test**

`app/src/test/java/com/privateai/gallery/model/ModelRecommenderTest.kt`:

```kotlin
package com.privateai.gallery.model

import com.google.common.truth.Truth.assertThat
import kotlin.test.Test

class ModelRecommenderTest {
    private val catalog = listOf(
        spec("tiny", paramsB = 1.0, minRam = 4.0),
        spec("mid", paramsB = 3.0, minRam = 6.0),
        spec("big", paramsB = 7.0, minRam = 8.0),
    )

    private fun spec(id: String, paramsB: Double, minRam: Double) = ModelSpec(
        modelId = id, displayName = id, family = "x", parametersB = paramsB,
        quantization = "Q4_K_M", downloadUrl = "u", fileSizeBytes = 1, contextLength = 4096,
        checksumSha256 = "c", minRamGb = minRam, license = "Apache-2.0",
    )

    @Test fun `picks largest model that fits 8gb device`() {
        assertThat(ModelRecommender.recommend(catalog, totalRamBytes = 8L * 1_000_000_000).modelId)
            .isEqualTo("big")
    }

    @Test fun `picks mid model on 6gb device`() {
        assertThat(ModelRecommender.recommend(catalog, totalRamBytes = 6L * 1_000_000_000).modelId)
            .isEqualTo("mid")
    }

    @Test fun `picks tiny model on 4gb device`() {
        assertThat(ModelRecommender.recommend(catalog, totalRamBytes = 4L * 1_000_000_000).modelId)
            .isEqualTo("tiny")
    }

    @Test fun `falls back to smallest when device is below all minimums`() {
        assertThat(ModelRecommender.recommend(catalog, totalRamBytes = 2L * 1_000_000_000).modelId)
            .isEqualTo("tiny")
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "*ModelRecommenderTest*"`
Expected: FAIL — `ModelRecommender` unresolved.

- [ ] **Step 3: Implement `ModelRecommender`**

`app/src/main/java/com/privateai/gallery/model/ModelRecommender.kt`:

```kotlin
package com.privateai.gallery.model

object ModelRecommender {
    /** Picks the largest model whose minRamGb fits the device, conservatively.
     *  totalMem is approximate, so we never recommend above the device's reported RAM.
     *  Falls back to the smallest model if nothing fits. */
    fun recommend(catalog: List<ModelSpec>, totalRamBytes: Long): ModelSpec {
        require(catalog.isNotEmpty()) { "catalog must not be empty" }
        val ramGb = totalRamBytes / 1_000_000_000.0
        return catalog.filter { it.minRamGb <= ramGb }.maxByOrNull { it.parametersB }
            ?: catalog.minByOrNull { it.parametersB }!!
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "*ModelRecommenderTest*"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "feat: device-RAM-aware model recommendation"
```

---

## Task 4: Download pre-check logic (TDD)

**Files:**
- Create: `app/src/main/java/com/privateai/gallery/model/DownloadPreCheck.kt`
- Test: `app/src/test/java/com/privateai/gallery/model/DownloadPreCheckTest.kt`

- [ ] **Step 1: Write the failing test**

`app/src/test/java/com/privateai/gallery/model/DownloadPreCheckTest.kt`:

```kotlin
package com.privateai.gallery.model

import com.google.common.truth.Truth.assertThat
import kotlin.test.Test

class DownloadPreCheckTest {
    @Test fun `blocks when free space below size times 1_2`() {
        val r = DownloadPreCheck.evaluate(
            fileSizeBytes = 1_000_000_000, freeBytes = 1_100_000_000,
            onWifi = true, wifiOnly = true,
        )
        assertThat(r).isInstanceOf(DownloadPreCheck.Result.InsufficientStorage::class.java)
    }

    @Test fun `allows when free space at least size times 1_2`() {
        val r = DownloadPreCheck.evaluate(
            fileSizeBytes = 1_000_000_000, freeBytes = 1_300_000_000,
            onWifi = true, wifiOnly = true,
        )
        assertThat(r).isEqualTo(DownloadPreCheck.Result.Allowed)
    }

    @Test fun `blocks on mobile data when wifi-only enabled`() {
        val r = DownloadPreCheck.evaluate(
            fileSizeBytes = 1_000_000_000, freeBytes = 5_000_000_000,
            onWifi = false, wifiOnly = true,
        )
        assertThat(r).isEqualTo(DownloadPreCheck.Result.WaitingForWifi)
    }

    @Test fun `allows on mobile data when wifi-only disabled`() {
        val r = DownloadPreCheck.evaluate(
            fileSizeBytes = 1_000_000_000, freeBytes = 5_000_000_000,
            onWifi = false, wifiOnly = false,
        )
        assertThat(r).isEqualTo(DownloadPreCheck.Result.Allowed)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "*DownloadPreCheckTest*"`
Expected: FAIL — `DownloadPreCheck` unresolved.

- [ ] **Step 3: Implement `DownloadPreCheck`**

`app/src/main/java/com/privateai/gallery/model/DownloadPreCheck.kt`:

```kotlin
package com.privateai.gallery.model

object DownloadPreCheck {
    sealed interface Result {
        data object Allowed : Result
        data object WaitingForWifi : Result
        data class InsufficientStorage(val neededBytes: Long, val freeBytes: Long) : Result
    }

    private const val STORAGE_HEADROOM = 1.2

    fun evaluate(fileSizeBytes: Long, freeBytes: Long, onWifi: Boolean, wifiOnly: Boolean): Result {
        val needed = (fileSizeBytes * STORAGE_HEADROOM).toLong()
        if (freeBytes < needed) return Result.InsufficientStorage(needed, freeBytes)
        if (wifiOnly && !onWifi) return Result.WaitingForWifi
        return Result.Allowed
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "*DownloadPreCheckTest*"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "feat: model download pre-check (storage + wifi gating)"
```

---

## Task 5: Resumable model download (WorkManager, instrumented)

**Files:**
- Create: `app/src/main/java/com/privateai/gallery/model/ModelDownloadWorker.kt`
- Test: `app/src/androidTest/java/com/privateai/gallery/model/ModelDownloadWorkerTest.kt`

> NOTE: This task is integration code — verified with an instrumented test against a local HTTP fixture, not a JVM unit test, because it touches the filesystem and network stack.

- [ ] **Step 1: Implement the worker**

`app/src/main/java/com/privateai/gallery/model/ModelDownloadWorker.kt`:

```kotlin
package com.privateai.gallery.model

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class ModelDownloadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val url = inputData.getString(KEY_URL) ?: return@withContext Result.failure()
        val destPath = inputData.getString(KEY_DEST) ?: return@withContext Result.failure()
        val expectedSha = inputData.getString(KEY_SHA) ?: return@withContext Result.failure()
        val totalBytes = inputData.getLong(KEY_SIZE, -1L)

        val dest = File(destPath)
        try {
            downloadResumable(url, dest, totalBytes)
            if (!sha256(dest).equals(expectedSha, ignoreCase = true)) {
                dest.delete()
                return@withContext Result.failure(workDataOf(KEY_ERROR to "checksum_mismatch"))
            }
            Result.success()
        } catch (e: Exception) {
            // Partial file is preserved on disk so the next attempt resumes.
            Result.retry()
        }
    }

    private suspend fun downloadResumable(url: String, dest: File, totalBytes: Long) {
        val existing = if (dest.exists()) dest.length() else 0L
        if (totalBytes > 0 && existing == totalBytes) return  // already complete
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
            connectTimeout = 30_000
            readTimeout = 30_000
        }
        conn.inputStream.use { input ->
            RandomAccessFile(dest, "rw").use { out ->
                out.seek(existing)
                val buf = ByteArray(64 * 1024)
                var downloaded = existing
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    downloaded += n
                    if (totalBytes > 0) {
                        setProgressAsync(workDataOf(KEY_PROGRESS to (downloaded * 100 / totalBytes).toInt()))
                    }
                }
            }
        }
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { stream ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = stream.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val KEY_URL = "url"; const val KEY_DEST = "dest"; const val KEY_SHA = "sha"
        const val KEY_SIZE = "size"; const val KEY_PROGRESS = "progress"; const val KEY_ERROR = "error"
    }
}
```

- [ ] **Step 2: Write the instrumented test**

`app/src/androidTest/java/com/privateai/gallery/model/ModelDownloadWorkerTest.kt`:

```kotlin
package com.privateai.gallery.model

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest

@RunWith(AndroidJUnit4::class)
class ModelDownloadWorkerTest {
    // Serves a small in-memory payload over a localhost server (e.g. MockWebServer)
    // to verify the file lands on disk and the checksum is validated.

    @Test fun downloadsAndVerifiesChecksum() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val payload = "hello-model-bytes".toByteArray()
        val sha = MessageDigest.getInstance("SHA-256").digest(payload)
            .joinToString("") { "%02x".format(it) }
        // Stand up a MockWebServer returning `payload`; capture its url into `url`.
        val server = okhttp3.mockwebserver.MockWebServer().apply {
            enqueue(okhttp3.mockwebserver.MockResponse().setBody(okio.Buffer().write(payload)))
            start()
        }
        val url = server.url("/model.gguf").toString()
        val dest = File(ctx.cacheDir, "test.gguf").apply { delete() }

        val worker = TestListenableWorkerBuilder<ModelDownloadWorker>(ctx)
            .setInputData(workDataOf(
                ModelDownloadWorker.KEY_URL to url,
                ModelDownloadWorker.KEY_DEST to dest.absolutePath,
                ModelDownloadWorker.KEY_SHA to sha,
                ModelDownloadWorker.KEY_SIZE to payload.size.toLong(),
            )).build()

        val result = worker.doWork()
        server.shutdown()

        assertThat(result).isEqualTo(ListenableWorker.Result.success())
        assertThat(dest.readBytes()).isEqualTo(payload)
    }
}
```

Add to `app/build.gradle.kts` dependencies: `androidTestImplementation("androidx.work:work-testing:2.9.1")`, `androidTestImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")`.

- [ ] **Step 3: Run the instrumented test on a device/emulator**

Run: `./gradlew :app:connectedDebugAndroidTest --tests "*ModelDownloadWorkerTest*"`
Expected: PASS — file written, checksum matches.

- [ ] **Step 4: Commit**

```bash
git add -A
git commit -m "feat: resumable, checksum-verified model download worker"
```

---

## Task 6: InferenceBackend interface + llama.cpp wrapper (spike, device-verified)

**Files:**
- Create: `app/src/main/java/com/privateai/gallery/inference/InferenceBackend.kt`
- Create: `app/src/main/java/com/privateai/gallery/inference/LlamaCppBackend.kt`
- Vendor: llama.cpp Android bindings module (see Step 1)

> NOTE: This is the spike. There is no meaningful failing unit test for "load a 2 GB GGUF and stream tokens." The interface is designed so the rest of the app never depends on the library's concrete API. The wrapper's exact calls MUST be adapted to whatever the vendored bindings actually expose — the code below shows the expected shape.

- [ ] **Step 1: Vendor the llama.cpp Android bindings**

Clone llama.cpp and copy its `examples/llama.android/llama` module into the project as a Gradle module named `:llama`, OR add a maintained AAR. Add `include(":llama")` to `settings.gradle.kts` and `implementation(project(":llama"))` to `app/build.gradle.kts`. Build once to confirm the native library compiles for `arm64-v8a`:

Run: `./gradlew :llama:assembleDebug`
Expected: `BUILD SUCCESSFUL` (NDK compiles the `.so`).

- [ ] **Step 2: Define the interface our code depends on**

`app/src/main/java/com/privateai/gallery/inference/InferenceBackend.kt`:

```kotlin
package com.privateai.gallery.inference

import kotlinx.coroutines.flow.Flow

interface InferenceBackend {
    /** Loads a model file into memory. Throws on OOM or corrupt file. */
    suspend fun load(modelPath: String, contextLength: Int)

    /** True if a model is currently loaded. */
    fun isLoaded(): Boolean

    /** Streams generated tokens for the given fully-assembled prompt.
     *  Cancelling the collecting coroutine stops generation. */
    fun generate(prompt: String, maxTokens: Int = 512): Flow<String>

    /** Releases native memory. Safe to call when not loaded. */
    suspend fun unload()
}
```

- [ ] **Step 3: Implement the wrapper around the vendored bindings**

`app/src/main/java/com/privateai/gallery/inference/LlamaCppBackend.kt` (adapt method names to the vendored module — the canonical llama.android `LLamaAndroid` singleton exposes `load(path)`, `send(prompt): Flow<String>`, and `unload()`):

```kotlin
package com.privateai.gallery.inference

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LlamaCppBackend @Inject constructor() : InferenceBackend {
    // Replace `LLamaAndroid` with the actual class exposed by the vendored :llama module.
    private val engine = android.llama.cpp.LLamaAndroid.instance()
    @Volatile private var loaded = false

    override suspend fun load(modelPath: String, contextLength: Int) {
        engine.load(modelPath)   // adapt if the API takes contextLength
        loaded = true
    }

    override fun isLoaded(): Boolean = loaded

    override fun generate(prompt: String, maxTokens: Int): Flow<String> = flow {
        engine.send(prompt).take(maxTokens).collect { token -> emit(token) }
    }

    override suspend fun unload() {
        if (loaded) { engine.unload(); loaded = false }
    }
}
```

- [ ] **Step 4: Device acceptance check (manual, the real test)**

Write a temporary instrumented test or a debug button that calls `load()` on a small downloaded GGUF then collects `generate("Say hello in one sentence.")`. Run on a physical arm64 device.
Expected: tokens stream within ~3s; coherent sentence produced; no crash. Record tokens/sec and time-to-first-token in the commit message.

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "feat: InferenceBackend interface + llama.cpp wrapper (device-verified streaming)"
```

---

## Task 7: PromptBuilder (TDD)

**Files:**
- Create: `app/src/main/java/com/privateai/gallery/inference/PromptBuilder.kt`
- Test: `app/src/test/java/com/privateai/gallery/inference/PromptBuilderTest.kt`

- [ ] **Step 1: Write the failing test**

`app/src/test/java/com/privateai/gallery/inference/PromptBuilderTest.kt`:

```kotlin
package com.privateai.gallery.inference

import com.google.common.truth.Truth.assertThat
import kotlin.test.Test

class PromptBuilderTest {
    @Test fun `resolves template variables in system prompt`() {
        val out = PromptBuilder.build(
            systemPrompt = "You are helpful. Today is {{current_date}}.",
            vars = mapOf("current_date" to "2026-05-22"),
            history = emptyList(),
            userMessage = "Hi",
        )
        assertThat(out).contains("Today is 2026-05-22.")
        assertThat(out).doesNotContain("{{current_date}}")
    }

    @Test fun `includes history turns and final user message in order`() {
        val out = PromptBuilder.build(
            systemPrompt = "S",
            vars = emptyMap(),
            history = listOf("user" to "first", "assistant" to "reply"),
            userMessage = "second",
        )
        val idxFirst = out.indexOf("first")
        val idxReply = out.indexOf("reply")
        val idxSecond = out.indexOf("second")
        assertThat(idxFirst).isLessThan(idxReply)
        assertThat(idxReply).isLessThan(idxSecond)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "*PromptBuilderTest*"`
Expected: FAIL — `PromptBuilder` unresolved.

- [ ] **Step 3: Implement `PromptBuilder`**

`app/src/main/java/com/privateai/gallery/inference/PromptBuilder.kt`:

```kotlin
package com.privateai.gallery.inference

object PromptBuilder {
    fun build(
        systemPrompt: String,
        vars: Map<String, String>,
        history: List<Pair<String, String>>, // (role, content) in chronological order
        userMessage: String,
    ): String {
        val resolvedSystem = vars.entries.fold(systemPrompt) { acc, (k, v) ->
            acc.replace("{{$k}}", v)
        }
        val sb = StringBuilder()
        sb.append("<|system|>\n").append(resolvedSystem).append("\n")
        history.forEach { (role, content) -> sb.append("<|$role|>\n").append(content).append("\n") }
        sb.append("<|user|>\n").append(userMessage).append("\n<|assistant|>\n")
        return sb.toString()
    }
}
```

> NOTE: The `<|role|>` delimiters are a placeholder chat format. When wiring a specific model, replace with that model's actual chat template (Llama, Gemma, Qwen, and Phi each differ). Track this as a follow-up in Plan 2 where the agent system prompt is loaded.

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "*PromptBuilderTest*"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "feat: prompt builder with template-variable resolution"
```

---

## Task 8: Foreground inference service in `:inference` process

**Files:**
- Create: `app/src/main/java/com/privateai/gallery/inference/InferenceService.kt`
- Modify: `app/src/main/AndroidManifest.xml` (declare service + process)

> NOTE: Verified by manual device check (foreground notification appears, model survives backgrounding). No unit test — this is Android lifecycle plumbing.

- [ ] **Step 1: Implement the service**

`app/src/main/java/com/privateai/gallery/inference/InferenceService.kt`:

```kotlin
package com.privateai.gallery.inference

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat

class InferenceService : Service() {
    override fun onCreate() {
        super.onCreate()
        val channelId = "inference"
        val mgr = getSystemService(NotificationManager::class.java)
        mgr.createNotificationChannel(
            NotificationChannel(channelId, "Model runtime", NotificationManager.IMPORTANCE_LOW)
        )
        val notif: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Model active")
            .setContentText("Tap to manage")
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setOngoing(true)
            .build()
        startForeground(1, notif)
    }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY
}
```

- [ ] **Step 2: Declare the service in the manifest**

Inside `<application>` in `app/src/main/AndroidManifest.xml`:

```xml
<service
    android:name=".inference.InferenceService"
    android:process=":inference"
    android:foregroundServiceType="dataSync"
    android:exported="false" />
```

- [ ] **Step 3: Device check**

Build, install, start the service from `MainActivity` (temporary `startForegroundService` call). Confirm the persistent notification appears and that backgrounding the app does not stop it.
Expected: notification persists; service alive in `:inference` process (visible in `adb shell ps | grep inference`).

- [ ] **Step 4: Commit**

```bash
git add -A
git commit -m "feat: foreground inference service in isolated :inference process"
```

---

## Task 9: Chat ViewModel streaming state (TDD with fake backend)

**Files:**
- Create: `app/src/main/java/com/privateai/gallery/ui/chat/ChatViewModel.kt`
- Test: `app/src/test/java/com/privateai/gallery/ui/chat/ChatViewModelTest.kt`

- [ ] **Step 1: Write the failing test**

`app/src/test/java/com/privateai/gallery/ui/chat/ChatViewModelTest.kt`:

```kotlin
package com.privateai.gallery.ui.chat

import com.google.common.truth.Truth.assertThat
import com.privateai.gallery.inference.InferenceBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.BeforeTest
import kotlin.test.Test

class ChatViewModelTest {
    private val fakeBackend = object : InferenceBackend {
        override suspend fun load(modelPath: String, contextLength: Int) {}
        override fun isLoaded() = true
        override fun generate(prompt: String, maxTokens: Int): Flow<String> =
            flowOf("Hel", "lo", "!")
        override suspend fun unload() {}
    }

    @BeforeTest fun setup() { Dispatchers.setMain(kotlinx.coroutines.test.StandardTestDispatcher()) }

    @Test fun `accumulates streamed tokens into the assistant message`() = runTest {
        val vm = ChatViewModel(fakeBackend)
        vm.send("hi")
        advanceUntilIdle()
        val last = vm.uiState.value.messages.last()
        assertThat(last.role).isEqualTo("assistant")
        assertThat(last.content).isEqualTo("Hello!")
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "*ChatViewModelTest*"`
Expected: FAIL — `ChatViewModel` unresolved.

- [ ] **Step 3: Implement `ChatViewModel`**

`app/src/main/java/com/privateai/gallery/ui/chat/ChatViewModel.kt`:

```kotlin
package com.privateai.gallery.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.privateai.gallery.inference.InferenceBackend
import com.privateai.gallery.inference.PromptBuilder
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ChatMessage(val role: String, val content: String)
data class ChatUiState(val messages: List<ChatMessage> = emptyList(), val generating: Boolean = false)

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val backend: InferenceBackend,
) : ViewModel() {
    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    fun send(text: String) {
        _uiState.update { it.copy(messages = it.messages + ChatMessage("user", text), generating = true) }
        val prompt = PromptBuilder.build(
            systemPrompt = "You are a helpful assistant.",
            vars = emptyMap(),
            history = _uiState.value.messages.map { it.role to it.content },
            userMessage = text,
        )
        viewModelScope.launch {
            _uiState.update { it.copy(messages = it.messages + ChatMessage("assistant", "")) }
            val sb = StringBuilder()
            backend.generate(prompt).collect { token ->
                sb.append(token)
                _uiState.update { st ->
                    val msgs = st.messages.toMutableList()
                    msgs[msgs.lastIndex] = ChatMessage("assistant", sb.toString())
                    st.copy(messages = msgs)
                }
            }
            _uiState.update { it.copy(generating = false) }
        }
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "*ChatViewModelTest*"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "feat: chat viewmodel accumulates streamed tokens"
```

---

## Task 10: Minimal Compose chat UI + Hilt wiring

**Files:**
- Create: `app/src/main/java/com/privateai/gallery/ui/chat/ChatScreen.kt`
- Create: `app/src/main/java/com/privateai/gallery/di/AppModule.kt`
- Modify: `app/src/main/java/com/privateai/gallery/ui/MainActivity.kt`

> NOTE: UI verified manually on device — it is the final acceptance surface for this plan.

- [ ] **Step 1: Bind the backend in Hilt**

`app/src/main/java/com/privateai/gallery/di/AppModule.kt`:

```kotlin
package com.privateai.gallery.di

import com.privateai.gallery.inference.InferenceBackend
import com.privateai.gallery.inference.LlamaCppBackend
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class AppModule {
    @Binds @Singleton
    abstract fun bindInferenceBackend(impl: LlamaCppBackend): InferenceBackend
}
```

- [ ] **Step 2: Implement the chat screen**

`app/src/main/java/com/privateai/gallery/ui/chat/ChatScreen.kt`:

```kotlin
package com.privateai.gallery.ui.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel

@Composable
fun ChatScreen(vm: ChatViewModel = hiltViewModel()) {
    val state by vm.uiState.collectAsState()
    var input by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        LazyColumn(Modifier.weight(1f)) {
            items(state.messages) { msg ->
                Text("${msg.role}: ${msg.content}", Modifier.padding(vertical = 4.dp))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            BasicTextField(value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f))
            Button(enabled = !state.generating && input.isNotBlank(), onClick = {
                vm.send(input); input = ""
            }) { Text("Send") }
        }
    }
}
```

- [ ] **Step 3: Host the screen in MainActivity**

Replace the body of `MainActivity.kt` so it is annotated `@AndroidEntryPoint` and `setContent { MaterialTheme { ChatScreen() } }`.

- [ ] **Step 4: Build, install, and run the full acceptance flow on a device**

1. Build & install: `./gradlew :app:installDebug`
2. Manually trigger a model download (temporary debug button calling the `ModelDownloadWorker` with a real catalog entry) and wait for completion.
3. Load the model via the backend, then type "Explain photosynthesis in two sentences." and tap Send.

Expected: tokens stream live into the UI; a coherent answer appears.

- [ ] **Step 5: THE PHASE 0 SUCCESS GATE — airplane-mode test**

Enable airplane mode. Send another message.
Expected: a full response generates with the radio off. **If this works, Plan 1 is complete and the core value proposition is proven.**

- [ ] **Step 6: Commit**

```bash
git add -A
git commit -m "feat: minimal chat UI + hilt wiring; airplane-mode inference verified"
```

---

## Self-Review (against the MVP design Section 2 & 5)

- **Inference runtime via pre-built library, not from-scratch JNI** → Tasks 6 (vendored bindings + `InferenceBackend` interface). ✓
- **Isolated `:inference` process + foreground service** → Task 8. ✓
- **Model download: resumable, storage pre-check, Wi-Fi gating, checksum** → Tasks 4 + 5. ✓
- **Device-aware model recommendation** → Task 3. ✓
- **Static `model_catalog.json`** → Task 2. ✓
- **Streaming tokens to UI** → Tasks 9 + 10. ✓
- **`InferenceBackend` abstraction for swappable backends** → Task 6. ✓
- **Airplane-mode success gate** → Task 10 Step 5. ✓

**Deferred to later plans (correctly out of scope for Plan 1):** encrypted Room DB + persistence (Plan 2), agent loading from assets (Plan 2), real model chat templates per family (Plan 2), RAG (Plan 3), gallery/onboarding/tools/error-state UI (Plan 4).

**Placeholder scan:** The only intentional placeholders are real-world data that must be filled at finalize-time — `download_url` and `checksum_sha256` in the catalog (Task 2 Step 6), and the vendored library's exact API names (Task 6 Step 3). Both are explicitly flagged with NOTE blocks. No logic placeholders.

**Type consistency:** `InferenceBackend` signature (`load`, `isLoaded`, `generate`, `unload`) is identical in Tasks 6, 9, and 10. `ModelSpec` field names are consistent across Tasks 2 and 3.
