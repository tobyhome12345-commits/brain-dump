@file:OptIn(ExperimentalApi::class)

package app.braindump.ai

import app.braindump.core.AiRequest
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.ResponseFormat
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One question, one answer, in a brand new conversation.
 *
 * [forceJson] makes LiteRT-LM only pick words that fit the request's JSON schema.
 * Cancelling the coroutine stops the model. LiteRT-LM's own Flow does not do that (its awaitClose is
 * empty), so this uses the callback version and calls cancelProcess itself.
 */
suspend fun Engine.ask(request: AiRequest, attempt: Int, forceJson: Boolean): String {
    val config = ConversationConfig(
        systemInstruction = Contents.of(request.system),
        initialMessages = request.examples.flatMap { (question, reply) -> listOf(Message.user(question), Message.model(reply)) },
        // First try: always the most likely word. Retry: a little variety, so it doesn't repeat its mistake.
        samplerConfig = SamplerConfig(topK = if (attempt == 0) 1 else 20, topP = 0.9, temperature = 0.3),
        extraContext = mapOf("enable_thinking" to false),
        thinkingConfig = ThinkingConfig(enableThinking = false),
        maxOutputToken = 1024,
        enableResponseFormat = forceJson,
    )
    val conversation = createConversation(config)
    val reply = StringBuffer()
    val finished = CompletableDeferred<Unit>()
    var started = false
    try {
        conversation.sendMessageStream(
            request.user,
            object : MessageCallback {
                override fun onMessage(message: Message) {
                    reply.append(message.contents.toString())
                }

                override fun onDone() {
                    finished.complete(Unit)
                }

                override fun onError(throwable: Throwable) {
                    finished.completeExceptionally(throwable)
                }
            },
            responseFormat = if (forceJson) ResponseFormat.json(request.jsonSchema) else null,
        )
        started = true
        finished.await()
        return reply.toString()
    } finally {
        withContext(NonCancellable) {
            if (started && !finished.isCompleted) {
                runCatching { conversation.cancelProcess() }
                // The native side must let go before the conversation is freed.
                withTimeoutOrNull(15_000) { runCatching { finished.await() } }
            }
            conversation.close()
        }
    }
}
