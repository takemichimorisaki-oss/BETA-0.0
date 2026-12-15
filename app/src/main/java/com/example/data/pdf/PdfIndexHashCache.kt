package com.example.data.pdf

import android.content.Context
import com.example.data.ai.BatchAiResult
import com.example.data.ai.GeneratedQuestionDraft
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

class PdfIndexHashCache(context: Context) {

    private val cacheFile = File(context.applicationContext.filesDir, "pdf_index_hash_cache_v1.json")
    private val lock = Any()
    private var loaded = false
    private val batchCache = LinkedHashMap<String, CachedBatchEntry>(64, 0.75f, true)

    private data class CachedBatchEntry(
        val result: BatchAiResult,
        val cachedAt: Long
    )

    fun getCachedBatch(contentHash: String): BatchAiResult? = synchronized(lock) {
        ensureLoaded()
        batchCache[contentHash]?.result
    }

    fun putCachedBatch(contentHash: String, result: BatchAiResult) {
        if (contentHash.isBlank() || result.summary.isBlank()) return
        synchronized(lock) {
            ensureLoaded()
            batchCache[contentHash] = CachedBatchEntry(
                result = result,
                cachedAt = System.currentTimeMillis()
            )
            while (batchCache.size > MAX_CACHE_ENTRIES) {
                val eldestKey = batchCache.entries.firstOrNull()?.key ?: break
                batchCache.remove(eldestKey)
            }
            persistLocked()
        }
    }

    fun cacheSize(): Int = synchronized(lock) {
        ensureLoaded()
        batchCache.size
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        if (!cacheFile.exists()) return
        runCatching {
            val root = JSONObject(cacheFile.readText(Charsets.UTF_8))
            val entriesObj = root.optJSONObject("batches") ?: return
            val keys = entriesObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val item = entriesObj.optJSONObject(key) ?: continue
                val chapterTitle = item.optString("chapterTitle")
                val summary = item.optString("summary")
                val cachedAt = item.optLong("cachedAt", 0L)
                val qArr = item.optJSONArray("questions") ?: JSONArray()
                val questions = buildList {
                    for (i in 0 until qArr.length()) {
                        val q = qArr.optJSONObject(i) ?: continue
                        val optsArr = q.optJSONArray("options") ?: JSONArray()
                        val opts = (0 until optsArr.length()).map { idx -> optsArr.optString(idx) }
                        val qText = q.optString("questionText")
                        val correct = q.optString("correctAnswer")
                        if (qText.isNotBlank() && correct.isNotBlank()) {
                            add(
                                GeneratedQuestionDraft(
                                    questionText = qText,
                                    questionType = q.optString("questionType", "OPEN"),
                                    options = opts,
                                    correctAnswer = correct,
                                    keyConcept = q.optString("keyConcept", chapterTitle),
                                    sourceHint = q.optString("sourceHint", "")
                                )
                            )
                        }
                    }
                }
                if (chapterTitle.isNotBlank() && summary.isNotBlank()) {
                    batchCache[key] = CachedBatchEntry(
                        result = BatchAiResult(
                            chapterTitle = chapterTitle,
                            summary = summary,
                            generatedQuestions = questions
                        ),
                        cachedAt = cachedAt
                    )
                }
            }
        }
    }

    private fun persistLocked() {
        runCatching {
            val batchesJson = JSONObject()
            for ((key, entry) in batchCache) {
                val qArr = JSONArray()
                entry.result.generatedQuestions.forEach { q ->
                    qArr.put(
                        JSONObject().apply {
                            put("questionText", q.questionText)
                            put("questionType", q.questionType)
                            put("options", JSONArray(q.options))
                            put("correctAnswer", q.correctAnswer)
                            put("keyConcept", q.keyConcept)
                            put("sourceHint", q.sourceHint)
                        }
                    )
                }
                batchesJson.put(
                    key,
                    JSONObject().apply {
                        put("chapterTitle", entry.result.chapterTitle)
                        put("summary", entry.result.summary)
                        put("cachedAt", entry.cachedAt)
                        put("questions", qArr)
                    }
                )
            }
            val root = JSONObject().apply {
                put("version", 1)
                put("batches", batchesJson)
            }
            val tmpFile = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
            tmpFile.writeText(root.toString(), Charsets.UTF_8)
            if (cacheFile.exists()) cacheFile.delete()
            tmpFile.renameTo(cacheFile)
        }
    }

    companion object {
        private const val MAX_CACHE_ENTRIES = 600

        fun computeFileSha256(file: File): String {
            if (!file.exists()) return ""
            return runCatching {
                val digest = MessageDigest.getInstance("SHA-256")
                file.inputStream().use { input ->
                    val buffer = ByteArray(16 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        digest.update(buffer, 0, read)
                    }
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            }.getOrDefault("")
        }

        fun computeBatchContentHash(
            fileSha256: String,
            extractedText: String,
            startPage: Int,
            endPage: Int,
            isSparseBatch: Boolean
        ): String {
            val normalizedText = extractedText.replace(Regex("\\s+"), " ").trim()
            val payload = if (isSparseBatch || normalizedText.length < 40) {
                "sparse|$fileSha256|$startPage-$endPage|$normalizedText"
            } else {
                "text|$normalizedText"
            }
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(payload.toByteArray(Charsets.UTF_8))
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
