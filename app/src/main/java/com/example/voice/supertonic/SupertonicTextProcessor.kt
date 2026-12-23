package com.example.voice.supertonic

import org.json.JSONArray
import java.io.File
import java.text.Normalizer

/**
 * Port Kotlin de UnicodeProcessor y chunkText del ejemplo oficial Java (Helper.java)
 * de https://github.com/supertone-inc/supertonic, adaptado para español (<es>...</es>)
 * preservando caracteres precompuestos como ñ/á/é/í/ó/ú cuando existen en unicode_indexer.json.
 *
 * Incluye división en oraciones con primer fragmento corto para arrancar el audio más rápido.
 */
internal class SupertonicTextProcessor(indexerFile: File) {

    private val indexer: LongArray = loadUnicodeIndexer(indexerFile)

    private fun loadUnicodeIndexer(file: File): LongArray {
        val raw = file.readText(Charsets.UTF_8)
        val arr = JSONArray(raw)
        return LongArray(arr.length()) { idx -> arr.optLong(idx, -1L) }
    }

    fun cleanTextForSpeech(raw: String): String {
        var text = raw
            .replace(Regex("```[\\s\\S]*?```"), " ")
            .replace(Regex("`([^`]*)`"), "$1")
            .replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
            .replace(Regex("\\*([^*]+)\\*"), "$1")
            .replace(Regex("^#{1,6}\\s*", RegexOption.MULTILINE), "")
            .replace(Regex("[✅⚠️❌🎯💡📘📄🔍📝🐟]+"), " ")
            .replace('“', '"')
            .replace('”', '"')
            .replace('‘', '\'')
            .replace('’', '\'')
            .replace('–', '-')
            .replace('—', '-')
            .replace('•', ',')
            .replace('\n', ' ')
            .replace(Regex("[\\uD83C-\\uDBFF\\uDC00-\\uDFFF]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        if (text.isNotEmpty() && !text.last().let { it == '.' || it == '!' || it == '?' || it == ':' || it == ';' }) {
            text = "$text."
        }
        return text
    }

    /**
     * Divide en oraciones: el primer fragmento se acorta (<= FIRST_CHUNK_MAX_CHARS)
     * para iniciar la reproducción antes mientras se sintetiza el resto.
     */
    fun chunkText(
        raw: String,
        firstMaxLen: Int = SupertonicConfig.FIRST_CHUNK_MAX_CHARS,
        maxLen: Int = SupertonicConfig.MAX_CHUNK_CHARS
    ): List<String> {
        val cleaned = cleanTextForSpeech(raw)
        if (cleaned.isEmpty()) return emptyList()
        if (cleaned.length <= firstMaxLen) return listOf(cleaned)

        val sentences = cleaned.split(Regex("(?<=[.!?])\\s+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val chunks = mutableListOf<String>()
        val current = StringBuilder()

        fun activeLimit(): Int = if (chunks.isEmpty()) firstMaxLen else maxLen

        fun flushCurrent() {
            val s = current.toString().trim()
            if (s.isNotEmpty()) chunks.add(s)
            current.setLength(0)
        }

        fun splitOversized(piece: String) {
            val clauses = piece.split(Regex("(?<=[,;:])\\s+"))
            for (clause in clauses) {
                val limit = activeLimit()
                if (clause.length > limit) {
                    val words = clause.split(Regex("\\s+"))
                    for (w in words) {
                        val wl = activeLimit()
                        if (current.isNotEmpty() && current.length + 1 + w.length > wl) {
                            flushCurrent()
                        }
                        if (current.isNotEmpty()) current.append(' ')
                        current.append(w)
                    }
                    flushCurrent()
                } else {
                    if (current.isNotEmpty() && current.length + 1 + clause.length > limit) {
                        flushCurrent()
                    }
                    if (current.isNotEmpty()) current.append(' ')
                    current.append(clause)
                }
            }
            flushCurrent()
        }

        for (sentence in sentences) {
            val limit = activeLimit()
            if (sentence.length > limit) {
                flushCurrent()
                splitOversized(sentence)
            } else if (chunks.isEmpty() && current.isEmpty()) {
                // Empezar con la primera oración sola para reducir al mínimo el tiempo hasta el primer sonido
                chunks.add(sentence)
            } else {
                if (current.isNotEmpty() && current.length + 1 + sentence.length > limit) {
                    flushCurrent()
                }
                if (current.isNotEmpty()) current.append(' ')
                current.append(sentence)
            }
        }
        flushCurrent()
        return chunks.filter { chunk -> chunk.any { it.isLetterOrDigit() } }
    }

    /**
     * Convierte un fragmento en español a (text_ids, text_mask) con etiquetas <es>...</es>.
     * Evita descomponer innecesariamente 'ñ' y tildes españolas si su codepoint está indexado.
     */
    fun encodeChunk(chunk: String, lang: String = SupertonicConfig.DEFAULT_LANG): Pair<LongArray, FloatArray> {
        val wrapped = "<$lang>$chunk</$lang>"
        val ids = ArrayList<Long>(wrapped.length + 8)

        var i = 0
        while (i < wrapped.length) {
            val cp = wrapped.codePointAt(i)
            val charCount = Character.charCount(cp)
            val directId = if (cp in indexer.indices) indexer[cp] else -1L
            if (directId >= 0L) {
                ids.add(directId)
            } else {
                val decomposed = Normalizer.normalize(
                    String(Character.toChars(cp)),
                    Normalizer.Form.NFKD
                )
                var j = 0
                while (j < decomposed.length) {
                    val subCp = decomposed.codePointAt(j)
                    val subId = if (subCp in indexer.indices) indexer[subCp] else -1L
                    if (subId >= 0L) ids.add(subId)
                    j += Character.charCount(subCp)
                }
            }
            i += charCount
        }

        if (ids.isEmpty()) ids.add(0L)
        val idArray = ids.toLongArray()
        val maskArray = FloatArray(idArray.size) { 1.0f }
        return idArray to maskArray
    }
}
