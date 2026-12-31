import java.net.URI
import java.security.MessageDigest
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    kotlin("plugin.compose")
}

/**
 * Downloads the speech model that recognises the wake phrase, which is too large for the
 * repository.
 */
abstract class SpeechModel : DefaultTask() {
    @get:Input abstract val url: Property<String>
    @get:Input abstract val sha256: Property<String>
    @get:OutputDirectory abstract val folder: DirectoryProperty

    @TaskAction
    fun download() {
        val bytes = URI(url.get()).toURL().openStream().use { it.readBytes() }
        val sum =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
                "%02x".format(it)
            }
        check(sum == sha256.get()) { "The speech model at ${url.get()} is not the expected file" }
        folder.get().file(url.get().substringAfterLast('/')).asFile.writeBytes(bytes)
    }
}

/** Fails when the interface writes colours or corners as numbers, against `docs/design.md`. */
abstract class CheckDesign : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection
    @get:OutputFile abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val number = Regex("""\bColor\(0x|\bRoundedCornerShape\(""")
        val found =
            sources.files.sorted().flatMap { file ->
                file.readLines().mapIndexedNotNull { i, line ->
                    "${file.path}:${i + 1}: ${line.trim()}".takeIf { number in line }
                }
            }
        report.get().asFile.writeText(found.joinToString("\n"))
        check(found.isEmpty()) {
            "Use the colours and shapes in Theme.kt, as docs/design.md says:\n" +
                found.joinToString("\n")
        }
    }
}

val checkDesign =
    tasks.register<CheckDesign>("checkDesign") {
        sources.from(
            fileTree("src/main/kotlin/net/ruippeixotog/metaportalhome/ui") {
                exclude("Theme.kt", "WeatherArt.kt", "LineArt.kt", "backgrounds/**")
            },
        )
        report = layout.buildDirectory.file("reports/design.txt")
    }

tasks.named("preBuild") { dependsOn(checkDesign) }

val speechModel =
    tasks.register<SpeechModel>("speechModel") {
        url = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
        sha256 = "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498"
    }

androidComponents.onVariants {
    it.sources.assets?.addGeneratedSourceDirectory(speechModel, SpeechModel::folder)
}

android {
    namespace = "net.ruippeixotog.metaportalhome"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "net.ruippeixotog.metaportalhome"
        minSdk = 28
        // Portal runs Android 10.
        targetSdk = 29
        versionCode = 1
        versionName = "0.1"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    sourceSets["main"].assets.directories += "../config"
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1,versions/**}" }
    // The app is only for Portal, which is an ARM device.
    lint { disable += listOf("ExpiredTargetSdkVersion", "ChromeOsAbiSupport") }
}

kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("com.google.zxing:core:3.6.0")
    implementation("com.alphacephei:vosk-android:0.3.75") { exclude(group = "net.java.dev.jna") }
    implementation("net.java.dev.jna:jna:5.19.1@aar")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
}
