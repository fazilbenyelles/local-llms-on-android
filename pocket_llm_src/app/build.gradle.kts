import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val liteRtLmVersion = "0.19.1"
val mobiInferRuntimeVersion = "0.5.12"
val mobiInferApkSha256 = "20f4fbac52f8874ef2f4e59ebbf8803b7ee10ed482296efdb635c9fee8945642"
val mobiInferApk = layout.buildDirectory.file(
    "downloads/MobiInfer-Android-v$mobiInferRuntimeVersion.apk"
)
val mobiInferJniLibs = layout.buildDirectory.dir("generated/mobi-infer/jniLibs")
val mobiInferLicenseAssets = layout.buildDirectory.dir("generated/mobi-infer/assets")

// LAN server / OpenAI-compatible API, compiled when src/lan exists.
val hasLanServer = file("src/lan").isDirectory

android {
    namespace = "com.example.local_llm"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.dineshsoudagar.pocketllm"
        minSdk = 24
        targetSdk = 36
        versionCode = 17
        versionName = "1.7.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "LITERT_LM_RUNTIME_VERSION", "\"$liteRtLmVersion\"")
        manifestPlaceholders["appLabel"] = "Oria"
    }

    // One codebase, three distribution channels:
    // github = free APK on GitHub Releases, fdroid = F-Droid/IzzyOnDroid (no proprietary libraries),
    // play = Google Play.
    flavorDimensions += "store"
    productFlavors {
        create("github") {
            dimension = "store"
            // Same ID as the v1.6.0 GitHub APK, so existing installs update in place and keep their chats.
            applicationId = "com.example.local_llm"
            buildConfigField("String", "DISTRIBUTION_CHANNEL", "\"github\"")
        }
        create("fdroid") {
            dimension = "store"
            buildConfigField("String", "DISTRIBUTION_CHANNEL", "\"fdroid\"")
        }
        create("play") {
            dimension = "store"
            buildConfigField("String", "DISTRIBUTION_CHANNEL", "\"play\"")
        }
    }

    // OCR: github and play share the Google ML Kit implementation in src/mlkit;
    // fdroid uses the open-source Tesseract implementation in src/fdroid.
    // AGP's built-in Kotlin compiles the kotlin source directories, so register the shared folder there.
    sourceSets {
        listOf("github", "play").forEach { flavor ->
            getByName(flavor) {
                java.srcDir("src/mlkit/java")
                kotlin.srcDir("src/mlkit/java")
            }
        }
        getByName("github") {
            jniLibs.srcDir(mobiInferJniLibs.get().asFile)
            assets.srcDir(mobiInferLicenseAssets.get().asFile)
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        buildConfig = true
        compose = true
        viewBinding = true
    }

    if (hasLanServer) {
        sourceSets.getByName("main") {
            java.srcDir("src/lan/java")
            kotlin.srcDir("src/lan/java")
            res.directories.add("src/lan/res")
            assets.directories.add("src/lan/assets")
        }
        sourceSets.getByName("test") {
            java.srcDir("src/lanTest/java")
            kotlin.srcDir("src/lanTest/java")
        }
    }
}

// Debug builds of each channel install side by side so all three can be tested on one phone.
androidComponents {
    if (hasLanServer) {
        onVariants { variant -> variant.sources.manifests.addStaticManifestFile("src/lan/AndroidManifest.xml") }
    }
    onVariants(selector().withBuildType("debug")) { variant ->
        val channel = variant.flavorName ?: return@onVariants
        variant.applicationId.set("io.github.dineshsoudagar.pocketllm.debug.$channel")
        variant.manifestPlaceholders.put("appLabel", "Oria ($channel)")
    }
}

