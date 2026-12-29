package com.mynewsagent.core

import java.security.MessageDigest
import java.text.Normalizer

object Text {
    private val space = Regex("[\\s\\u00A0]+")

    /** Bangla letters such as য় can be typed two ways. NFC gives both the same form, so words compare equal. */
    fun clean(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFC).replace(space, " ").trim()

    fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    /** Hash of the words alone, so spacing, case and punctuation edits do not count as a change. */
    fun contentHash(text: String): String =
        sha256(clean(text).lowercase().filter { it.isLetterOrDigit() || Character.getType(it) == Character.NON_SPACING_MARK.toInt() || Character.getType(it) == Character.COMBINING_SPACING_MARK.toInt() })
}
