import java.io.FileInputStream
import java.util.Properties
import java.net.URI
import java.security.MessageDigest
import org.apache.tools.ant.taskdefs.condition.Os

val keystorePropertiesFile = rootProject.file("keystore.properties")
val useKeystoreProperties = keystorePropertiesFile.canRead()
val keystoreProperties = Properties()
if (useKeystoreProperties) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization") version "2.5.0"
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}


// Native libraries built from source: llama.cpp (GGUF models) and whisper.cpp (dictation), pinned
// to exact commits. Keep these in sync with app/src/main/cpp/CMakeLists.txt.
val nativeSources = mapOf(
    "llama" to ("https://github.com/ggml-org/llama.cpp.git" to "e43fe3ba5c48839c749b328a44ea35cd85ce93df"),
    "whisper" to ("https://github.com/ggml-org/whisper.cpp.git" to "c331e9ca30b539cb5104150cabd654b6d6cd011c")
)

fun nativeSourceDir(name: String): File =
    layout.buildDirectory.dir("native-src/$name-${nativeSources.getValue(name).second}").get().asFile

android {
    // A fixed (public, debug-only) key so every debug build is signed the same way and installs
    // over the previous one; the default debug key is generated anew on each CI machine.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    if (useKeystoreProperties) {
        signingConfigs {
            create("release") {
                storeFile = rootProject.file(keystoreProperties["storeFile"]!!)
                storePassword = keystoreProperties["storePassword"] as String
                keyAlias = keystoreProperties["keyAlias"] as String
                keyPassword = keystoreProperties["keyPassword"] as String
                enableV4Signing = true
            }

            create("play") {
                storeFile = rootProject.file(keystoreProperties["storeFile"]!!)
                storePassword = keystoreProperties["storePassword"] as String
                keyAlias = keystoreProperties["uploadKeyAlias"] as String
                keyPassword = keystoreProperties["uploadKeyPassword"] as String
            }
        }
    }

    compileSdk = 37
    buildToolsVersion = "37.0.0"

    namespace = "app.grapheneos.pdfviewer"

    defaultConfig {
        applicationId = "app.grapheneos.pdfviewer"
        minSdk = 26
        targetSdk = 37
        versionCode = 34
        versionName = versionCode.toString()

        // 64-bit phones only (plus x86_64 for the emulator): the on-device AI and OCR libraries
        // are large, and every extra CPU type adds their native code again.
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }

        // llama.cpp (GGUF models) and whisper.cpp (offline dictation). Always optimised: an
        // unoptimised build is far too slow to run a language model, even for debugging.
        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DCMAKE_BUILD_TYPE=Release",
                    "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON",
                    // Sources fetched once by fetchNativeSources, shared by every ABI and variant.
                    "-DFETCHCONTENT_SOURCE_DIR_LLAMA=${nativeSourceDir("llama").absolutePath}",
                    "-DFETCHCONTENT_SOURCE_DIR_WHISPER=${nativeSourceDir("whisper").absolutePath}"
                )
            }
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testInstrumentationRunnerArguments["clearPackageData"] = "true"
    }

    testOptions {
        execution = "ANDROIDX_TEST_ORCHESTRATOR"
    }

    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".debug"
            resValue("string", "app_name", "PDF Viewer d")
        }

        getByName("release") {
            isShrinkResources = true
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (useKeystoreProperties) {
                signingConfig = signingConfigs.getByName("release")
            }
        }

        create("play") {
            initWith(getByName("release"))
            applicationIdSuffix = ".play"
            if (useKeystoreProperties) {
                signingConfig = signingConfigs.getByName("play")
            }
        }

        buildFeatures {
            compose = true
            buildConfig = true
            resValues = true
        }
    }

    androidResources {
        localeFilters += listOf("en", "ar")
        // The natural voice is read straight from the APK, without unpacking it into memory first.
        noCompress += "onnx"
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    packaging {
        jniLibs {
            // Native libraries are extracted on install so that ggml can list its CPU variants
            // (libggml-cpu-*.so) and load the best one for the phone.
            useLegacyPackaging = true
            // Only linked against at build time: the phone's own OpenCL driver is used instead.
            excludes += "**/libOpenCL.so"
        }
    }
}

// sherpa-onnx (Apache-2.0) speaks with the natural voice below and with neural voices installed by the
// user (Piper / VITS). It is published as an AAR on its GitHub releases only, so the pinned
// file is downloaded once and checked against its SHA-256 before it is used. 1.13.8 is the last
// release with espeak-ng, which Piper voices (Arabic among them) need to turn text into sounds.
val sherpaOnnxVersion = "1.13.8"
val sherpaOnnxSha256 = "633c24321e06b1fe79feafa03ea16cbc0f8a286641e2da3559bac91bdb13bd96"
val sherpaOnnxAar: File = run {
    val file = rootProject.layout.projectDirectory.file(".gradle/deps/sherpa-onnx-$sherpaOnnxVersion.aar").asFile
    fun sha256(f: File): String = MessageDigest.getInstance("SHA-256")
        .digest(f.readBytes()).joinToString("") { "%02x".format(it) }
    if (!file.exists() || sha256(file) != sherpaOnnxSha256) {
        file.parentFile.mkdirs()
        val url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaOnnxVersion/sherpa-onnx-$sherpaOnnxVersion.aar"
        val temp = File(file.parentFile, file.name + ".part")
        URI(url).toURL().openStream().use { input -> temp.outputStream().use { input.copyTo(it) } }
        check(sha256(temp) == sherpaOnnxSha256) { "sherpa-onnx AAR checksum mismatch" }
        temp.renameTo(file)
    }
    file
}