val prepareMobiInferRuntime by tasks.registering {
    group = "verification"
    description = "Pins MobiInfer v$mobiInferRuntimeVersion, extracts only its text-runtime ARM64 libraries, and includes license notices."
    inputs.property("mobiInferRuntimeVersion", mobiInferRuntimeVersion)
    inputs.property("mobiInferApkSha256", mobiInferApkSha256)
    outputs.file(mobiInferApk)
    outputs.dir(mobiInferJniLibs)
    outputs.dir(mobiInferLicenseAssets)

    doLast {
        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(1024 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        val apk = mobiInferApk.get().asFile
        if (!apk.isFile || sha256(apk) != mobiInferApkSha256) {
            val temporaryApk = File(apk.parentFile, apk.name + ".tmp")
            temporaryApk.parentFile.mkdirs()
            URL(
                "https://github.com/IPADS-SAI/Mobiinfer-Android/releases/download/" +
                    "v$mobiInferRuntimeVersion/MobiInfer-Android-v$mobiInferRuntimeVersion.apk"
            ).openConnection().apply {
                connectTimeout = 30_000
                readTimeout = 120_000
            }.getInputStream().use { input ->
                temporaryApk.outputStream().buffered().use { destination -> input.copyTo(destination) }
            }
            check(sha256(temporaryApk) == mobiInferApkSha256) {
                "MobiInfer v$mobiInferRuntimeVersion APK failed its pinned SHA-256 check."
            }
            Files.move(
                temporaryApk.toPath(),
                apk.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        }

        val requiredLibraries = setOf(
            "libggml-base.so",
            "libggml-cpu-v86.so",
            "libggml-cpu.so",
            "libggml-hexagon.so",
            "libggml-htp-v73.so",
            "libggml-htp-v75.so",
            "libggml-htp-v79.so",
            "libggml-htp-v81.so",
            "libggml-htp-v85.so",
            "libggml-vulkan.so",
            "libggml.so",
            "libkleidiai.so",
            "libllama-common.so",
            "libllama.so",
            "libmobiinfer.so",
            "libmtmd.so",
            "libomni.so",
            "libomp.so"
        )
        val nativeOutput = mobiInferJniLibs.get().asFile.resolve("arm64-v8a")
        nativeOutput.deleteRecursively()
        check(nativeOutput.mkdirs()) { "Could not create the generated MobiInfer native-library directory." }
        ZipFile(apk).use { archive ->
            requiredLibraries.forEach { library ->
                val entry = checkNotNull(archive.getEntry("lib/arm64-v8a/$library")) {
                    "MobiInfer v$mobiInferRuntimeVersion is missing required ARM64 library $library."
                }
                val output = nativeOutput.resolve(library)
                archive.getInputStream(entry).use { input ->
                    output.outputStream().buffered().use { destination -> input.copyTo(destination) }
                }
                val header = ByteArray(4)
                output.inputStream().use { it.read(header) }
                check(header.contentEquals(byteArrayOf(0x7f, 0x45, 0x4c, 0x46))) {
                    "MobiInfer runtime entry $library is not an ELF library."
                }
            }
            check(archive.getEntry("lib/arm64-v8a/libggml-htp-v73.so") != null) {
                "MobiInfer Hexagon HTP runtime libraries are missing."
            }
        }

        val licenseFiles = mapOf(
            "MobiInfer-LICENSE.txt" to (
                "LICENSE" to "59b4207ba036df7992e6a7f9e9aeae54a7b1310c9397feb778fc02c01aaca7e8"
                ),
            "MobiInfer-Android-App-LICENSE.txt" to (
                "Android-App/LICENSE" to "95d211f72b22bc863a4ba348754dc595da30686620d126732f4551ad3ec964c9"
                ),
            "MobiInfer-THIRD-PARTY-NOTICES.md" to (
                "THIRD_PARTY_NOTICES.md" to "19c0e96e5ee9762126efbcbdfb7dcd21a9f7fa95d05c79e65e5197467b352e17"
                ),
            "LICENSE-llamacpp.txt" to (
                "licenses/LICENSE-llamacpp" to "94f29bbed6a22c35b992c5c6ebf0e7c92f13b836b90f36f461c9cf2f0f1d010d"
                ),
            "LICENSE-jsonhpp.txt" to (
                "licenses/LICENSE-jsonhpp" to "c0d068392ea65358b798b8c165103560f06e9e3b38c4ab4e2d8810a7b931af86"
                ),
            "LICENSE-httplib.txt" to (
                "licenses/LICENSE-httplib" to "f8c53951438545b8ed61176d9071bd1039e81502f9ec9590b85ccd5c71a08473"
                ),
            "LICENSE-curl.txt" to (
                "licenses/LICENSE-curl" to "55467d323c2e3de4eb87ab345799b25e6f0967a8cfae0b70f36c2a42c0cfc931"
                ),
            "LICENSE-linenoise.txt" to (
                "licenses/LICENSE-linenoise" to "211358a422262efacbd4618154d97ab2e28aea15265aaebf1d58ffb3a775b1af"
                )
        )
        val licenseOutput = mobiInferLicenseAssets.get().asFile.resolve("legal/mobiinfer")
        check(licenseOutput.mkdirs() || licenseOutput.isDirectory) {
            "Could not create the generated MobiInfer license directory."
        }
        licenseFiles.forEach { (fileName, source) ->
            val (path, expectedSha256) = source
            val content = URL(
                "https://raw.githubusercontent.com/IPADS-SAI/Mobiinfer-Android/" +
                    "v$mobiInferRuntimeVersion/$path"
            ).openConnection().apply {
                connectTimeout = 30_000
                readTimeout = 60_000
            }.getInputStream().use { it.readBytes() }
            val actualSha256 = MessageDigest.getInstance("SHA-256")
                .digest(content)
                .joinToString("") { "%02x".format(it) }
            check(actualSha256 == expectedSha256) {
                "MobiInfer license file $path failed its pinned SHA-256 check."
            }
            licenseOutput.resolve(fileName).writeBytes(content)
        }
    }
}

tasks.matching {
    it.name.startsWith("mergeGithub") &&
        (
            it.name.endsWith("NativeLibs") ||
                it.name.endsWith("JniLibFolders") ||
                it.name.endsWith("Assets")
            )
}.configureEach {
    dependsOn(prepareMobiInferRuntime)
}

val sherpaOnnxSource by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
}
val onnxRuntimeSource by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
}
val strippedSherpaAar = layout.buildDirectory.file(
    "generated/native-integrity/sherpa-onnx-static-link-onnxruntime-1.13.4-stripped.aar"
)

