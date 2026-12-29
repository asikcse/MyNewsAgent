package com.mynewsagent.ml

import java.security.MessageDigest
import java.text.Normalizer

/** Text helpers. Word characters include combining marks, so phrases work in Bangla as well as English. */
internal object Text {
    private const val WORD = "[\\p{L}\\p{M}\\p{N}]"
    private val words = Regex("$WORD+(?:['’]$WORD+)*")
    private val numbers = Regex("\\p{Nd}+(?:[.,:]\\p{Nd}+)*")
    private val urls = Regex("(?i)\\b(?:https?://|www\\.)\\S+|\\b[a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.(?:com|org|net|io|co|info|bd|in|uk|news|app|dev)(?:/\\S*)?\\b")
    private val abbreviations = setOf(
        "mr", "mrs", "ms", "dr", "prof", "st", "gen", "col", "lt", "sgt", "rev", "sen", "rep", "gov", "md", "no",
        "vs", "jr", "sr", "inc", "ltd", "co", "corp", "jan", "feb", "mar", "apr", "jun", "jul", "aug", "sep", "sept",
        "oct", "nov", "dec", "approx", "e.g", "i.e",
        "মো", "মোসা", "ড", "ডা", "অব", "লে",
    )

    fun collapse(s: String) = s.replace(Regex("\\s+"), " ").trim()

    fun words(s: String): List<String> = words.findAll(s).map { it.value }.toList()

    /** Numbers with thousands separators and trailing zeros normalised, so "1,000" equals "1000". */
    fun numbers(s: String): Set<String> = numbers.findAll(s).map { asciiDigits(it.value).replace(",", "") }.toSet()

    /** So that ৫০ and 50 are the same number. */
    private fun asciiDigits(s: String) = buildString { for (c in s) append(if (c.isDigit()) '0' + Character.digit(c, 10) else c) }

    /**
     * One spelling for each Bangla letter. Unicode NFC writes ড়, ঢ় and য় as two characters while many sites use one;
     * the single form is also what the matching model does best with.
     */
    fun normalize(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFC)
        .replace("\u09A1\u09BC", "\u09DC").replace("\u09A2\u09BC", "\u09DD").replace("\u09AF\u09BC", "\u09DF")

    fun isBangla(s: String) = share(s, Character.UnicodeScript.BENGALI) >= 0.5

    fun hasUrl(s: String) = urls.containsMatchIn(s)

    // Endings that leave the word's meaning alone: case, number, definiteness and emphasis.
    private const val BANGLA_ENDINGS = "(?:গুলোর|গুলোতে|গুলোকে|গুলো|গুলির|গুলি|টির|টিকে|টিতে|টি|টার|টাকে|টা|দেরকে|দের|েদের|েরা|\u09DFের|ের|\u09DFে|রা|কে|তে|র|\u09DF)(?:ই|ও)?|ই|ও"

    /**
     * True when [phrase] occurs in [text] as whole words, ignoring case and spacing. A Bangla phrase also matches with
     * a common ending attached (বিকাশ in বিকাশের). Words under three characters must match exactly: কর (tax) is not করে (does).
     */
    fun containsPhrase(text: String, phrase: String): Boolean {
        val p = collapse(normalize(phrase))
        if (p.isEmpty()) return false
        val last = p.substringAfterLast(' ')
        val endings = when {
            !isBangla(last) || last.length < 3 -> ""
            last.length == 3 -> "(?:$BANGLA_ENDINGS)?"
            else -> "(?:$BANGLA_ENDINGS|ে)?"
        }
        val body = p.split(' ').joinToString("\\s+") { Regex.escape(it) }
        return Regex("(?<!$WORD)$body$endings(?!$WORD)", setOf(RegexOption.IGNORE_CASE)).containsMatchIn(normalize(text))
    }

    /** Splits into sentences without breaking at initials, common abbreviations or decimals. */
    fun sentences(text: String): List<String> {
        val out = ArrayList<String>()
        for (paragraph in text.split(Regex("\\n+"))) {
            val p = collapse(paragraph)
            var start = 0
            var i = 0
            while (i < p.length) {
                if (p[i] in ".!?।") {
                    var end = i + 1
                    while (end < p.length && p[end] in ".!?।\"'”’)") end++
                    val atBreak = end == p.length || p[end] == ' ' || p[i] == '।'
                    val lastWord = p.substring(start, i).substringAfterLast(' ').trimStart('(', '"', '“').lowercase()
                    val abbreviated = p[i] == '.' && end == i + 1 && end < p.length &&
                        (lastWord in abbreviations || (lastWord.length == 1 && lastWord[0].isLetter()) ||
                            Regex("(?:[a-z]\\.)+[a-z]").matches(lastWord))
                    val nextLower = end + 1 < p.length && p[end + 1].isLowerCase()
                    if (atBreak && !abbreviated && !nextLower) {
                        out += p.substring(start, end).trim()
                        start = end
                    }
                    i = end
                } else i++
            }
            if (start < p.length) out += p.substring(start).trim()
        }
        return out.filter { words(it).isNotEmpty() }
    }

    /** Share of letters written in [script]; 0 when there are no letters. */
    fun share(s: String, script: Character.UnicodeScript): Double {
        val letters = s.filter { it.isLetter() }
        return if (letters.isEmpty()) 0.0 else letters.count { Character.UnicodeScript.of(it.code) == script }.toDouble() / letters.length
    }

    fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
