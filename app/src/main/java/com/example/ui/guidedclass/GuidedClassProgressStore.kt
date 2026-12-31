package com.example.ui.guidedclass

import android.content.Context
import com.example.model.AiPersonality
import org.json.JSONArray
import org.json.JSONObject

class GuidedClassProgressStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("sensei_guided_class_store", Context.MODE_PRIVATE)

    fun saveProgress(
        pdfId: Long,
        topicId: Long,
        stepIndex: Int,
        totalSteps: Int,
        completed: Boolean,
        coveredConceptsCount: Int = 0,
        totalConceptsCount: Int = 0,
        activeTutorId: String = AiPersonality.STRICT_DRILL.id
    ) {
        val obj = JSONObject().apply {
            put("pdfId", pdfId)
            put("topicId", topicId)
            put("lastStepIndex", stepIndex.coerceAtLeast(0))
            put("totalSteps", totalSteps.coerceAtLeast(1))
            put("completed", completed)
            put("coveredConceptsCount", coveredConceptsCount.coerceAtLeast(0))
            put("totalConceptsCount", totalConceptsCount.coerceAtLeast(0))
            put("activeTutorId", activeTutorId)
            put("updatedAt", System.currentTimeMillis())
        }
        prefs.edit()
            .putString(progressKey(pdfId), obj.toString())
            .putLong(lastPdfForTopicKey(topicId), pdfId)
            .apply()
    }

    fun getProgress(pdfId: Long): GuidedClassSavedProgress? {
        val raw = prefs.getString(progressKey(pdfId), null) ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            GuidedClassSavedProgress(
                pdfId = obj.optLong("pdfId", pdfId),
                topicId = obj.optLong("topicId", 0L),
                lastStepIndex = obj.optInt("lastStepIndex", 0).coerceAtLeast(0),
                totalSteps = obj.optInt("totalSteps", 1).coerceAtLeast(1),
                completed = obj.optBoolean("completed", false),
                updatedAt = obj.optLong("updatedAt", 0L),
                coveredConceptsCount = obj.optInt("coveredConceptsCount", 0).coerceAtLeast(0),
                totalConceptsCount = obj.optInt("totalConceptsCount", 0).coerceAtLeast(0),
                activeTutorId = obj.optString("activeTutorId", AiPersonality.STRICT_DRILL.id)
            )
        }.getOrNull()
    }

    fun getLastPdfForTopic(topicId: Long): Long? {
        val id = prefs.getLong(lastPdfForTopicKey(topicId), -1L)
        return id.takeIf { it > 0L }
    }

    fun saveCachedPlan(
        plan: GuidedClassPlan,
        contentFingerprint: String
    ) {
        val root = JSONObject().apply {
            put("fingerprint", contentFingerprint)
            put("topicId", plan.topicId)
            put("topicName", plan.topicName)
            put("pdfId", plan.pdfId)
            put("pdfTitle", plan.pdfTitle)
            put("totalPages", plan.totalPages)
            put("generatedWithAi", plan.generatedWithAi)
            put("warningBanner", plan.warningBanner ?: "")
            put("instructor", plan.instructor.id)
            put("totalConceptCount", plan.totalConceptCount)
            put("usedConceptMap", plan.usedConceptMap)
            val stepsArr = JSONArray()
            plan.steps.forEach { step ->
                stepsArr.put(stepToJsonObject(step))
            }
            put("steps", stepsArr)
        }
        prefs.edit().putString(planCacheKey(plan.pdfId), root.toString()).apply()
    }

    fun loadCachedPlan(
        pdfId: Long,
        expectedFingerprint: String,
        topicId: Long,
        topicName: String
    ): GuidedClassPlan? {
        val raw = prefs.getString(planCacheKey(pdfId), null) ?: return null
        return runCatching {
            val root = JSONObject(raw)
            if (root.optString("fingerprint") != expectedFingerprint) return null
            val stepsArr = root.optJSONArray("steps") ?: return null
            val rawSteps = buildList {
                for (i in 0 until stepsArr.length()) {
                    val s = stepsArr.optJSONObject(i) ?: continue
                    stepFromJsonObject(s, i)?.let { add(it) }
                }
            }
            if (rawSteps.isEmpty()) return null
            val hasAnyCheckpoint = rawSteps.any { it.effectiveCheckpoints().isNotEmpty() }
            val steps = if (hasAnyCheckpoint) {
                rawSteps
            } else {
                rawSteps.mapIndexed { idx, step ->
                    val isImportantCheckpoint = idx % 2 == 1 || idx == rawSteps.lastIndex
                    if (isImportantCheckpoint) {
                        val mainIdea = step.keyIdeas.firstOrNull().orEmpty()
                        step.copy(
                            checkpointQuestion = "Antes de continuar con la clase: según el PDF, ¿qué explica \"${step.title}\" y cuál es su punto clave?",
                            expectedAnswerHint = (step.keyIdeas.take(2) + step.formulasOrRules.take(1))
                                .joinToString(" • ")
                                .ifBlank { mainIdea }
                        )
                    } else {
                        step
                    }
                }
            }
            GuidedClassPlan(
                topicId = topicId,
                topicName = topicName,
                pdfId = pdfId,
                pdfTitle = root.optString("pdfTitle"),
                totalPages = root.optInt("totalPages", 1).coerceAtLeast(1),
                steps = steps,
                generatedWithAi = root.optBoolean("generatedWithAi", false),
                warningBanner = root.optString("warningBanner").takeIf { it.isNotBlank() },
                instructor = AiPersonality.fromId(root.optString("instructor", AiPersonality.STRICT_DRILL.id)),
                totalConceptCount = root.optInt("totalConceptCount", 0),
                usedConceptMap = root.optBoolean("usedConceptMap", false),
                contentFingerprint = expectedFingerprint
            )
        }.getOrNull()
    }

    fun clearCachedPlan(pdfId: Long) {
        prefs.edit().remove(planCacheKey(pdfId)).apply()
    }

    fun clearForPdf(pdfId: Long, deletedTopicIds: Collection<Long> = emptyList()) {
        val editor = prefs.edit()
            .remove(planCacheKey(pdfId))
            .remove(progressKey(pdfId))
        deletedTopicIds.forEach { tid ->
            editor.remove(lastPdfForTopicKey(tid))
        }
        prefs.all.forEach { (key, value) ->
            if (key.startsWith("last_pdf_topic_") && value == pdfId) {
                editor.remove(key)
            }
        }
        editor.apply()
    }

    fun knownPdfIds(): Set<Long> = buildSet {
        prefs.all.forEach { (key, value) ->
            when {
                key.startsWith("progress_pdf_") -> key.removePrefix("progress_pdf_").toLongOrNull()?.let(::add)
                key.startsWith("cached_plan_pdf_") -> key.removePrefix("cached_plan_pdf_").toLongOrNull()?.let(::add)
                key.startsWith("last_pdf_topic_") -> (value as? Long)?.takeIf { it > 0L }?.let(::add)
            }
        }
    }

    private fun progressKey(pdfId: Long) = "progress_pdf_$pdfId"
    private fun lastPdfForTopicKey(topicId: Long) = "last_pdf_topic_$topicId"
    private fun planCacheKey(pdfId: Long) = "cached_plan_pdf_$pdfId"

    companion object {
        fun serializeStep(step: GuidedClassStep): String = stepToJsonObject(step).toString()

        fun deserializeStep(rawJson: String, fallbackIndex: Int = 0): GuidedClassStep? =
            runCatching { stepFromJsonObject(JSONObject(rawJson), fallbackIndex) }.getOrNull()

        fun encodeLongSet(ids: Set<Long>): String = JSONArray(ids.toList().sorted()).toString()

        fun decodeLongSet(json: String): Set<Long> = runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { idx ->
                arr.optLong(idx, -1L).takeIf { it > 0L }
            }.toSet()
        }.getOrDefault(emptySet())

        fun encodeCheckpointMap(map: Map<Int, Set<Int>>): String {
            val root = JSONObject()
            map.forEach { (sectionIdx, qSet) ->
                root.put(sectionIdx.toString(), JSONArray(qSet.toList().sorted()))
            }
            return root.toString()
        }

        fun decodeCheckpointMap(json: String): Map<Int, Set<Int>> = runCatching {
            val root = JSONObject(json)
            val out = mutableMapOf<Int, Set<Int>>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val sectionIdx = k.toIntOrNull() ?: continue
                val arr = root.optJSONArray(k) ?: continue
                val set = (0 until arr.length()).mapNotNull { i ->
                    arr.optInt(i, -1).takeIf { it >= 0 }
                }.toSet()
                if (set.isNotEmpty()) out[sectionIdx] = set
            }
            out
        }.getOrDefault(emptyMap())

        private fun stepToJsonObject(step: GuidedClassStep): JSONObject = JSONObject().apply {
            put("index", step.index)
            put("title", step.title)
            put("keyIdeas", JSONArray(step.keyIdeas))
            put("formulasOrRules", JSONArray(step.formulasOrRules))
            put("boardSummaryNote", step.boardSummaryNote)
            put("diagramType", step.diagramType.id)
            put("diagramTitle", step.diagramTitle)
            put("diagramNodes", JSONArray().apply {
                step.diagramNodes.forEach { n ->
                    put(JSONObject().apply {
                        put("label", n.label)
                        put("detail", n.detail)
                    })
                }
            })
            put("tableLeftHeader", step.tableHeaders.first)
            put("tableRightHeader", step.tableHeaders.second)
            put("tableRows", JSONArray().apply {
                step.tableRows.forEach { r ->
                    put(JSONObject().apply {
                        put("left", r.left)
                        put("right", r.right)
                    })
                }
            })
            put("sourcePage1Based", step.sourcePage1Based ?: -1)
            put("startPage1Based", step.startPage1Based)
            put("endPage1Based", step.endPage1Based)
            put("hasVisualInPdf", step.hasVisualInPdf)
            put("toshiroExplanation", step.toshiroExplanation)
            put("checkpointQuestion", step.checkpointQuestion)
            put("expectedAnswerHint", step.expectedAnswerHint)
            put("sectionObjective", step.sectionObjective)
            put("conceptExplanations", JSONArray().apply {
                step.conceptExplanations.forEach { c ->
                    put(JSONObject().apply {
                        put("conceptId", c.conceptId)
                        put("conceptName", c.conceptName)
                        put("definition", c.definition)
                        put("whyItMatters", c.whyItMatters)
                        put("relationToPrevious", c.relationToPrevious)
                        put("exactData", c.exactData)
                        put("pageCitation", c.pageCitation)
                    })
                }
            })
            put("exactFactsAndNumbers", JSONArray(step.exactFactsAndNumbers))
            put("clinicalExampleOrAnalogy", step.clinicalExampleOrAnalogy)
            put("commonMistake", step.commonMistake)
            put("mnemonicRule", step.mnemonicRule)
            put("mustRemember", JSONArray(step.mustRemember))
            put("checkpoints", JSONArray().apply {
                step.checkpoints.forEach { cp ->
                    put(JSONObject().apply {
                        put("question", cp.question)
                        put("expectedAnswerHint", cp.expectedAnswerHint)
                        put("conceptNames", JSONArray(cp.conceptNames))
                        put("sourceCitation", cp.sourceCitation)
                        put("alternateExample", cp.alternateExample)
                        put("hintText", cp.hintText)
                    })
                }
            })
            put("targetConceptIds", JSONArray(step.targetConceptIds))
            put("isGapFillSection", step.isGapFillSection)
            put("isSectionLoaded", step.isSectionLoaded)
            put("loadedTutorId", step.loadedTutorId)
        }

        private fun stepFromJsonObject(s: JSONObject, fallbackIndex: Int): GuidedClassStep? {
            val title = s.optString("title").trim()
            if (title.isBlank()) return null
            val ideasArr = s.optJSONArray("keyIdeas") ?: JSONArray()
            val ideas = (0 until ideasArr.length()).mapNotNull { ideasArr.optString(it).takeIf(String::isNotBlank) }
            val formulasArr = s.optJSONArray("formulasOrRules") ?: JSONArray()
            val formulas = (0 until formulasArr.length()).mapNotNull { formulasArr.optString(it).takeIf(String::isNotBlank) }
            val nodesArr = s.optJSONArray("diagramNodes") ?: JSONArray()
            val nodes = buildList {
                for (j in 0 until nodesArr.length()) {
                    val n = nodesArr.optJSONObject(j) ?: continue
                    val label = n.optString("label").trim()
                    if (label.isNotEmpty()) {
                        add(GuidedClassDiagramNode(label, n.optString("detail").trim()))
                    }
                }
            }
            val rowsArr = s.optJSONArray("tableRows") ?: JSONArray()
            val rows = buildList {
                for (j in 0 until rowsArr.length()) {
                    val r = rowsArr.optJSONObject(j) ?: continue
                    val left = r.optString("left").trim()
                    val right = r.optString("right").trim()
                    if (left.isNotEmpty() || right.isNotEmpty()) {
                        add(GuidedClassTableRow(left, right))
                    }
                }
            }
            val conceptsArr = s.optJSONArray("conceptExplanations") ?: JSONArray()
            val conceptDetails = buildList {
                for (j in 0 until conceptsArr.length()) {
                    val c = conceptsArr.optJSONObject(j) ?: continue
                    val cname = c.optString("conceptName").trim()
                    if (cname.isNotEmpty()) {
                        add(
                            GuidedClassConceptDetail(
                                conceptId = c.optLong("conceptId", 0L),
                                conceptName = cname,
                                definition = c.optString("definition").trim(),
                                whyItMatters = c.optString("whyItMatters").trim(),
                                relationToPrevious = c.optString("relationToPrevious").trim(),
                                exactData = c.optString("exactData").trim(),
                                pageCitation = c.optString("pageCitation").trim()
                            )
                        )
                    }
                }
            }
            val factsArr = s.optJSONArray("exactFactsAndNumbers") ?: JSONArray()
            val facts = (0 until factsArr.length()).mapNotNull { factsArr.optString(it).trim().takeIf(String::isNotEmpty) }
            val mustArr = s.optJSONArray("mustRemember") ?: JSONArray()
            val mustRemember = (0 until mustArr.length()).mapNotNull { mustArr.optString(it).trim().takeIf(String::isNotEmpty) }

            val cpArr = s.optJSONArray("checkpoints") ?: JSONArray()
            val checkpoints = buildList {
                for (j in 0 until cpArr.length()) {
                    val cp = cpArr.optJSONObject(j) ?: continue
                    val q = cp.optString("question").trim()
                    if (q.isNotEmpty()) {
                        val cNamesArr = cp.optJSONArray("conceptNames") ?: JSONArray()
                        val cNames = (0 until cNamesArr.length()).mapNotNull { cNamesArr.optString(it).trim().takeIf(String::isNotEmpty) }
                        add(
                            GuidedClassCheckpointItem(
                                question = q,
                                expectedAnswerHint = cp.optString("expectedAnswerHint").trim(),
                                conceptNames = cNames,
                                sourceCitation = cp.optString("sourceCitation").trim(),
                                alternateExample = cp.optString("alternateExample").trim(),
                                hintText = cp.optString("hintText").trim()
                            )
                        )
                    }
                }
            }
            val targetIdsArr = s.optJSONArray("targetConceptIds") ?: JSONArray()
            val targetIds = (0 until targetIdsArr.length()).mapNotNull {
                targetIdsArr.optLong(it, -1L).takeIf { id -> id > 0L }
            }

            val rawPage = s.optInt("sourcePage1Based", -1).takeIf { it > 0 }
            val startP = s.optInt("startPage1Based", rawPage ?: 1).coerceAtLeast(1)
            val endP = s.optInt("endPage1Based", rawPage ?: startP).coerceAtLeast(startP)
            val legacyQ = s.optString("checkpointQuestion").trim().ifBlank {
                checkpoints.firstOrNull()?.question.orEmpty()
            }
            val legacyHint = s.optString("expectedAnswerHint").trim().ifBlank {
                checkpoints.firstOrNull()?.expectedAnswerHint.orEmpty()
            }

            return GuidedClassStep(
                index = s.optInt("index", fallbackIndex),
                title = title,
                keyIdeas = ideas,
                formulasOrRules = formulas,
                boardSummaryNote = s.optString("boardSummaryNote"),
                diagramType = GuidedClassDiagramType.fromId(s.optString("diagramType")),
                diagramTitle = s.optString("diagramTitle"),
                diagramNodes = nodes,
                tableHeaders = s.optString("tableLeftHeader", "Concepto") to
                    s.optString("tableRightHeader", "Detalle"),
                tableRows = rows,
                sourcePage1Based = rawPage ?: startP,
                hasVisualInPdf = s.optBoolean("hasVisualInPdf", false),
                toshiroExplanation = s.optString("toshiroExplanation"),
                checkpointQuestion = legacyQ,
                expectedAnswerHint = legacyHint,
                startPage1Based = startP,
                endPage1Based = endP,
                sectionObjective = s.optString("sectionObjective").trim(),
                conceptExplanations = conceptDetails,
                exactFactsAndNumbers = facts,
                clinicalExampleOrAnalogy = s.optString("clinicalExampleOrAnalogy").trim(),
                commonMistake = s.optString("commonMistake").trim(),
                mnemonicRule = s.optString("mnemonicRule").trim(),
                mustRemember = mustRemember,
                checkpoints = checkpoints,
                targetConceptIds = targetIds,
                isGapFillSection = s.optBoolean("isGapFillSection", false),
                isSectionLoaded = s.optBoolean("isSectionLoaded", true),
                loadedTutorId = s.optString("loadedTutorId", "")
            )
        }
    }
}