dependencies {

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.onnxruntime.android)
    implementation(libs.androidx.appcompat)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    implementation (libs.json.json)
    implementation("androidx.constraintlayout:constraintlayout:2.2.1")
    implementation("androidx.drawerlayout:drawerlayout:1.2.0")
    implementation("io.noties.markwon:core:4.6.2")
    implementation("io.noties.markwon:ext-tables:4.6.2")
    implementation("io.noties.markwon:ext-latex:4.6.2")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation ("com.google.android.material:material:1.12.0")
    implementation("androidx.camera:camera-core:1.4.2")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    // Proprietary ML Kit stays out of the fdroid flavor.
    "githubImplementation"("com.google.mlkit:text-recognition:16.0.1")
    "playImplementation"("com.google.mlkit:text-recognition:16.0.1")
    // Tesseract OCR (Apache-2.0), JitPack-only; see docs/store/FDROID.md.
    "fdroidImplementation"("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    implementation("com.google.ai.edge.litertlm:litertlm-android:$liteRtLmVersion")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("androidx.work:work-runtime-ktx:2.11.2")
    add(sherpaOnnxSource.name, "com.k2fsa.sherpa.onnx:sherpa-onnx-static-link-onnxruntime:1.13.4@aar")
    add(
        onnxRuntimeSource.name,
        "com.microsoft.onnxruntime:onnxruntime-android:${libs.versions.onnxruntimeAndroid.get()}@aar"
    )
}

