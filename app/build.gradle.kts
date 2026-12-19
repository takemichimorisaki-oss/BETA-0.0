import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy
import java.io.File
import java.util.Base64
import javax.inject.Inject
import org.gradle.process.ExecOperations

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.senseipingui.kxmpzq"
    minSdk = 24
    targetSdk = 36
    versionCode = 1
    versionName = "1.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      resValue("string", "firebase_app_check_debug_token", "B42EB84E-68EB-4227-B9A2-55FB8231A4C3")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
    resValues = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  // implementation(libs.coil.compose)
  // implementation(libs.converter.moshi)
  implementation(libs.firebase.ai)
  // implementation(libs.firebase.firestore)
  // implementation(libs.firebase.auth)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  implementation(libs.firebase.appcheck.recaptcha)
  implementation(libs.firebase.appcheck.debug)
  implementation("com.google.mlkit:text-recognition:16.0.1")
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  // implementation(libs.okhttp)
  implementation(libs.pdfbox.android)
  implementation(libs.mlkit.text.recognition)
  implementation(libs.androidx.work.runtime.ktx)
  implementation(files("libs/sherpa-onnx-1.12.15.aar"))
  implementation(libs.commons.compress)
  // implementation(libs.play.services.location)
  // implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  testImplementation(libs.androidx.work.testing)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  // "ksp"(libs.moshi.kotlin.codegen)
}

abstract class EnsureDebugKeystoreTask @Inject constructor(
  private val execOperations: ExecOperations
) : DefaultTask() {
  @get:Internal
  abstract val keystoreFileProperty: RegularFileProperty

  @get:Internal
  abstract val base64FileProperty: RegularFileProperty

  @TaskAction
  fun ensureKeystore() {
    val keystoreFile = keystoreFileProperty.get().asFile
    if (keystoreFile.exists()) return

    keystoreFile.parentFile?.mkdirs()
    val base64File = base64FileProperty.get().asFile
    if (base64File.exists() && base64File.length() > 0L) {
      val decoded = runCatching {
        val encoded = base64File.readText(Charsets.UTF_8).replace("\\s+".toRegex(), "")
        Base64.getDecoder().decode(encoded)
      }.getOrNull()
      if (decoded != null && decoded.isNotEmpty()) {
        keystoreFile.writeBytes(decoded)
        logger.lifecycle("Generated debug.keystore from debug.keystore.base64 at ${keystoreFile.absolutePath}")
        return
      }
    }

    val javaHome = System.getProperty("java.home")
    val keytoolExe =
      listOf("bin/keytool.exe", "bin/keytool")
        .map { File(javaHome, it) }
        .firstOrNull { it.exists() }
        ?.absolutePath ?: "keytool"

    execOperations.exec {
      commandLine(
        keytoolExe,
        "-genkeypair",
        "-keystore",
        keystoreFile.absolutePath,
        "-storepass",
        "android",
        "-keypass",
        "android",
        "-alias",
        "androiddebugkey",
        "-keyalg",
        "RSA",
        "-keysize",
        "2048",
        "-validity",
        "10000",
        "-dname",
        "CN=Android Debug,O=Android,C=US"
      )
    }
    logger.lifecycle("Generated missing debug.keystore automatically at ${keystoreFile.absolutePath}")
  }
}

val ensureDebugKeystore by tasks.registering(EnsureDebugKeystoreTask::class) {
  keystoreFileProperty.set(rootProject.layout.projectDirectory.file("debug.keystore"))
  base64FileProperty.set(rootProject.layout.projectDirectory.file("debug.keystore.base64"))
  onlyIf { !keystoreFileProperty.get().asFile.exists() }
}

tasks.matching {
  it.name == "preDebugBuild" ||
    it.name == "validateSigningDebug" ||
    it.name == "validateSigningDebugAndroidTest" ||
    it.name == "packageDebug" ||
    it.name == "signDebugBundle"
}.configureEach {
  dependsOn(ensureDebugKeystore)
}
