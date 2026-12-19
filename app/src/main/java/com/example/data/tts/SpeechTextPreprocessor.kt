package com.example.data.tts

data class SpeechSegment(
    val text: String,
    val pauseAfterMs: Long
)

object SpeechTextPreprocessor {

    private val CODE_FENCE_REGEX = Regex("```[\\s\\S]*?```")
    private val INLINE_CODE_REGEX = Regex("`([^`]+)`")
    private val MD_LINK_REGEX = Regex("\\[([^\\]]+)]\\([^)]+\\)")
    private val MD_IMAGE_REGEX = Regex("!\\[([^\\]]*)]\\([^)]+\\)")
    private val URL_REGEX = Regex("https?://\\S+|www\\.\\S+", RegexOption.IGNORE_CASE)
    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val HEADING_PREFIX_REGEX = Regex("(?m)^\\s{0,3}#{1,6}\\s*")
    private val BLOCKQUOTE_PREFIX_REGEX = Regex("(?m)^\\s*>+\\s*")
    private val BULLET_PREFIX_REGEX = Regex("(?m)^\\s*[-*+•▪▸►◦‣→]+\\s+")
    private val TABLE_RULE_REGEX = Regex("(?m)^\\s*\\|?[\\s:-]+\\|[\\s|:-]*$")
    private val SYMBOLS_TO_SPACE_REGEX = Regex("[*_~^`|\\\\<>\\[\\]{}]+")
    private val DECORATIVE_UNICODE_REGEX = Regex(
        "[\\p{So}\\p{Sk}\\u200D\\uFE0F\\u200B]"
    )
    private val MULTI_PUNCT_REGEX = Regex("([!?.,;:]){2,}")
    private val SPACE_BEFORE_PUNCT_REGEX = Regex("\\s+([,.;:!?])")
    private val MULTI_SPACE_REGEX = Regex("[ \\t]{2,}")
    private val MULTI_NEWLINE_REGEX = Regex("\\n{2,}")
    private val SENTENCE_SPLIT_REGEX = Regex("(?<=[.!?…])\\s+")

    /**
     * Strips markdown, symbols, links, code fences, emojis and normalizes punctuation
     * so both sherpa-onnx Piper voices and Android TTS read Spanish naturally.
     */
    fun cleanForSpeech(rawText: String): String {
        if (rawText.isBlank()) return ""
        return rawText
            .replace("\r\n", "\n")
            .replace(CODE_FENCE_REGEX, ". ")
            .replace(MD_IMAGE_REGEX, "$1")
            .replace(MD_LINK_REGEX, "$1")
            .replace(INLINE_CODE_REGEX, "$1")
            .replace(URL_REGEX, "")
            .replace(HTML_TAG_REGEX, " ")
            .replace(TABLE_RULE_REGEX, "\n")
            .replace(HEADING_PREFIX_REGEX, "")
            .replace(BLOCKQUOTE_PREFIX_REGEX, "")
            .replace(BULLET_PREFIX_REGEX, "")
            .replace("(a)", "Primero, ")
            .replace("(b)", "Segundo, ")
            .replace("(c)", "Tercero, ")
            .replace("•", ". ")
            .replace("→", ", entonces ")
            .replace("⇒", ", entonces ")
            .replace("≠", " distinto de ")
            .replace("≥", " mayor o igual que ")
            .replace("≤", " menor o igual que ")
            .replace(":", ", ")
            .replace(";", ". ")
            .replace(SYMBOLS_TO_SPACE_REGEX, " ")
            .replace(DECORATIVE_UNICODE_REGEX, " ")
            .replace(MULTI_PUNCT_REGEX, "$1")
            .replace(SPACE_BEFORE_PUNCT_REGEX, "$1")
            .replace(MULTI_NEWLINE_REGEX, "\n")
            .replace(MULTI_SPACE_REGEX, " ")
            .lines()
            .joinToString("\n") { it.trim() }
            .trim()
    }

    /**
     * Cleans text and splits it into sentence-level segments with natural pause durations.
     * Very long sentences without periods are further split at commas or spaces so neural
     * synthesis starts fast and sounds natural.
     */
    fun prepareSegments(
        rawText: String,
        sentencePauseMs: Long = 180L,
        paragraphPauseMs: Long = 320L,
        maxChunkChars: Int = 220
    ): List<SpeechSegment> {
        val cleaned = cleanForSpeech(rawText)
        if (cleaned.isBlank()) return emptyList()

        val paragraphs = cleaned.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        val result = mutableListOf<SpeechSegment>()

        paragraphs.forEachIndexed { pIdx, paragraph ->
            val rawSentences = paragraph.split(SENTENCE_SPLIT_REGEX)
                .map { it.trim() }
                .filter { it.isNotEmpty() && it.any { ch -> ch.isLetterOrDigit() } }

            val expanded = rawSentences.flatMap { splitLongSentence(it, maxChunkChars) }
            expanded.forEachIndexed { sIdx, sentence ->
                val isLastOfParagraph = sIdx == expanded.lastIndex
                val isLastOverall = pIdx == paragraphs.lastIndex && isLastOfParagraph
                val pause = when {
                    isLastOverall -> 0L
                    isLastOfParagraph -> paragraphPauseMs
                    else -> sentencePauseMs
                }
                result.add(SpeechSegment(text = sentence, pauseAfterMs = pause))
            }
        }

        return result
    }

    private fun splitLongSentence(sentence: String, maxChars: Int): List<String> {
        if (sentence.length <= maxChars) return listOf(sentence)
        val chunks = mutableListOf<String>()
        var remaining = sentence.trim()
        while (remaining.length > maxChars) {
            val window = remaining.substring(0, maxChars)
            val breakAt = maxOf(
                window.lastIndexOf(','),
                window.lastIndexOf('—'),
                window.lastIndexOf('-')
            ).takeIf { it >= maxChars / 3 }
                ?: window.lastIndexOf(' ').takeIf { it >= maxChars / 3 }
                ?: maxChars
            val part = remaining.substring(0, breakAt + 1).trim().trimEnd(',')
            if (part.isNotEmpty()) chunks.add(part)
            remaining = remaining.substring(breakAt + 1).trim()
        }
        if (remaining.isNotEmpty()) chunks.add(remaining)
        return chunks
    }
}