// The natural voice that reads aloud: Supertonic 3 (OpenRAIL-M, see natural-voice-LICENSE.txt in the
// assets), as sherpa-onnx packs it. The app has no internet access, so the voice comes in the APK.
abstract class FetchNaturalVoice : DefaultTask() {
    @get:Input abstract val url: Property<String>
    @get:Input abstract val sha256: Property<String>
    @get:Input abstract val files: ListProperty<String>
    /** Where the download is kept for the next clean build. */
    @get:Internal abstract val archive: RegularFileProperty
    @get:OutputDirectory abstract val assets: DirectoryProperty
    @get:Inject abstract val archives: ArchiveOperations
    @get:Inject abstract val fileSystem: FileSystemOperations

    @TaskAction
    fun fetch() {
        val file = archive.get().asFile
        if (!file.exists() || hash(file) != sha256.get()) {
            file.parentFile.mkdirs()
            URI(url.get()).toURL().openStream().use { input -> file.outputStream().use { input.copyTo(it) } }
            check(hash(file) == sha256.get()) { "Natural voice checksum mismatch" }
        }
        fileSystem.sync {
            from(archives.tarTree(archives.bzip2(file))) {
                include(files.get().map { "**/$it" })
                eachFile { path = "natural-voice/$name" }
                includeEmptyDirs = false
            }
            into(assets)
        }
        val missing = files.get() - assets.get().dir("natural-voice").asFile.list().orEmpty().toSet()
        check(missing.isEmpty()) { "The natural voice has no $missing" }
    }

    private fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            generateSequence { input.read(buffer).takeIf { it >= 0 } }.forEach { digest.update(buffer, 0, it) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

val fetchNaturalVoice = tasks.register<FetchNaturalVoice>("fetchNaturalVoice") {
    val name = "sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2"
    url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$name"
    sha256 = "82fa96f91c4ef8abaae3a14a3f4153facf88bed821d1f7331cec2700f432c427"
    files = listOf(
        "duration_predictor.int8.onnx", "text_encoder.int8.onnx", "vector_estimator.int8.onnx",
        "vocoder.int8.onnx", "tts.json", "unicode_indexer.bin", "voice.bin"
    )
    archive = rootProject.layout.projectDirectory.file(".gradle/deps/$name")
}

androidComponents.onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(fetchNaturalVoice, FetchNaturalVoice::assets)
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.06.01"))

    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")

    implementation("androidx.core:core-ktx:1.19.0")
    implementation("androidx.navigation:navigation-compose:2.9.8")
    implementation("com.google.android.material:material:1.14.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    // On-device LLM runtime (Gemma, Qwen, ...) that loads .litertlm models from local storage.
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.18.1")
    // On-device OCR (Arabic + English) for selecting text inside pictures.
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    // Neural text-to-speech with an installed voice, and unpacking its .tar.bz2 / .zip archive.
    implementation(files(sherpaOnnxAar))
    implementation("org.apache.commons:commons-compress:1.27.1")

    // The search and AI logic that needs no phone (src/test).
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:rules:1.7.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.test.espresso:espresso-contrib:3.7.0")
    androidTestImplementation("androidx.test.espresso:espresso-intents:3.7.0")
    androidTestImplementation("androidx.test.ext:junit-ktx:1.3.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.4.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestUtil("androidx.test:orchestrator:1.6.1")
}

fun getCommand(command: String, winExt: String = "cmd"): String {
    return if (Os.isFamily(Os.FAMILY_WINDOWS)) "$command.$winExt" else command
}

val npmSetup = tasks.register("npmSetup", Exec::class) {
    workingDir = rootDir
    commandLine(getCommand("npm"), "ci", "--ignore-scripts")
}

val processStatic = tasks.register("processStatic", Exec::class) {
    workingDir = rootDir
    dependsOn(npmSetup)
    commandLine(getCommand("node", "exe"), "process_static.js")
}

val cleanStatic = tasks.register("cleanStatic", Delete::class) {
    delete("src/main/assets/viewer", "src/debug/assets/viewer")
}

tasks.preBuild {
    dependsOn(processStatic)
}

tasks.clean {
    dependsOn(cleanStatic)
}

// Shallow fetch of each pinned commit, once; CMake then uses these instead of cloning per ABI.
val fetchNativeSources = nativeSources.map { (name, source) ->
    val (repository, commit) = source
    val dir = nativeSourceDir(name)
    tasks.register("fetch${name.replaceFirstChar { it.uppercase() }}Sources", Exec::class) {
        inputs.property("commit", commit)
        outputs.dir(dir)
        onlyIf { !File(dir, ".fetched").exists() }
        commandLine(
            "sh", "-c",
            "set -e; rm -rf \"$dir\"; mkdir -p \"$dir\"; cd \"$dir\"; git init -q; " +
                "git remote add origin $repository; git fetch -q --depth 1 origin $commit; " +
                "git checkout -q FETCH_HEAD; touch .fetched"
        )
    }
}

tasks.configureEach {
    if (name.contains("CMake") || name.startsWith("externalNativeBuild")) {
        dependsOn(fetchNativeSources)
    }
}
