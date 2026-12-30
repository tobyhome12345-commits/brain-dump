plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin { jvmToolchain(21) }

// RealModelCheck runs the app's own LiteRT-LM code on a desktop.
sourceSets.test { kotlin.srcDir("../app/src/litert/kotlin") }

dependencies {
    api(libs.coroutines.core)
    api(libs.serialization.json)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    // Lets RealModelCheck run the same prompt on the real model on a desktop CPU.
    testImplementation(libs.litertlm.jvm)
}

tasks.test {
    // RealModelCheck is skipped unless BRAINDUMP_MODEL points at a .litertlm file.
    environment("BRAINDUMP_MODEL", System.getenv("BRAINDUMP_MODEL") ?: "")
    environment("BRAINDUMP_CASES", System.getenv("BRAINDUMP_CASES") ?: "")
    outputs.upToDateWhen { System.getenv("BRAINDUMP_MODEL").isNullOrEmpty() }
    testLogging {
        showStandardStreams = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
