import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.parcelize)
}

// The app's signing key comes from keystore.properties in the project root, or else from the
// ANDROID_KEY* environment variables. Without either, builds use the debug keystore.
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.isFile) file.reader().use { load(it) }
}

fun signingValue(property: String, variable: String): String? =
    (keystoreProperties.getProperty(property) ?: providers.environmentVariable(variable).orNull)
        ?.takeIf { it.isNotEmpty() }

val keystorePath = signingValue("storeFile", "ANDROID_KEYSTORE_PATH")
val keystorePassword = signingValue("storePassword", "ANDROID_KEYSTORE_PASSWORD")
val signingKeyAlias = signingValue("keyAlias", "ANDROID_KEY_ALIAS")
val signingKeyPassword = signingValue("keyPassword", "ANDROID_KEY_PASSWORD")
val signingSettings =
    listOf(keystorePath, keystorePassword, signingKeyAlias, signingKeyPassword)
val hasSigningKey = signingSettings.all { it != null }

// A half-configured key must not silently fall back: that APK could not update the app.
if (!hasSigningKey && signingSettings.any { it != null }) {
    throw GradleException(
        "Signing is only partly configured. Set all of storeFile, storePassword, keyAlias " +
            "and keyPassword in keystore.properties (or all four ANDROID_KEY* variables), " +
            "or none of them.",
    )
}

android {
    namespace = "com.pesobudget.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pesobudget.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasSigningKey) {
            create("app") {
                storeFile = rootProject.file(keystorePath!!)
                storePassword = keystorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
            }
        }
    }

    // Both build types share the applicationId and the key, so either can update the other.
    buildTypes {
        val appSigning = signingConfigs.getByName(if (hasSigningKey) "app" else "debug")
        debug {
            signingConfig = appSigning
        }
        release {
            signingConfig = appSigning
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi",
            "-opt-in=kotlinx.coroutines.FlowPreview",
        )
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        // A plain-text report that CI can print.
        textReport = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

// The debug and release runs of Room write the same schema file. Run in parallel, one can read
// it while the other has only just created it, and fail with "Empty schema file".
tasks.configureEach {
    if (name == "kspReleaseKotlin") mustRunAfter("kspDebugKotlin")
}

// Robolectric's Android runtime is resolved by Gradle, so it is cached with other
// dependencies instead of being downloaded again while the tests run.
// Two versions are needed: the SDK the tests run on, and the compile SDK, which
// Robolectric uses to read the app package. Separate configurations keep both.
val robolectricRuntime: Configuration by configurations.creating { isTransitive = false }
val robolectricCompileSdk: Configuration by configurations.creating { isTransitive = false }
val robolectricDir = layout.buildDirectory.dir("robolectric")
val copyRobolectricRuntime by tasks.registering(Copy::class) {
    from(robolectricRuntime, robolectricCompileSdk)
    into(robolectricDir)
}
tasks.withType<Test>().configureEach {
    dependsOn(copyRobolectricRuntime)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricDir.get().asFile.absolutePath)
}

// Prints a test total and full failures, so results are visible in the CI log.
tasks.withType<Test>().configureEach {
    testLogging {
        events(TestLogEvent.FAILED, TestLogEvent.SKIPPED)
        exceptionFormat = TestExceptionFormat.FULL
    }
    addTestListener(object : TestListener {
        override fun beforeSuite(suite: TestDescriptor) = Unit
        override fun beforeTest(testDescriptor: TestDescriptor) = Unit
        override fun afterTest(testDescriptor: TestDescriptor, result: TestResult) = Unit
        override fun afterSuite(suite: TestDescriptor, result: TestResult) {
            if (suite.parent == null) {
                println(
                    "TEST TOTAL: ${result.testCount} run, ${result.successfulTestCount} passed, " +
                        "${result.failedTestCount} failed, ${result.skippedTestCount} skipped",
                )
            }
        }
    })
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.room.paging)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.coil.compose)
    implementation(libs.vico.compose.m3)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    // Must match the sdk in src/test/resources/robolectric.properties (API 34).
    robolectricRuntime(libs.robolectric.runtime)
    robolectricCompileSdk(libs.robolectric.compileSdk)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.coroutines.test)
    // Screens are launched and driven under Robolectric.
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.ext.junit)
}
