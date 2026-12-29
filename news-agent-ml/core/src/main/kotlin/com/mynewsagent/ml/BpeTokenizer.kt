package com.mynewsagent.ml

import java.nio.ByteBuffer
import java.util.Arrays

/** Byte-pair tokenizer for the matching model. Reads the tokenizer.bin written by tools/build_matching_model.py. */
internal class BpeTokenizer(data: ByteArray, private val maxTokens: Int = 256) {
    private val bos: Int
    private val eos: Int
    private val bytes: IntArray
    private val characters = HashMap<Int, Int>()
    // Merges as sorted arrays, because a hash map of a quarter of a million pairs would cost tens of megabytes.
    private val pairs: LongArray
    private val rankOf: IntArray
    private val results: IntArray

    init {
        val b = ByteBuffer.wrap(data)
        bos = b.int
        eos = b.int
        b.int // Unknown token: only reached through the byte table.
        bytes = IntArray(256) { b.int }
        repeat(b.int) { characters[b.int] = b.int }
        val count = b.int
        results = IntArray(count)
        // Sort by pair with the rank carried along: pair ids need 17 bits each and ranks 18.
        val packed = LongArray(count) { rank ->
            val pair = key(b.int, b.int)
            results[rank] = b.int
            (pair shl RANK_BITS) or rank.toLong()
        }
        Arrays.sort(packed)
        pairs = LongArray(count) { packed[it] ushr RANK_BITS }
        rankOf = IntArray(count) { (packed[it] and ((1L shl RANK_BITS) - 1)).toInt() }
    }

    fun encode(text: String): LongArray {
        val out = ArrayList<Int>()
        out += bos
        for (word in Text.collapse(Text.normalize(text)).split(' ')) {
            if (word.isEmpty()) continue
            out += merge("\u2581$word")
            if (out.size >= maxTokens - 1) break
        }
        return LongArray(minOf(out.size, maxTokens - 1) + 1) { if (it < minOf(out.size, maxTokens - 1)) out[it].toLong() else eos.toLong() }
    }

    private fun merge(word: String): List<Int> {
        val ids = ArrayList<Int>()
        for (cp in word.take(MAX_WORD).codePoints().toArray()) {
            val id = characters[cp]
            if (id != null) ids += id else for (x in String(Character.toChars(cp)).toByteArray()) ids += bytes[x.toInt() and 0xFF]
        }
        while (ids.size > 1) {
            var best = Int.MAX_VALUE
            var at = -1
            for (i in 0 until ids.size - 1) {
                val found = Arrays.binarySearch(pairs, key(ids[i], ids[i + 1]))
                if (found >= 0 && rankOf[found] < best) { best = rankOf[found]; at = i }
            }
            if (at < 0) break
            ids[at] = results[best]
            ids.removeAt(at + 1)
        }
        return ids
    }

    private fun key(a: Int, b: Int) = (a.toLong() shl 20) or b.toLong()

    private companion object {
        const val RANK_BITS = 20
        const val MAX_WORD = 100
    }
}
