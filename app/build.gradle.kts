import java.util.Properties

plugins { id("com.android.application"); kotlin("android"); kotlin("plugin.compose") }
android {
    namespace = "ar.conquista.app"
    compileSdk = 35
    buildToolsVersion = "35.0.1"
    defaultConfig { applicationId = "ar.conquista.app"; minSdk = 24; targetSdk = 35; versionCode = 16; versionName = "0.6.10" }
    val ks = rootProject.file("keystore/conquista.jks")
    if (ks.exists()) signingConfigs { create("release") {
        val p = Properties().apply { rootProject.file("keystore/keystore.properties").inputStream().use { s -> load(s) } }
        storeFile = ks; storePassword = p.getProperty("password"); keyAlias = p.getProperty("alias"); keyPassword = p.getProperty("password")
    } }
    buildTypes { release { isMinifyEnabled = true; isShrinkResources = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro"); signingConfig = signingConfigs.findByName("release") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true }
    androidResources { noCompress += "bin" }
    testOptions { unitTests { isIncludeAndroidResources = true; all { it.maxParallelForks = 4; it.jvmArgs("-Xmx1500m"); it.maxHeapSize = "1500m"; it.systemProperty("robolectric.dependency.repo.url", System.getenv("ROBO_REPO") ?: "https://maven-central.storage-download.googleapis.com/maven2"); it.systemProperty("robolectric.dependency.repo.id", "mirror") } } }
    lint { checkReleaseBuilds = false }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation(project(":engine"))
    implementation(platform("androidx.compose:compose-bom:2025.06.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    testImplementation(kotlin("test-junit"))
    testImplementation("org.robolectric:robolectric:4.15.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
