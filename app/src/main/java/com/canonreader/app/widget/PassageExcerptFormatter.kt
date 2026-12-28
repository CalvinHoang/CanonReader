package com.canonreader.app.widget

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/**
 * Formats opening excerpts for the home-screen widget directly from a post's HTML
 * (falling back to the feed excerpt) without requiring an offline corpus rebuild.
 *
 * Cuts at sentence boundaries whenever possible and keeps the compact excerpt a
 * prefix of the expanded excerpt so resizing reveals more of the same passage.
 */
object PassageExcerptFormatter {

    data class Excerpts(
        val compact: String,
        val expanded: String,
    )

    const val COMPACT_MAX_WORDS = 45
    const val EXPANDED_MAX_WORDS = 130

    private val WHITESPACE = Regex("\\s+")
    private val SENTENCE_END = Regex("[.!?][\"'”’)\\]]*(?=\\s|$)")

    fun format(html: String, fallbackExcerpt: String): Excerpts {
        val plain = extractPlainText(html).ifBlank { normalizeWhitespace(fallbackExcerpt) }
        if (plain.isBlank()) return Excerpts("", "")
        val expanded = trimToBudget(plain, EXPANDED_MAX_WORDS)
        val compact = trimToBudget(expanded.removeSuffix("…"), COMPACT_MAX_WORDS)
        return Excerpts(compact = compact, expanded = expanded)
    }

    internal fun extractPlainText(html: String): String {
        if (html.isBlank()) return ""
        val doc = Jsoup.parseBodyFragment(html)
        // Drop footnote markers and endnote blocks so openings stay clean.
        doc.select("sup, aside, footer, .footnote, .endnotes, [epub|type=endnotes], [epub|type=noteref]").remove()
        val blocks = doc.body().children()
        if (blocks.isEmpty()) return normalizeWhitespace(doc.body().text())
        val parts = mutableListOf<String>()
        for (el in blocks) {
            val text = blockText(el)
            if (text.isNotEmpty()) parts += text
            if (wordCount(parts.joinToString(" ")) >= EXPANDED_MAX_WORDS + 40) break
        }
        return parts.joinToString("\n\n")
    }

    private fun blockText(el: Element): String {
        if (el.tagName().equals("hr", ignoreCase = true)) return ""
        return normalizeWhitespace(el.text())
    }

    internal fun trimToBudget(text: String, maxWords: Int): String {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return ""
        if (wordCount(cleaned) <= maxWords) return cleaned

        // Collect the prefix covering up to maxWords words, then cut back to the
        // last sentence boundary inside that prefix.
        val prefix = takeFirstWords(cleaned, maxWords)
        val lastSentenceEnd = SENTENCE_END.findAll(prefix).lastOrNull()
        if (lastSentenceEnd != null) {
            val candidate = prefix.substring(0, lastSentenceEnd.range.last + 1).trimEnd()
            if (wordCount(candidate) >= 6) return candidate
        }

        // First sentence itself exceeds the budget: fall back to a word-boundary ellipsis.
        return prefix.trimEnd(',', ';', ':', '—', '-', ' ') + "…"
    }

    private fun takeFirstWords(text: String, maxWords: Int): String {
        var count = 0
        var inWord = false
        for (i in text.indices) {
            val ws = text[i].isWhitespace()
            if (!ws && !inWord) {
                if (count == maxWords) return text.substring(0, i).trimEnd()
                count++
                inWord = true
            } else if (ws) {
                inWord = false
            }
        }
        return text
    }

    private fun normalizeWhitespace(text: String): String =
        text.trim().replace(WHITESPACE, " ")

    private fun wordCount(text: String): Int {
        var count = 0
        var inWord = false
        for (ch in text) {
            if (ch.isWhitespace()) {
                inWord = false
            } else if (!inWord) {
                count++
                inWord = true
            }
        }
        return count
    }
}
