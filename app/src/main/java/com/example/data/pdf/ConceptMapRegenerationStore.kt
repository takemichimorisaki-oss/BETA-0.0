package com.example.data.pdf

import android.content.Context
import com.example.data.ai.ConceptDraft
import com.example.data.local.ConceptImportance
import com.example.data.local.ConceptType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class ConceptMapPdfDiagnostics(
    val pdfId: Long,
    val filteredNoiseCount: Int = 0,
    val discardedSamples: List<String> = emptyList(),
    val repairedSectionsCount: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
)

data class StagedConceptSection(
    val sectionIndex: Int,
    val startPage: Int,
    val endPage: Int,
    val status: String,
    val lastErrorMessage: String = "",
    val wasRepaired: Boolean = false,
    val filteredNoiseCount: Int = 0,
    val discardedSamples: List<String> = emptyList(),
    val drafts: List<ConceptDraft> = emptyList()
)

data class StagedConceptRegenPlan(
    val pdfId: Long,
    val fileSha256: String,
    val startedAt: Long,
    val updatedAt: Long,
    val sections: List<StagedConceptSection>
) {
    fun toStatus(): ConceptMapRegenStagingStatus {
        val indexed = sections.count { it.status == ConceptMapGenerator.SECTION_STATUS_INDEXED }
        val noText = sections.count { it.status == ConceptMapGenerator.SECTION_STATUS_NO_TEXT }
        val failed = sections.count { it.status == ConceptMapGenerator.SECTION_STATUS_FAILED }
        val pending = sections.count { it.status == ConceptMapGenerator.SECTION_STATUS_PENDING }
        val stagedCount = sections.sumOf { it.drafts.size }
        val filteredCount = sections.sumOf { it.filteredNoiseCount }
        return ConceptMapRegenStagingStatus(
            pdfId = pdfId,
            totalSections = sections.size,
            indexedSections = indexed,
            noTextSections = noText,
            failedSections = failed,
            pendingSections = pending,
            stagedConceptsCount = stagedCount,
            filteredNoiseCount = filteredCount,
            updatedAt = updatedAt
        )
    }
}

data class ConceptMapRegenStagingStatus(
    val pdfId: Long,
    val totalSections: Int,
    val indexedSections: Int,
    val noTextSections: Int,
    val failedSections: Int,
    val pendingSections: Int,
    val stagedConceptsCount: Int,
    val filteredNoiseCount: Int,
    val updatedAt: Long
) {
    val doneSections: Int
        get() = indexedSections + noTextSections

    val isReadyToCommit: Boolean
        get() = totalSections > 0 && pendingSections == 0 && failedSections == 0

    val hasPartialWithFailures: Boolean
        get() = totalSections > 0 && pendingSections == 0 && failedSections > 0
}

class ConceptMapDiagnosticsStore(context: Context) {

    private val file = File(context.applicationContext.filesDir, "concept_map_diagnostics_v1.json")
    private val lock = Any()
    private val entries = LinkedHashMap<Long, ConceptMapPdfDiagnostics>()

    private val _diagnosticsByPdf = MutableStateFlow<Map<Long, ConceptMapPdfDiagnostics>>(emptyMap())
    val diagnosticsByPdf: StateFlow<Map<Long, ConceptMapPdfDiagnostics>> = _diagnosticsByPdf.asStateFlow()

    init {
        loadFromDisk()
    }

    fun setDiagnostics(
        pdfId: Long,
        filteredNoiseCount: Int,
        discardedSamples: List<String>,
        repairedSectionsCount: Int
    ) {
        synchronized(lock) {
            val existing = entries[pdfId]
            val mergedSamples = discardedSamples.distinct().take(25).ifEmpty {
                existing?.discardedSamples.orEmpty()
            }
            val entry = ConceptMapPdfDiagnostics(
                pdfId = pdfId,
                filteredNoiseCount = filteredNoiseCount.coerceAtLeast(0),
                discardedSamples = mergedSamples,
                repairedSectionsCount = repairedSectionsCount.coerceAtLeast(0),
                updatedAt = System.currentTimeMillis()
            )
            entries[pdfId] = entry
            _diagnosticsByPdf.value = entries.toMap()
            persistLocked()
        }
    }

