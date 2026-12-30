plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin { jvmToolchain(21) }

// RealModelRun runs the app's own LiteRT-LM code on a desktop.
sourceSets.test { kotlin.srcDir("../app/src/litert/kotlin") }

dependencies {
    api(libs.coroutines.core)
    api(libs.serialization.json)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    // Lets RealModelRun run the same prompt on the real model on a desktop CPU.
    testImplementation(libs.litertlm.jvm)
}

tasks.test {
    testLogging {
        showStandardStreams = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

// Used by ci/ai-tests.sh, which runs the real model outside Gradle.
tasks.register("printTestClasspath") {
    val classpath = sourceSets.test.get().runtimeClasspath
    doLast { println("CP=${classpath.asPath}") }
}
