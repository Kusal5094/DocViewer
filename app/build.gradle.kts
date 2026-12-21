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

val proPropsFile = rootProject.file("pro_release.properties")
val proProps = Properties().apply {
  if (proPropsFile.exists()) {
    proPropsFile.inputStream().use { load(it) }
  }
}

val isPlayStoreBuild = (project.findProperty("playStore") as? String)?.toBoolean() == true
val forcePublicStub = (project.findProperty("publicBuild") as? String)?.toBoolean() == true
val hasPrivateProSource = !forcePublicStub && file("src/privatePro/kotlin").exists()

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
    versionCode = 10
    versionName = "1.4.4"
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    val directEnabled = !isPlayStoreBuild
    buildConfigField("boolean", "ENABLE_DIRECT_ACTIVATION", directEnabled.toString())
    buildConfigField(
      "String",
      "PRO_ACTIVATION_PUBLIC_KEY",
      buildConfigString(if (directEnabled) proProps.getProperty("activationPublicKey", "").trim() else ""),
    )
    buildConfigField(
      "String",
      "PAYMENT_AMOUNT",
      buildConfigString(
        if (directEnabled) proProps.getProperty("paymentAmount", "LKR 500").trim().ifEmpty { "LKR 500" } else "",
      ),
    )
    buildConfigField(
      "String",
      "PAYMENT_BANK_NAME",
      buildConfigString(if (directEnabled) proProps.getProperty("paymentBankName", "").trim() else ""),
    )
    buildConfigField(
      "String",
      "PAYMENT_BRANCH",
      buildConfigString(if (directEnabled) proProps.getProperty("paymentBranch", "").trim() else ""),
    )
    buildConfigField(
      "String",
      "PAYMENT_ACCOUNT_NAME",
      buildConfigString(if (directEnabled) proProps.getProperty("paymentAccountName", "").trim() else ""),
    )
    buildConfigField(
      "String",
      "PAYMENT_ACCOUNT_NUMBER",
      buildConfigString(if (directEnabled) proProps.getProperty("paymentAccountNumber", "").trim() else ""),
    )
    buildConfigField(
      "String",
      "PAYMENT_WHATSAPP",
      buildConfigString(if (directEnabled) proProps.getProperty("paymentWhatsapp", "").trim() else ""),
    )
  }

  sourceSets {
    getByName("main") {
      kotlin.directories.add(if (hasPrivateProSource) "src/privatePro/kotlin" else "src/publicStub/kotlin")
    }
    getByName("test") {
      if (hasPrivateProSource && file("src/privateProTest/kotlin").exists()) {
        kotlin.directories.add("src/privateProTest/kotlin")
      }
    }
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
  val allowDirectBundle = (project.findProperty("allowDirectBundle") as? String)?.toBoolean() == true
  if (buildingBundleRelease && !isPlayStoreBuild && !allowDirectBundle) {
    throw GradleException(
      "bundleRelease must be invoked with -PplayStore=true so off-Play bank transfer & ANDROID_ID code are stripped for Google Play review."
    )
  }
  if (buildingAssembleRelease && hasPrivateProSource && !isPlayStoreBuild &&
    proProps.getProperty("activationPublicKey").isNullOrBlank()
  ) {
    throw GradleException(
      "Missing activationPublicKey in pro_release.properties for Direct Pro release APK."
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

  // Google Play Billing for Pro features
  implementation(libs.play.billing)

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