    fun appendDiscardedNoise(
        pdfId: Long,
        newSamples: List<String>,
        addedCount: Int
    ) {
        if (addedCount <= 0 && newSamples.isEmpty()) return
        synchronized(lock) {
            val prev = entries[pdfId]
            val combinedSamples = ((prev?.discardedSamples.orEmpty()) + newSamples).distinct().take(25)
            val entry = ConceptMapPdfDiagnostics(
                pdfId = pdfId,
                filteredNoiseCount = (prev?.filteredNoiseCount ?: 0) + addedCount,
                discardedSamples = combinedSamples,
                repairedSectionsCount = prev?.repairedSectionsCount ?: 0,
                updatedAt = System.currentTimeMillis()
            )
            entries[pdfId] = entry
            _diagnosticsByPdf.value = entries.toMap()
            persistLocked()
        }
    }

    fun clearForPdf(pdfId: Long) {
        synchronized(lock) {
            if (entries.remove(pdfId) != null) {
                _diagnosticsByPdf.value = entries.toMap()
                persistLocked()
            }
        }
    }

    private fun loadFromDisk() {
        synchronized(lock) {
            if (!file.exists()) return
            runCatching {
                val root = JSONObject(file.readText(Charsets.UTF_8))
                val mapObj = root.optJSONObject("pdfs") ?: return
                val keys = mapObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val pdfId = k.toLongOrNull() ?: continue
                    val obj = mapObj.optJSONObject(k) ?: continue
                    val samplesArr = obj.optJSONArray("discardedSamples") ?: JSONArray()
                    val samples = (0 until samplesArr.length()).mapNotNull { idx ->
                        samplesArr.optString(idx).trim().takeIf(String::isNotEmpty)
                    }
                    entries[pdfId] = ConceptMapPdfDiagnostics(
                        pdfId = pdfId,
                        filteredNoiseCount = obj.optInt("filteredNoiseCount", 0).coerceAtLeast(0),
                        discardedSamples = samples,
                        repairedSectionsCount = obj.optInt("repairedSectionsCount", 0).coerceAtLeast(0),
                        updatedAt = obj.optLong("updatedAt", 0L)
                    )
                }
                _diagnosticsByPdf.value = entries.toMap()
            }
        }
    }

    private fun persistLocked() {
        runCatching {
            val pdfsJson = JSONObject()
            for ((pdfId, diag) in entries) {
                pdfsJson.put(
                    pdfId.toString(),
                    JSONObject().apply {
                        put("filteredNoiseCount", diag.filteredNoiseCount)
                        put("discardedSamples", JSONArray(diag.discardedSamples))
                        put("repairedSectionsCount", diag.repairedSectionsCount)
                        put("updatedAt", diag.updatedAt)
                    }
                )
            }
            val root = JSONObject().apply {
                put("version", 1)
                put("pdfs", pdfsJson)
            }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (file.exists()) file.delete()
            tmp.renameTo(file)
        }
    }
}

class ConceptMapRegenerationStore(context: Context) {

    private val stagingDir = File(context.applicationContext.filesDir, "concept_map_regen_staging").apply {
        if (!exists()) mkdirs()
    }
    private val lock = Any()
    private val plans = LinkedHashMap<Long, StagedConceptRegenPlan>()

    private val _stagingStatuses = MutableStateFlow<Map<Long, ConceptMapRegenStagingStatus>>(emptyMap())
    val stagingStatuses: StateFlow<Map<Long, ConceptMapRegenStagingStatus>> = _stagingStatuses.asStateFlow()

    init {
        loadAllFromDisk()
    }

    fun getPlan(pdfId: Long): StagedConceptRegenPlan? = synchronized(lock) {
        plans[pdfId]
    }

    fun savePlan(plan: StagedConceptRegenPlan) {
        synchronized(lock) {
            plans[plan.pdfId] = plan
            persistPlanLocked(plan)
            publishStatusesLocked()
        }
    }

    fun clearPlan(pdfId: Long) {
        synchronized(lock) {
            plans.remove(pdfId)
            val f = fileForPdf(pdfId)
            if (f.exists()) f.delete()
            publishStatusesLocked()
        }
    }

    private fun fileForPdf(pdfId: Long): File = File(stagingDir, "pdf_${pdfId}.json")

    private fun publishStatusesLocked() {
        _stagingStatuses.value = plans.mapValues { (_, plan) -> plan.toStatus() }
    }

