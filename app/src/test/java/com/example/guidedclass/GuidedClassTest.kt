package com.example.guidedclass

import com.example.ui.guidedclass.GuidedClassDiagramNode
import com.example.ui.guidedclass.GuidedClassDiagramType
import com.example.ui.guidedclass.GuidedClassPlan
import com.example.ui.guidedclass.GuidedClassProgressStore
import com.example.ui.guidedclass.GuidedClassStep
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
                    toshiroExplanation = "Observa la relación exacta entre calor y trabajo según tu PDF."
                )
            )
        )

        store.saveCachedPlan(plan, contentFingerprint = "fp_v1")

        val hit = store.loadCachedPlan(19L, "fp_v1", 5L, "Termodinámica")
        assertNotNull(hit)
        assertEquals(1, hit?.steps?.size)
        assertTrue(hit?.generatedWithAi == true)
        assertEquals("Conservación de la energía", hit?.steps?.first()?.title)

        val miss = store.loadCachedPlan(19L, "fp_v2_changed", 5L, "Termodinámica")
        assertNull(miss)
    }
}
