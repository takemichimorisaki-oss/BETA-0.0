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
        completed: Boolean
    ) {
        val obj = JSONObject().apply {
            put("pdfId", pdfId)
            put("topicId", topicId)
            put("lastStepIndex", stepIndex.coerceAtLeast(0))
            put("totalSteps", totalSteps.coerceAtLeast(1))
            put("completed", completed)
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
                updatedAt = obj.optLong("updatedAt", 0L)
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
            val stepsArr = JSONArray()
            plan.steps.forEach { step ->
                stepsArr.put(
                    JSONObject().apply {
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
                        put("hasVisualInPdf", step.hasVisualInPdf)
                        put("toshiroExplanation", step.toshiroExplanation)
                        put("checkpointQuestion", step.checkpointQuestion)
                        put("expectedAnswerHint", step.expectedAnswerHint)
                    }
                )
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
                    val rawPage = s.optInt("sourcePage1Based", -1)
                    add(
                        GuidedClassStep(
                            index = i,
                            title = s.optString("title"),
                            keyIdeas = ideas,
                            formulasOrRules = formulas,
                            boardSummaryNote = s.optString("boardSummaryNote"),
                            diagramType = GuidedClassDiagramType.fromId(s.optString("diagramType")),
                            diagramTitle = s.optString("diagramTitle"),
                            diagramNodes = nodes,
                            tableHeaders = s.optString("tableLeftHeader", "Concepto") to
                                s.optString("tableRightHeader", "Detalle"),
                            tableRows = rows,
                            sourcePage1Based = rawPage.takeIf { it > 0 },
                            hasVisualInPdf = s.optBoolean("hasVisualInPdf", false),
                            toshiroExplanation = s.optString("toshiroExplanation"),
                            checkpointQuestion = s.optString("checkpointQuestion").trim(),
                            expectedAnswerHint = s.optString("expectedAnswerHint").trim()
                        )
                    )
                }
            }
            if (rawSteps.isEmpty()) return null
            val hasAnyCheckpoint = rawSteps.any { it.checkpointQuestion.isNotBlank() }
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
                instructor = AiPersonality.fromId(root.optString("instructor", AiPersonality.STRICT_DRILL.id))
            )
        }.getOrNull()
    }

    fun clearCachedPlan(pdfId: Long) {
        prefs.edit().remove(planCacheKey(pdfId)).apply()
    }

    private fun progressKey(pdfId: Long) = "progress_pdf_$pdfId"
    private fun lastPdfForTopicKey(topicId: Long) = "last_pdf_topic_$topicId"
    private fun planCacheKey(pdfId: Long) = "cached_plan_pdf_$pdfId"
}