    private fun loadAllFromDisk() {
        synchronized(lock) {
            val files = stagingDir.listFiles { _, name -> name.startsWith("pdf_") && name.endsWith(".json") }.orEmpty()
            files.forEach { f ->
                runCatching {
                    val root = JSONObject(f.readText(Charsets.UTF_8))
                    val pdfId = root.optLong("pdfId", -1L)
                    if (pdfId <= 0L) return@runCatching
                    val secArr = root.optJSONArray("sections") ?: return@runCatching
                    val sections = buildList {
                        for (i in 0 until secArr.length()) {
                            val sObj = secArr.optJSONObject(i) ?: continue
                            val draftsArr = sObj.optJSONArray("drafts") ?: JSONArray()
                            val drafts = buildList {
                                for (j in 0 until draftsArr.length()) {
                                    val dObj = draftsArr.optJSONObject(j) ?: continue
                                    val cName = dObj.optString("conceptName").trim()
                                    if (cName.isBlank()) continue
                                    val pagesArr = dObj.optJSONArray("pages") ?: JSONArray()
                                    val pages = (0 until pagesArr.length())
                                        .mapNotNull { idx -> pagesArr.optInt(idx, -1).takeIf { it > 0 } }
                                        .ifEmpty { listOf(sObj.optInt("startPage", 1).coerceAtLeast(1)) }
                                    val relArr = dObj.optJSONArray("related") ?: JSONArray()
                                    val related = (0 until relArr.length())
                                        .mapNotNull { idx -> relArr.optString(idx).trim().takeIf(String::isNotEmpty) }
                                    add(
                                        ConceptDraft(
                                            conceptKey = dObj.optString("conceptKey"),
                                            conceptName = cName,
                                            conceptType = dObj.optString("conceptType", ConceptType.DEFINICION.id),
                                            pages = pages,
                                            sourceExcerpt = dObj.optString("sourceExcerpt", cName),
                                            importance = dObj.optString("importance", ConceptImportance.MEDIA.id),
                                            relatedConcepts = related
                                        )
                                    )
                                }
                            }
                            val discardedArr = sObj.optJSONArray("discardedSamples") ?: JSONArray()
                            val discarded = (0 until discardedArr.length()).mapNotNull { idx ->
                                discardedArr.optString(idx).trim().takeIf(String::isNotEmpty)
                            }
                            add(
                                StagedConceptSection(
                                    sectionIndex = sObj.optInt("sectionIndex", i),
                                    startPage = sObj.optInt("startPage", 1),
                                    endPage = sObj.optInt("endPage", 1),
                                    status = sObj.optString("status", ConceptMapGenerator.SECTION_STATUS_PENDING),
                                    lastErrorMessage = sObj.optString("lastErrorMessage", ""),
                                    wasRepaired = sObj.optBoolean("wasRepaired", false),
                                    filteredNoiseCount = sObj.optInt("filteredNoiseCount", 0),
                                    discardedSamples = discarded,
                                    drafts = drafts
                                )
                            )
                        }
                    }
                    if (sections.isNotEmpty()) {
                        plans[pdfId] = StagedConceptRegenPlan(
                            pdfId = pdfId,
                            fileSha256 = root.optString("fileSha256", ""),
                            startedAt = root.optLong("startedAt", 0L),
                            updatedAt = root.optLong("updatedAt", 0L),
                            sections = sections
                        )
                    }
                }
            }
            publishStatusesLocked()
        }
    }

    private fun persistPlanLocked(plan: StagedConceptRegenPlan) {
        runCatching {
            val secArr = JSONArray()
            plan.sections.forEach { sec ->
                val draftsArr = JSONArray()
                sec.drafts.forEach { d ->
                    draftsArr.put(
                        JSONObject().apply {
                            put("conceptKey", d.conceptKey)
                            put("conceptName", d.conceptName)
                            put("conceptType", d.conceptType)
                            put("pages", JSONArray(d.pages))
                            put("sourceExcerpt", d.sourceExcerpt)
                            put("importance", d.importance)
                            put("related", JSONArray(d.relatedConcepts))
                        }
                    )
                }
                secArr.put(
                    JSONObject().apply {
                        put("sectionIndex", sec.sectionIndex)
                        put("startPage", sec.startPage)
                        put("endPage", sec.endPage)
                        put("status", sec.status)
                        put("lastErrorMessage", sec.lastErrorMessage)
                        put("wasRepaired", sec.wasRepaired)
                        put("filteredNoiseCount", sec.filteredNoiseCount)
                        put("discardedSamples", JSONArray(sec.discardedSamples))
                        put("drafts", draftsArr)
                    }
                )
            }
            val root = JSONObject().apply {
                put("version", 1)
                put("pdfId", plan.pdfId)
                put("fileSha256", plan.fileSha256)
                put("startedAt", plan.startedAt)
                put("updatedAt", plan.updatedAt)
                put("sections", secArr)
            }
            val target = fileForPdf(plan.pdfId)
            val tmp = File(stagingDir, "${target.name}.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (target.exists()) target.delete()
            tmp.renameTo(target)
        }
    }
}
