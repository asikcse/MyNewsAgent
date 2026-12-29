package com.mynewsagent.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.lang.Character.UnicodeScript
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.sqrt

/** Turns text into a unit-length vector. [id] is part of every cache key, so changing models invalidates the cache. */
interface Embedder : AutoCloseable {
    val id: String
    fun embed(text: String): FloatArray
    /** False when the text is mostly in a script the model was not packaged for. */
    fun supports(text: String): Boolean
}

/** Sentence-transformer style encoder (mean pooling, L2 normalised) on ONNX Runtime's CPU backend. */
class OnnxEmbedder(
    model: ByteArray,
    tokenizer: ByteArray,
    override val id: String,
    threads: Int = 2,
) : Embedder {
    private val environment = OrtEnvironment.getEnvironment()
    private val tokenizer = BpeTokenizer(tokenizer)
    private val session: OrtSession = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(threads)
        environment.createSession(model, options)
    }

    override fun supports(text: String) = Text.share(text, UnicodeScript.LATIN) + Text.share(text, UnicodeScript.BENGALI) >= 0.5

    override fun embed(text: String): FloatArray {
        val ids = tokenizer.encode(text)
        val shape = longArrayOf(1, ids.size.toLong())
        val inputs = LinkedHashMap<String, OnnxTensor>()
        try {
            inputs["input_ids"] = OnnxTensor.createTensor(environment, LongBuffer.wrap(ids), shape)
            inputs["attention_mask"] = OnnxTensor.createTensor(environment, LongBuffer.wrap(LongArray(ids.size) { 1 }), shape)
            session.run(inputs).use { result ->
                return pool((result[0] as OnnxTensor).floatBuffer, ids.size)
            }
        } finally {
            inputs.values.forEach { it.close() }
        }
    }

    private fun pool(hidden: FloatBuffer, tokens: Int): FloatArray {
        val size = hidden.remaining() / tokens
        val sum = FloatArray(size)
        for (t in 0 until tokens) for (d in 0 until size) sum[d] += hidden.get(t * size + d)
        var norm = 0.0
        for (v in sum) norm += v.toDouble() * v
        val scale = (1.0 / sqrt(norm).coerceAtLeast(1e-12)).toFloat()
        for (d in sum.indices) sum[d] *= scale
        return sum
    }

    override fun close() = session.close()
}

internal fun dot(a: FloatArray, b: FloatArray): Double {
    var s = 0.0
    for (i in a.indices) s += a[i].toDouble() * b[i]
    return s
}
