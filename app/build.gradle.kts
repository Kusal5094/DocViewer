import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
}

val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
  if (keystorePropsFile.exists()) {
    keystorePropsFile.inputStream().use { load(it) }
  }
}

val donationPropsFile = rootProject.file("donation.properties")
val donationProps = Properties().apply {
  if (donationPropsFile.exists()) {
    donationPropsFile.inputStream().use { load(it) }
  }
}

fun buildConfigString(value: String): String {
  val escaped = value
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
    .replace("\r", "")
    .replace("\n", "\\n")
  return "\"$escaped\""
}

android {
  namespace = "com.example.docviewer"
  compileSdk = 35
  defaultConfig {
    applicationId = "com.kusal.docviewer"
    minSdk = 24
    targetSdk = 35
    versionCode = 18
    versionName = "2.4.1"
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    buildConfigField(
      "String",
      "DONATION_GOAL",
      buildConfigString(donationProps.getProperty("donationGoal", "\$25").trim().ifEmpty { "\$25" }),
    )
    buildConfigField(
      "String",
      "DONATION_BANK_NAME",
      buildConfigString(donationProps.getProperty("donationBankName", "").trim()),
    )
    buildConfigField(
      "String",
      "DONATION_BRANCH",
      buildConfigString(donationProps.getProperty("donationBranch", "").trim()),
    )
    buildConfigField(
      "String",
      "DONATION_ACCOUNT_NAME",
      buildConfigString(donationProps.getProperty("donationAccountName", "").trim()),
    )
    buildConfigField(
      "String",
      "DONATION_ACCOUNT_NUMBER",
      buildConfigString(donationProps.getProperty("donationAccountNumber", "").trim()),
    )
    buildConfigField(
      "String",
      "DONATION_WHATSAPP",
      buildConfigString(donationProps.getProperty("donationWhatsapp", "").trim()),
    )
    buildConfigField(
      "String",
      "DONATION_LINK",
      buildConfigString(donationProps.getProperty("donationLink", "").trim()),
    )
  }

  signingConfigs {
    create("release") {
      val storePath = keystoreProps.getProperty("storeFile")
      if (!storePath.isNullOrBlank()) {
        storeFile = rootProject.file(storePath)
        storePassword = keystoreProps.getProperty("storePassword")
        keyAlias = keystoreProps.getProperty("keyAlias")
        keyPassword = keystoreProps.getProperty("keyPassword")
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      ndk {
        // Keep real Android phone ABIs (drops desktop x86/x86_64 emulator OCR libs to halve APK size)
        abiFilters += listOf("arm64-v8a", "armeabi-v7a")
      }
      if (!keystoreProps.getProperty("storeFile").isNullOrBlank()) {
        signingConfig = signingConfigs.getByName("release")
      }
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
    aidl = false
    buildConfig = true
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
  androidResources {
    // Keep ML Kit OCR model files uncompressed so native mmap() can read them directly
    noCompress += listOf("tflite", "binarypb", "fb", "bincfg")
  }
  lint {
    checkReleaseBuilds = false
  }
}

kotlin {
  jvmToolchain(17)
}

gradle.taskGraph.whenReady {
  val buildingAssembleRelease = allTasks.any { it.name.equals("assembleRelease", ignoreCase = true) }
  val buildingBundleRelease = allTasks.any { it.name.equals("bundleRelease", ignoreCase = true) }
  if ((buildingAssembleRelease || buildingBundleRelease) && keystoreProps.getProperty("storeFile").isNullOrBlank()) {
    throw GradleException(
      "Missing keystore.properties for release build! Refusing to sign a release build with the debug keystore."
    )
  }
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  // Core Android dependencies
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)

  // Legacy Excel (.xls BIFF8/BIFF5) parser & writer
  implementation(libs.jxl) {
    exclude(group = "log4j", module = "log4j")
  }

  // Bundled 100% offline Latin/English OCR for Smart Scanner
  implementation(libs.mlkit.text.recognition)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)
  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Local tests: jUnit, coroutines, Android runner
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)

  // Instrumented tests: jUnit rules and runners
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)
}
