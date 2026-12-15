package com.example.guidedclass

import com.example.model.AiPersonality
import com.example.ui.guidedclass.GuidedClassDiagramNode
import com.example.ui.guidedclass.GuidedClassDiagramType
import com.example.ui.guidedclass.GuidedClassGenerator
import com.example.ui.guidedclass.GuidedClassPlan
import com.example.ui.guidedclass.GuidedClassProgressStore
import com.example.ui.guidedclass.GuidedClassStep
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class GuidedClassTest {

    @Test
    fun progressStore_savesResumedStepAndLastPdfPerTopic() {
        val context = RuntimeEnvironment.getApplication()
        val store = GuidedClassProgressStore(context)

        store.saveProgress(
            pdfId = 42L,
            topicId = 7L,
            stepIndex = 2,
            totalSteps = 8,
            completed = false
        )

        val saved = store.getProgress(42L)
        assertNotNull(saved)
        assertEquals(2, saved?.lastStepIndex)
        assertEquals(8, saved?.totalSteps)
        assertEquals(false, saved?.completed)
        assertEquals(7L, saved?.topicId)
        assertEquals(42L, store.getLastPdfForTopic(7L))
    }

    @Test
    fun progressStore_cachesAndInvalidatesPlanByFingerprint() {
        val context = RuntimeEnvironment.getApplication()
        val store = GuidedClassProgressStore(context)

        val plan = GuidedClassPlan(
            topicId = 5L,
            topicName = "Termodinámica",
            pdfId = 19L,
            pdfTitle = "Primera Ley.pdf",
            totalPages = 12,
            generatedWithAi = true,
            warningBanner = null,
            steps = listOf(
                GuidedClassStep(
                    index = 0,
                    title = "Conservación de la energía",
                    keyIdeas = listOf("ΔU = Q - W", "La energía no se crea ni se destruye"),
                    formulasOrRules = listOf("ΔU = Q - W"),
                    boardSummaryNote = "Págs. 1-3",
                    diagramType = GuidedClassDiagramType.FLOW_STEPS,
                    diagramTitle = "Flujo energético",
                    diagramNodes = listOf(
                        GuidedClassDiagramNode("Calor Q", "Entrada térmica"),
                        GuidedClassDiagramNode("Trabajo W", "Salida mecánica")
                    ),
                    sourcePage1Based = 2,
                    hasVisualInPdf = false,
                    toshiroExplanation = "Observa la relación exacta entre calor y trabajo según tu PDF.",
                    checkpointQuestion = "¿Cuál es la relación entre Q, W y ΔU según la primera ley?",
                    expectedAnswerHint = "ΔU = Q - W; la energía se conserva"
                )
            )
        )

        store.saveCachedPlan(plan, contentFingerprint = "fp_v1")

        val hit = store.loadCachedPlan(19L, "fp_v1", 5L, "Termodinámica")
        assertNotNull(hit)
        assertEquals(1, hit?.steps?.size)
        assertTrue(hit?.generatedWithAi == true)
        assertEquals("Conservación de la energía", hit?.steps?.first()?.title)
        assertEquals(
            "¿Cuál es la relación entre Q, W y ΔU según la primera ley?",
            hit?.steps?.first()?.checkpointQuestion
        )
        assertEquals("ΔU = Q - W; la energía se conserva", hit?.steps?.first()?.expectedAnswerHint)

        val miss = store.loadCachedPlan(19L, "fp_v2_changed", 5L, "Termodinámica")
        assertNull(miss)
    }

    @Test
    fun progressStore_synthesizesFallbackCheckpointsWhenLegacyPlanHasNone() {
        val context = RuntimeEnvironment.getApplication()
        val store = GuidedClassProgressStore(context)

        val legacyPlan = GuidedClassPlan(
            topicId = 9L,
            topicName = "Biología",
            pdfId = 88L,
            pdfTitle = "Célula.pdf",
            totalPages = 6,
            generatedWithAi = false,
            warningBanner = null,
            steps = listOf(
                GuidedClassStep(
                    index = 0,
                    title = "Membrana celular",
                    keyIdeas = listOf("Regula el paso de sustancias"),
                    formulasOrRules = emptyList(),
                    boardSummaryNote = "Pág. 1",
                    diagramType = GuidedClassDiagramType.CONCEPT_CARDS,
                    diagramTitle = "Componentes",
                    diagramNodes = emptyList(),
                    sourcePage1Based = 1,
                    hasVisualInPdf = false,
                    toshiroExplanation = "La membrana delimita la célula."
                ),
                GuidedClassStep(
                    index = 1,
                    title = "Mitocondria",
                    keyIdeas = listOf("Produce ATP mediante respiración celular"),
                    formulasOrRules = listOf("Glucosa + O₂ -> ATP"),
                    boardSummaryNote = "Pág. 2",
                    diagramType = GuidedClassDiagramType.CONCEPT_CARDS,
                    diagramTitle = "Energía",
                    diagramNodes = emptyList(),
                    sourcePage1Based = 2,
                    hasVisualInPdf = false,
                    toshiroExplanation = "La mitocondria genera la energía celular."
                )
            )
        )

        store.saveCachedPlan(legacyPlan, contentFingerprint = "fp_legacy")
        val loaded = store.loadCachedPlan(88L, "fp_legacy", 9L, "Biología")
        assertNotNull(loaded)
        assertEquals("", loaded?.steps?.get(0)?.checkpointQuestion)
        assertTrue(loaded?.steps?.get(1)?.checkpointQuestion?.isNotBlank() == true)
        assertTrue(loaded?.steps?.get(1)?.expectedAnswerHint?.contains("ATP") == true)
        assertEquals(AiPersonality.STRICT_DRILL, loaded?.instructor)
    }

    @Test
    fun progressStore_preservesInstructorTutorAcrossCacheRoundTrip() {
        val context = RuntimeEnvironment.getApplication()
        val store = GuidedClassProgressStore(context)

        val sofiPlan = GuidedClassPlan(
            topicId = 15L,
            topicName = "Farmacología",
            pdfId = 99L,
            pdfTitle = "Betalactámicos.pdf",
            totalPages = 8,
            generatedWithAi = true,
            warningBanner = null,
            instructor = AiPersonality.CALM_MENTOR,
            steps = listOf(
                GuidedClassStep(
                    index = 0,
                    title = "Mecanismo de acción",
                    keyIdeas = listOf("Inhiben las PBP"),
                    sourcePage1Based = 1,
                    toshiroExplanation = "Sofi te explica cómo actúan en la pared bacteriana."
                )
            )
        )

        store.saveCachedPlan(sofiPlan, contentFingerprint = "fp_sofi")
        val loaded = store.loadCachedPlan(99L, "fp_sofi", 15L, "Farmacología")
        assertNotNull(loaded)
        assertEquals(AiPersonality.CALM_MENTOR, loaded?.instructor)
    }

    @Test
    fun generator_repairsTruncatedEofStepsJsonPreservingCompleteSteps() {
        val truncatedRaw = """
            ```json
            {
              "steps": [
                {
                  "title": "Introducción clínica",
                  "keyIdeas": ["Idea 1"],
                  "explanation": "Explicación completa del paso 1."
                },
                {
                  "title": "Paso truncado sin cierre",
                  "keyIdeas": ["Idea incompleta
        """.trimIndent()

        val repaired = GuidedClassGenerator.tryRepairTruncatedJson(
            rawJson = truncatedRaw,
            expectStepsArray = true
        )
        assertNotNull(repaired)
        val steps = repaired!!.getJSONArray("steps")
        assertEquals(1, steps.length())
        assertEquals("Introducción clínica", steps.getJSONObject(0).getString("title"))
    }
}
