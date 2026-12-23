
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
// Optional public Firebase client configuration. No service-account key in APK.
if (file("google-services.json").exists()) apply(plugin = "com.google.gms.google-services")
android {
    namespace = "com.scm.party"
    compileSdk = 35
    buildToolsVersion = "35.0.0"
    defaultConfig {
        applicationId = "com.scm.party"
        minSdk = 26
        targetSdk = 35
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 352
        versionName = "0.352.0-alpha"
        val expectedSigner = System.getenv("SCM_APK_SIGNER_SHA256").orEmpty().replace(":", "").lowercase()
        require(expectedSigner.isEmpty() || expectedSigner.matches(Regex("[0-9a-f]{64}")))
        buildConfigField("String", "SCM_RELEASE_SIGNER_SHA256", "\"$expectedSigner\"")
        val apiBase = providers.gradleProperty("scmPartyApiBase").orElse("https://bot-1787818964-2094-ivan-amen.bothost.tech/api/party/android").get()
        require(apiBase.matches(Regex("https://[A-Za-z0-9.-]+/api/party/android/?")))
        buildConfigField("String", "HMS_APP_ID", "\"120306847\"")
        buildConfigField("String", "PARTY_API_BASE", "\"$apiBase\"")
    }
    // Match debug resource processing: preserve the original SCM PNG without release-only crunching.
    buildTypes.getByName("release").isCrunchPngs = false
    val signingPath = System.getenv("SCM_RELEASE_KEYSTORE")
    if (!signingPath.isNullOrBlank()) {
        signingConfigs.create("scmRelease") {
            storeFile = file(signingPath)
            storePassword = requireNotNull(System.getenv("SCM_RELEASE_STORE_PASSWORD"))
            keyAlias = requireNotNull(System.getenv("SCM_RELEASE_KEY_ALIAS"))
            keyPassword = requireNotNull(System.getenv("SCM_RELEASE_KEY_PASSWORD"))
        }
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("scmRelease")
    }
    // Compress all ABIs so existing clients can install within their 100 MiB cap.
    packaging.jniLibs.useLegacyPackaging = true
    androidResources { noCompress += "mp4"; ignoreAssetsPattern = "live_icon.zip" }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("androidx.media3:media3-transformer:1.5.1")
    implementation("androidx.media3:media3-effect:1.5.1")
    implementation("com.google.android.gms:play-services-auth:21.3.0")
    implementation("net.java.dev.jna:jna:5.18.1@aar")
    implementation("com.alphacephei:vosk-android:0.3.75@aar")
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.google.firebase:firebase-messaging:24.1.0")
    implementation("com.huawei.hms:push:6.12.0.300")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.ui:ui")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.github.webrtc-sdk:android:150.7871.10")
    implementation("com.google.crypto.tink:tink-android:1.15.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.10.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// Package only the approved originals, never synthetic substitutes.
val scmCityAssets = layout.buildDirectory.dir("generated/scmCityAssets")
val generateScmCityVideos = tasks.register<Exec>("generateScmCityVideos") {
    val generator = rootProject.file("tools/generate_city_videos.py")
    val output = scmCityAssets.get().dir("scm_city").asFile
    inputs.file(generator)
    inputs.files(rootProject.files("SCM_Original_City_Videos.zip"))
    outputs.dir(output)
    val python = if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) "python" else "python3"
    commandLine(python, generator.absolutePath, output.absolutePath)
}
android.sourceSets.getByName("main").assets.srcDir(scmCityAssets)
tasks.named("preBuild").configure { dependsOn(generateScmCityVideos) }
tasks.configureEach {
    if (name.startsWith("merge") && name.endsWith("Assets")) dependsOn(generateScmCityVideos)
}

val scmPhotoAssets = layout.buildDirectory.dir("generated/scmPhotoAssets")
val generateScmCityPhotos = tasks.register<Exec>("generateScmCityPhotos") {
    val generator = rootProject.file("tools/generate_city_photos.py")
    val output = scmPhotoAssets.get().dir("scm_city_photos").asFile
    inputs.file(generator)
    inputs.files(rootProject.files("SCM_Original_City_Photos.zip"))
    outputs.dir(output)
    val python = if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) "python" else "python3"
    commandLine(python, generator.absolutePath, output.absolutePath)
}
android.sourceSets.getByName("main").assets.srcDir(scmPhotoAssets)
tasks.named("preBuild").configure { dependsOn(generateScmCityPhotos) }
tasks.configureEach {
    if (name.startsWith("merge") && name.endsWith("Assets")) dependsOn(generateScmCityPhotos)
}


val liveIconRes = layout.buildDirectory.dir("generated/liveIconRes")
val generateLiveIcon = tasks.register<Exec>("generateLiveIcon") {
    val generator = rootProject.file("tools/generate_live_icon.py")
    val archive = file("src/main/assets/live_icon.zip")
    inputs.files(generator, archive)
    outputs.dir(liveIconRes)
    val python = if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) "python" else "python3"
    commandLine(python, generator.absolutePath, archive.absolutePath, liveIconRes.get().asFile.absolutePath)
}
android.sourceSets.getByName("main").res.srcDir(liveIconRes)
tasks.named("preBuild").configure { dependsOn(generateLiveIcon) }
tasks.configureEach {
    if ((name.startsWith("merge") || name.startsWith("package")) && name.endsWith("Resources")) dependsOn(generateLiveIcon)
}

// Preserve original PNGs in source; override large artwork with lossless WebP at build time.
val compactDrawables = layout.buildDirectory.dir("generated/compactArtwork")
val compressArtwork = tasks.register<Exec>("compressArtwork") {
    val generator = rootProject.file("tools/compact_artwork.py")
    val res = file("src/main/res")
    inputs.file(generator)
    inputs.files(fileTree(res){include("drawable*/*.png")})
    outputs.dir(compactDrawables)
    commandLine(if(System.getProperty("os.name").startsWith("Windows")) "python" else "python3",
        generator.absolutePath,res.absolutePath,compactDrawables.get().asFile.absolutePath)
}
listOf("debug","release").forEach { variant ->
    android.sourceSets.getByName(variant).res.srcDir(compactDrawables)
}
tasks.named("preBuild").configure { dependsOn(compressArtwork) }
tasks.configureEach {
    if ((name.startsWith("merge") || name.startsWith("package")) && name.endsWith("Resources")) dependsOn(compressArtwork)
}
