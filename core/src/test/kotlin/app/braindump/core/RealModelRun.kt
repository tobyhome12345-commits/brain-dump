package app.braindump.core

import app.braindump.ai.ask
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.system.exitProcess

/**
 * Runs the AI tests with the REAL model, through the app's own LiteRT-LM code, prompt, settings and checks.
 * See ai-tests.sh. Arguments: model file, "practice", "must" or "secret", worker number, worker count, output file.
 *
 * Secret tests only write pass or fail, so nobody can tune on them by accident. "secret-open" shows the details of the
 * ones named in the last argument. Any test opened like that must be replaced afterwards.
 */
fun main(args: Array<String>) {
    val (model, suite, worker, workers) = args
    val out = File(args[4])
    val names = args.getOrNull(5)?.split(";").orEmpty()
    val cases = when (suite) {
        "must" -> MUST_PASS
        "practice" -> PRACTICE
        "secret", "secret-open" -> SECRET
        else -> error("Unknown suite $suite")
    }.withIndex().filter { (i, case) -> i % workers.toInt() == worker.toInt() && (names.isEmpty() || names.any { it in case.name }) }

    val threads = System.getenv("AI_THREADS")?.toInt()
    Engine(EngineConfig(modelPath = model, backend = Backend.CPU(threads), maxNumTokens = 4096)).use { engine ->
        engine.initialize()
        val ai = object : TextAi {
            override suspend fun generate(request: AiRequest, attempt: Int) = engine.ask(request, attempt, forceJson = true)
        }
        for ((i, case) in cases) {
            val result = runBlocking { AiCaseRunner(ai).run(case) }
            out.appendText(
                buildString {
                    append("%02d\t%s\t%s\t%s\t%d\n".format(i, if (result.passed) "PASS" else "FAIL", if (result.harmed) "HARMED" else "-", case.group, result.millis))
                    if (suite != "secret") {
                        append("   dump: ${case.dumps.joinToString(" >> ")}\n")
                        result.replies.forEach { append("   ai: $it\n") }
                        result.error?.let { append("   error: $it\n") }
                        if (!result.passed) append("   want: ${case.expect}\n")
                        append("   got: ${result.got}\n")
                    }
                },
            )
        }
    }
    exitProcess(0)
}
