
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
        versionCode = 177
        versionName = "0.177.0-alpha"
        val apiBase = providers.gradleProperty("scmPartyApiBase").orElse("https://bot-1787818964-2094-ivan-amen.bothost.tech/api/party/android").get()
        require(apiBase.matches(Regex("https://[A-Za-z0-9.-]+/api/party/android/?")))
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
    androidResources { noCompress += "mp4" }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
val cityNatives by configurations.creating { isTransitive = false }
val cityGdxVersion = "1.13.1"
dependencies {
    implementation("com.badlogicgames.gdx:gdx:$cityGdxVersion")
    implementation("com.badlogicgames.gdx:gdx-backend-android:$cityGdxVersion")
    implementation("com.badlogicgames.gdx:gdx-box2d:$cityGdxVersion")
    for (abi in listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")) {
        cityNatives("com.badlogicgames.gdx:gdx-platform:$cityGdxVersion:natives-$abi")
        cityNatives("com.badlogicgames.gdx:gdx-box2d-platform:$cityGdxVersion:natives-$abi")
    }
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.google.firebase:firebase-messaging:24.1.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.ui:ui")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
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

val cityJni = layout.buildDirectory.dir("generated/cityJni")
val extractCityNatives = tasks.register("extractCityNatives") {
    inputs.files(cityNatives)
    outputs.dir(cityJni)
    doLast {
        val output = cityJni.get().asFile
        output.deleteRecursively()
        for (jar in cityNatives.files) {
            val abi = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86").first { jar.name.endsWith("natives-$it.jar") }
            copy {
                from(zipTree(jar))
                include("*.so")
                into(output.resolve(abi))
            }
        }
    }
}
android.sourceSets.getByName("main").jniLibs.srcDir(cityJni)
tasks.named("preBuild").configure { dependsOn(extractCityNatives) }
tasks.configureEach {
    if (name.startsWith("merge") && name.endsWith("JniLibFolders")) dependsOn(extractCityNatives)
}