val verifyOnnxRuntimeNativeCompatibility by tasks.registering {
    group = "verification"
    description = "Verifies the ONNX Runtime/sherpa ABI contract and removes sherpa's x86 duplicate."
    inputs.files(sherpaOnnxSource, onnxRuntimeSource)
    outputs.file(strippedSherpaAar)

    doLast {
        fun entry(archive: File, path: String): ByteArray? = ZipFile(archive).use { zip ->
            zip.getEntry(path)?.let { zipEntry -> zip.getInputStream(zipEntry).use { it.readBytes() } }
        }

        fun sha256(bytes: ByteArray): String = MessageDigest
            .getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

        val onnxVersion = libs.versions.onnxruntimeAndroid.get()
        val onnxAar = onnxRuntimeSource.singleFile
        val sherpaAar = sherpaOnnxSource.singleFile
        val abis = listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")

        abis.forEach { abi ->
            check(entry(onnxAar, "jni/$abi/libonnxruntime.so") != null) {
                "ONNX Runtime $onnxVersion is missing libonnxruntime.so for $abi."
            }
            check(entry(onnxAar, "jni/$abi/libonnxruntime4j_jni.so") != null) {
                "ONNX Runtime $onnxVersion is missing libonnxruntime4j_jni.so for $abi."
            }
            check(entry(sherpaAar, "jni/$abi/libsherpa-onnx-jni.so") != null) {
                "sherpa-onnx 1.13.4 is missing libsherpa-onnx-jni.so for $abi."
            }
        }

        val sherpaX86Runtime = checkNotNull(entry(sherpaAar, "jni/x86/libonnxruntime.so")) {
            "sherpa-onnx 1.13.4 requires its shared ONNX Runtime library on x86."
        }
        val directX86Runtime = checkNotNull(entry(onnxAar, "jni/x86/libonnxruntime.so"))
        val sherpaHash = sha256(sherpaX86Runtime)
        val directHash = sha256(directX86Runtime)
        check(sherpaX86Runtime.toString(Charsets.ISO_8859_1).contains(onnxVersion)) {
            "sherpa-onnx 1.13.4 x86 was not built for ONNX Runtime $onnxVersion."
        }
        val sherpaX86Jni = checkNotNull(entry(sherpaAar, "jni/x86/libsherpa-onnx-jni.so"))
        check(sherpaX86Jni.toString(Charsets.ISO_8859_1).contains("libonnxruntime.so")) {
            "sherpa-onnx 1.13.4 x86 no longer declares the shared ONNX Runtime dependency."
        }

        abis.filterNot { it == "x86" }.forEach { abi ->
            check(entry(sherpaAar, "jni/$abi/libonnxruntime.so") == null) {
                "sherpa-onnx 1.13.4 unexpectedly changed its static-runtime packaging for $abi."
            }
        }

        val output = strippedSherpaAar.get().asFile
        output.parentFile.mkdirs()
        val temporaryOutput = File(output.parentFile, output.name + ".tmp")
        ZipInputStream(FileInputStream(sherpaAar)).use { input ->
            ZipOutputStream(FileOutputStream(temporaryOutput)).use { zipOutput ->
                while (true) {
                    val zipEntry = input.nextEntry ?: break
                    if (zipEntry.name != "jni/x86/libonnxruntime.so") {
                        zipOutput.putNextEntry(ZipEntry(zipEntry.name))
                        input.copyTo(zipOutput)
                        zipOutput.closeEntry()
                    }
                    input.closeEntry()
                }
            }
        }
        Files.move(
            temporaryOutput.toPath(),
            output.toPath(),
            StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE
        )
        check(entry(output, "jni/x86/libonnxruntime.so") == null) {
            "The generated sherpa AAR still contains the x86 ONNX Runtime duplicate."
        }
        logger.lifecycle(
            "Selected official ONNX Runtime $onnxVersion for x86; " +
                "direct SHA-256=$directHash, sherpa build-time copy SHA-256=$sherpaHash"
        )
    }
}

val strippedSherpaAarFiles = files(strippedSherpaAar).builtBy(verifyOnnxRuntimeNativeCompatibility)

dependencies {
    implementation(strippedSherpaAarFiles)
}

tasks.named("preBuild").configure {
    dependsOn(verifyOnnxRuntimeNativeCompatibility)
}

// Android Studio may request this legacy Kotlin model task during sync. AGP 9
// provides Kotlin support directly, so keep this as a no-op compatibility task.
tasks.register("prepareKotlinBuildScriptModel")

// The in-app Privacy Policy and Terms of Use read their contact details from legal_contact.xml.
val legalContactFile = layout.projectDirectory.file("src/main/res/values/legal_contact.xml")
val verifyLegalContactFilled by tasks.registering {
    group = "verification"
    description = "Fails release builds while legal contact details are still TODO."
    inputs.file(legalContactFile)
    doLast {
        val text = legalContactFile.asFile.readText()
        check(!Regex(">\\s*TODO\\s*<").containsMatchIn(text)) {
            "Fill in src/main/res/values/legal_contact.xml before building a release."
        }
    }
}

tasks.matching { it.name.startsWith("pre") && it.name.endsWith("ReleaseBuild") }.configureEach {
    dependsOn(verifyLegalContactFilled)
}
