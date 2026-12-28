import java.time.Instant
import java.time.ZoneOffset

import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val version = Properties().apply { rootProject.file("version.properties").inputStream().use { load(it) } }

// The signing key never lives in the repo. The release workflow passes it in through these variables.
val keyFile: String? = System.getenv("SIGNING_KEY_FILE")

android {
    namespace = "app.goaltracker.planner"
    compileSdk = 36

    defaultConfig {
        // Never change the id: phones would treat it as another app and lose the progress.
        applicationId = "app.goaltracker.planner"
        minSdk = 26
        // Play Protect warns about an app made for a much older Android than the phone has. Raise this every year.
        targetSdk = 36
        // -PnextVersion makes the version after this one, for the test that updates the app from inside.
        val next = providers.gradleProperty("nextVersion").isPresent
        versionCode = version.getProperty("code").toInt() + if (next) 1 else 0
        versionName = version.getProperty("name") + if (next) "-next" else ""
        testInstrumentationRunner = "android.test.InstrumentationTestRunner"
    }

    signingConfigs {
        if (keyFile != null) create("release") {
            storeFile = file(keyFile)
            storePassword = System.getenv("SIGNING_STORE_PASSWORD")
            keyAlias = System.getenv("SIGNING_KEY_ALIAS") ?: "goaltracker"
            keyPassword = System.getenv("SIGNING_KEY_PASSWORD") ?: System.getenv("SIGNING_STORE_PASSWORD")
        }
    }

    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release {
            isMinifyEnabled = false
            // No key, no signed build. The release workflow stops before it gets here without one.
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    // The plan guide and the template in docs are the ones inside the app, so they can't drift apart.
    sourceSets["main"].assets.srcDir(rootProject.file("docs/plan-file"))
    sourceSets["test"].resources.srcDir("src/test/resources")

    testOptions.unitTests.isIncludeAndroidResources = true
    // A failed test says in the log what was on the screen.
    testOptions.unitTests.all { it.testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    // What the app shows depends on the time of day, so for the tests it is always the morning.
    val ahead = (10 - Instant.now().atOffset(ZoneOffset.UTC).hour).let { if (it < -12) it + 24 else it }
    testOptions.unitTests.all { it.systemProperty("user.timezone", "GMT%+03d:00".format(ahead)) }
    lint {
        abortOnError = true
        textReport = true // so that a run's log shows every finding, not only the first
    }
    packaging { resources.excludes += "META-INF/*.kotlin_module" }
}

dependencies {
    implementation(project(":core"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
