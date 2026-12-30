plugins {
  id("com.android.application"); id("org.jetbrains.kotlin.android")
  id("org.jetbrains.kotlin.plugin.compose"); id("com.google.devtools.ksp")
}
android {
  namespace = "ua.smartreminder"; compileSdk = 35
  defaultConfig { applicationId = "ua.smartreminder"; minSdk = 26; targetSdk = 35; versionName = "0.5"
    // растёт с каждым запуском GitHub Actions, поэтому новая сборка не считается откатом версии
    versionCode = 100 + (System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 0)
  }
  // постоянный ключ из секретов GitHub; без него действует обычный debug-ключ машины
  System.getenv("KEYSTORE_FILE")?.takeIf { it.isNotEmpty() }?.let { path ->
    signingConfigs.getByName("debug") {
      storeFile = file(path)
      storePassword = System.getenv("KEYSTORE_PASSWORD")
      keyAlias = System.getenv("KEY_ALIAS")
      keyPassword = System.getenv("KEYSTORE_PASSWORD")
    }
  }
  buildFeatures { compose = true }
  testOptions { unitTests.isIncludeAndroidResources = true }
  compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
  kotlinOptions { jvmTarget = "17" }
}
dependencies {
  implementation(platform("androidx.compose:compose-bom:2024.12.01"))
  implementation("androidx.compose.material3:material3")
  implementation("androidx.activity:activity-compose:1.9.3")
  implementation("androidx.room:room-ktx:2.6.1")
  implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
  testImplementation("junit:junit:4.13.2")
  testImplementation("org.robolectric:robolectric:4.14.1")
  testImplementation("androidx.compose.ui:ui-test-junit4")
  debugImplementation("androidx.compose.ui:ui-test-manifest")
  ksp("androidx.room:room-compiler:2.6.1")
}
tasks.withType<Test>().configureEach { testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL } }
// Maven Central ограничивает скачивания с серверов сборки (429), берём Android для Robolectric из зеркала Google
tasks.withType<Test>().configureEach { maxHeapSize = "2g"; systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2") }
