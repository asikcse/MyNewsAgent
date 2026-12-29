package com.mynewsagent.ml

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import java.io.File
import kotlinx.coroutines.CancellationException

/** Runs a `.litertlm` model on the CPU. Each call gets a fresh conversation, so articles cannot affect one another. */
class LiteRtGenerator(model: File, cacheDir: File) : TextGenerator {
    private val engine = Engine(
        EngineConfig(modelPath = model.path, backend = Backend.CPU(), maxNumTokens = 2560, cacheDir = cacheDir.path),
    ).also { it.initialize() }

    override suspend fun generate(system: String, user: String, maxTokens: Int): String {
        val config = ConversationConfig(
            systemInstruction = Contents.of(system),
            samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
            maxOutputToken = maxTokens,
            thinkingConfig = ThinkingConfig(enableThinking = false),
        )
        return engine.createConversation(config).use { collect(it, user) }
    }

    private suspend fun collect(conversation: Conversation, prompt: String): String {
        val out = StringBuilder()
        try {
            conversation.sendMessageStream(prompt).collect { out.append(it.toString()) }
        } catch (e: CancellationException) {
            // Cancelling the flow alone leaves the native side running.
            conversation.cancelProcess()
            throw e
        }
        return out.toString()
    }

    override fun close() = engine.close()
}
