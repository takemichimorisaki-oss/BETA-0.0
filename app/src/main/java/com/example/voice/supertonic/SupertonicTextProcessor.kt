package com.example.voice.supertonic

import org.json.JSONArray
import java.io.File
import java.text.Normalizer

/**
 * Port Kotlin de UnicodeProcessor y chunkText del ejemplo oficial Java (Helper.java)
 * de https://github.com/supertone-inc/supertonic, adaptado para español (<es>...</es>)
 * preservando caracteres precompuestos como ñ/á/é/í/ó/ú cuando existen en unicode_indexer.json.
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
            .replace(Regex("[\\uD83C-\\uDBFF\\uDC00-\\uDFFF]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        if (text.isNotEmpty() && !text.last().let { it == '.' || it == '!' || it == '?' || it == ':' || it == ';' }) {
            text = "$text."
        }
        return text
    }

    fun chunkText(raw: String, maxLen: Int = SupertonicConfig.MAX_CHUNK_CHARS): List<String> {
        val cleaned = cleanTextForSpeech(raw)
        if (cleaned.isEmpty()) return emptyList()
        if (cleaned.length <= maxLen) return listOf(cleaned)

        val sentences = cleaned.split(Regex("(?<=[.!?])\\s+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val chunks = mutableListOf<String>()
        val current = StringBuilder()

        fun flushCurrent() {
            val s = current.toString().trim()
            if (s.isNotEmpty()) chunks.add(s)
            current.setLength(0)
        }

        for (sentence in sentences) {
            if (sentence.length > maxLen) {
                flushCurrent()
                val clauses = sentence.split(Regex("(?<=[,;:])\\s+"))
                for (clause in clauses) {
                    if (clause.length > maxLen) {
                        val words = clause.split(Regex("\\s+"))
                        for (w in words) {
                            if (current.isNotEmpty() && current.length + 1 + w.length > maxLen) {
                                flushCurrent()
                            }
                            if (current.isNotEmpty()) current.append(' ')
                            current.append(w)
                        }
                    } else {
                        if (current.isNotEmpty() && current.length + 1 + clause.length > maxLen) {
                            flushCurrent()
                        }
                        if (current.isNotEmpty()) current.append(' ')
                        current.append(clause)
                    }
                }
                flushCurrent()
            } else {
                if (current.isNotEmpty() && current.length + 1 + sentence.length > maxLen) {
                    flushCurrent()
                }
                if (current.isNotEmpty()) current.append(' ')
                current.append(sentence)
            }
        }
        flushCurrent()
        return chunks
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
