import java.time.Instant
import java.time.ZoneOffset

plugins { id("org.jetbrains.kotlin.jvm") }

val root = file("../..")
val android = "14-robolectric-10818077"
val runtimeJar: Configuration by configurations.creating
val runtimeJar2: Configuration by configurations.creating

dependencies {
    implementation(project(":core"))
    compileOnly("org.robolectric:android-all:$android")
    testImplementation("org.robolectric:android-all:$android")
    testImplementation("junit:junit:4.13.2")
    // These helpers live on Google's servers and the tests don't use them.
    testImplementation("org.robolectric:robolectric:4.14.1") { listOf("androidx.test", "androidx.annotation", "androidx.test.services", "androidx.test.espresso").forEach { exclude(group = it) } }
    // Robolectric runs the tests on Android 14 and also looks at the newest one it knows.
    runtimeJar("org.robolectric:android-all:$android") { isTransitive = false }
    runtimeJar2("org.robolectric:android-all:15-robolectric-12650502") { isTransitive = false }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    sourceSets["main"].kotlin.srcDirs("$root/app/src/main/kotlin")
    sourceSets["test"].kotlin.srcDirs("$root/app/src/test/kotlin")
}
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

val runtimeDir = layout.buildDirectory.dir("android")
val copyRuntime by tasks.registering(Copy::class) { from(runtimeJar, runtimeJar2); into(runtimeDir) }

tasks.test {
    // What the app shows depends on the time of day, so for the tests it is always the morning.
    val ahead = (10 - Instant.now().atOffset(ZoneOffset.UTC).hour).let { if (it < -12) it + 24 else it }
    systemProperty("user.timezone", "GMT%+03d:00".format(ahead))
    dependsOn(copyRuntime)
    maxHeapSize = "2g"
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.usePreinstrumentedJars", "false")
    systemProperty("robolectric.dependency.dir", runtimeDir.get().asFile.path)
    systemProperty("screens", System.getenv("SCREENS") ?: "")
    systemProperty("app.assets", "$root/app/src/main/assets")
    systemProperty("app.texts", "$root/docs/plan-file")
    testLogging { showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.SHORT }
}
