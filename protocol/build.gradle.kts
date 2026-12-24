// The device-independent half: no Android plugin or SDK, so `./gradlew :protocol:test`
// runs on any JVM. The wire formats need a phone to be discovered, not to be checked.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    // `compileOnly`: Android ships `org.json` on its boot classpath, so packaging the Maven
    // artifact would add a shadowed second copy to the APK. The JVM tests still get it.
    compileOnly(libs.json)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}

tasks.test {
    testLogging { showStandardStreams = false }
}
