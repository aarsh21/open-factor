plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
val referenceDirectory = providers.gradleProperty("openfactorReferenceDir")
    .map { file(it) }.getOrElse(file("src/main/assets/reference"))
val legacyReference = providers.gradleProperty("includePrivateReference").orNull
val requestedMediaMode = providers.gradleProperty("openfactorMediaMode").orNull
    ?: legacyReference?.let { if (it.toBooleanStrict()) "full" else "source" }
    ?: "auto"
require(requestedMediaMode in listOf("auto", "source", "static", "full")) {
    "openfactorMediaMode must be auto, source, static, or full"
}
val mediaMode = if (requestedMediaMode == "auto") {
    if (referenceDirectory.resolve("catalog.json").isFile) "static" else "source"
} else requestedMediaMode
require(legacyReference != "false" || mediaMode == "source") {
    "includePrivateReference=false cannot be combined with a reference media mode"
}
val preparedReference = layout.buildDirectory.dir("generated/referenceMediaPack")
val mediaPackScript = rootProject.file("../tooling/prepare_media_pack.py")
val reusedMediaScript = rootProject.file("../tooling/reuse_release_media.py")
val mediaPackApk = providers.gradleProperty("openfactorMediaPackApk").map { file(it) }.orNull
val mediaPackSha256 = providers.gradleProperty("openfactorMediaPackSha256").orNull
require((mediaPackApk == null) == (mediaPackSha256 == null)) {
    "openfactorMediaPackApk and openfactorMediaPackSha256 must be supplied together"
}
require(mediaPackApk == null || mediaMode == "static") { "A published media pack can only be reused in static mode" }
val referenceMedia = tasks.register<Exec>("prepareReferenceMediaPack") {
    inputs.property("mode", mediaMode)
    inputs.property("reusePublishedPack", mediaPackApk != null)
    outputs.dir(preparedReference)
    if (mediaPackApk != null) {
        inputs.file(mediaPackApk)
        inputs.file(reusedMediaScript)
        inputs.file(rootProject.file("../tooling/verify_media_apk.py"))
        inputs.file(rootProject.file("../tooling/verify_font_assets.py"))
        inputs.file(rootProject.file("../backend/media/video-index.json"))
        inputs.property("baselineSha256", mediaPackSha256!!)
        commandLine("python3", "-I", reusedMediaScript.absolutePath,
            "--apk", mediaPackApk.absolutePath, "--sha256", mediaPackSha256,
            "--output", preparedReference.get().asFile.absolutePath)
    } else {
        inputs.file(mediaPackScript)
        if (mediaMode == "source") inputs.file(rootProject.file("../backend/media/video-index.json"))
        if (mediaMode != "source") inputs.files(fileTree(referenceDirectory) {
            if (mediaMode != "full") exclude("videos/**")
        })
        commandLine("python3", mediaPackScript.absolutePath,
            "--source", referenceDirectory.absolutePath,
            "--output", preparedReference.get().asFile.absolutePath,
            "--mode", mediaMode)
    }
}
val bundledAssets = tasks.register<Sync>("prepareBundledAssets") {
    dependsOn(referenceMedia)
    from("src/main/assets") { exclude("reference/**") }
    from(preparedReference)
    into(layout.buildDirectory.dir("generated/bundledAssets"))
}
android {
    namespace = "org.openfactor.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "org.openfactor.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 2600000
        versionName = "0.26.0"
        // Made by the release workflow, which gives both: see "Nightly releases" in docs/open-factor/RELEASING.md.
        providers.gradleProperty("openfactorNightly").orNull?.let { nightly ->
            val (name, code) = requireNotNull(Regex("""(\d+\.\d+\.\d+-nightly\.\d+):(\d+)""").matchEntire(nightly)) { "openfactorNightly must be name:code" }.destructured
            require(name.startsWith("$versionName-") && code.toInt() > versionCode!!) { "A nightly follows the version it is built on" }
            versionName = name
            versionCode = code.toInt()
        }
        resValue("string", "app_name", "Open Factor")
        // Public builds never suggest sending credentials to an operator by default.
        val syncServer = providers.gradleProperty("openfactorSyncServer").getOrElse("")
        require(syncServer.isEmpty() || syncServer.matches(Regex("https://[a-zA-Z0-9.:-]+/?"))) {
            "openfactorSyncServer must be an HTTPS origin without credentials or a path"
        }
        buildConfigField("String", "SYNC_SERVER", "\"$syncServer\"")
        val mediaBaseUrl = providers.gradleProperty("exerciseMediaBaseUrl").getOrElse("https://factor-media.zabimaru.me/v1/")
        buildConfigField("String", "EXERCISE_MEDIA_BASE_URL", "\"${mediaBaseUrl.replace("\\", "\\\\").replace("\"", "\\\"")}\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures { compose = true; buildConfig = true }
    // Local builds include the extracted static pack; source mode explicitly excludes it.
    sourceSets.getByName("main").assets.setSrcDirs(listOf(layout.buildDirectory.dir("generated/bundledAssets")))
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildTypes {
        // Installs beside the published app, so trying a build never touches the real log.
        val beside = providers.gradleProperty("openfactorVerificationBuild").orNull == "true"
        configureEach {
            if (beside) {
                applicationIdSuffix = ".verification"
                versionNameSuffix = "-verification"
                resValue("string", "app_name", "Open Factor Verification")
            }
        }
        release {
            // With readable names, for tooling/performance/record_profile.py. Never for publishing.
            val readable = providers.gradleProperty("openfactorReadableCode").orNull == "true"
            isMinifyEnabled = !readable
            isShrinkResources = !readable
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    providers.gradleProperty("openfactorBodyReferenceDir").orNull?.let {
        require(mediaMode != "source") { "External reference assets are excluded from source-only builds" }
        sourceSets.getByName("main").assets.srcDir(it)
    }
}
// Opt-in Compose compiler stability reports: -PopenfactorComposeReports=true writes build/compose-reports.
if (providers.gradleProperty("openfactorComposeReports").orNull == "true") composeCompiler {
    reportsDestination = layout.buildDirectory.dir("compose-reports")
    metricsDestination = layout.buildDirectory.dir("compose-reports")
}
tasks.named("preBuild").configure { dependsOn(bundledAssets) }
// Tests open the app's own files by path. Undeclared, Gradle would keep reusing an old result after one of them changes.
tasks.withType<Test>().configureEach {
    inputs.files(fileTree("src/main/assets") { exclude("reference/**") }, "src/main/assets/reference/catalog.json")
        .withPropertyName("shippedAssets").withPathSensitivity(PathSensitivity.RELATIVE)
}
dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.health.connect:connect-client:1.1.0")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("io.coil-kt.coil3:coil-compose:3.1.0")
    implementation("io.coil-kt.coil3:coil-svg:3.1.0")
    implementation("androidx.media3:media3-exoplayer:1.9.4")
    implementation("androidx.media3:media3-ui:1.9.4")
    implementation("androidx.media3:media3-datasource:1.9.4")
    implementation("androidx.media3:media3-database:1.9.4")
    // Barcode scanning, all on the phone: the camera picture and an Apache-2.0 reader for retail codes.
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.04.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
