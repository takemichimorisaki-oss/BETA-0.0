package com.example.ui.screens

import com.example.data.pdf.ConceptMapPdfSectionStats
import com.example.data.pdf.ConceptMapProgress
import com.example.data.pdf.ConceptMapRegenStagingStatus
import com.example.data.pdf.PdfOcrPdfStatusSnapshot
import com.example.data.pdf.PdfOcrRunProgress
import com.example.model.PdfStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfLibraryStatusTest {

    @Test
    fun pendingImagePages_prioritizedBeforeGeneratingMap_andNeverMarkedReviewed() {
        val state = resolvePdfLibraryState(
            status = PdfStatus.INDEXED,
            completedBatches = 2,
            totalBatches = 2,
            liveProgress = null,
            mapProgress = null,
            ocrProgress = null,
            failedBatchesCount = 0,
            sectionStats = ConceptMapPdfSectionStats(totalSections = 0),
            regenStaging = null,
            ocrSnapshot = PdfOcrPdfStatusSnapshot(
                pdfId = 1L,
                noTextPages = listOf(2, 5, 7),
                pendingOcrPages = listOf(2, 5, 7)
            ),
            pdfConceptsCount = 0,
            hasLocalFile = true
        )

        assertEquals(PdfLibraryStatusKind.MISSING_PAGES, state.statusKind)
        assertEquals("Faltan páginas por leer", state.statusLabel)
        assertEquals(PdfLibraryPrimaryAction.READ_OCR_PAGES, state.primaryAction)
        assertEquals("Leer páginas (3)", state.primaryButtonLabel)
        assertTrue(state.primaryUsesAiQuota)
    }

    @Test
    fun completedMapButUnreadPages_stillShowsMissingPagesNotReviewed() {
        val state = resolvePdfLibraryState(
            status = PdfStatus.INDEXED,
            completedBatches = 3,
            totalBatches = 3,
            liveProgress = null,
            mapProgress = null,
            ocrProgress = null,
            failedBatchesCount = 0,
            sectionStats = ConceptMapPdfSectionStats(totalSections = 3, indexedSections = 3),
            regenStaging = null,
            ocrSnapshot = PdfOcrPdfStatusSnapshot(
                pdfId = 1L,
                noTextPages = listOf(4),
                pendingOcrPages = listOf(4)
            ),
            pdfConceptsCount = 12,
            hasLocalFile = true
        )

        assertEquals(PdfLibraryStatusKind.MISSING_PAGES, state.statusKind)
        assertEquals(PdfLibraryPrimaryAction.READ_OCR_PAGES, state.primaryAction)
        assertEquals("Leer páginas (1)", state.primaryButtonLabel)
    }

    @Test
    fun indexedWithoutMap_showsMissingMapAndGenerateActionWithQuotaFlag() {
        val state = resolvePdfLibraryState(
            status = PdfStatus.INDEXED,
            completedBatches = 1,
            totalBatches = 1,
            liveProgress = null,
            mapProgress = null,
            ocrProgress = null,
            failedBatchesCount = 0,
            sectionStats = null,
            regenStaging = null,
            ocrSnapshot = null,
            pdfConceptsCount = 0,
            hasLocalFile = true
        )

        assertEquals(PdfLibraryStatusKind.MISSING_MAP, state.statusKind)
        assertEquals("Falta el mapa", state.statusLabel)
        assertEquals(PdfLibraryPrimaryAction.GENERATE_MAP, state.primaryAction)
        assertEquals("Generar mapa", state.primaryButtonLabel)
        assertTrue(state.primaryUsesAiQuota)
    }

    @Test
    fun allDoneNoErrorsNoUnreadPages_showsReviewedAndViewMapWithoutQuota() {
        val state = resolvePdfLibraryState(
            status = PdfStatus.INDEXED,
            completedBatches = 2,
            totalBatches = 2,
            liveProgress = null,
            mapProgress = null,
            ocrProgress = null,
            failedBatchesCount = 0,
            sectionStats = ConceptMapPdfSectionStats(totalSections = 4, indexedSections = 4),
            regenStaging = null,
            ocrSnapshot = PdfOcrPdfStatusSnapshot(pdfId = 1L),
            pdfConceptsCount = 18,
            hasLocalFile = true
        )

        assertEquals(PdfLibraryStatusKind.REVIEWED, state.statusKind)
        assertEquals("Revisado", state.statusLabel)
        assertEquals(PdfLibraryPrimaryAction.VIEW_MAP, state.primaryAction)
        assertEquals("Ver mapa (18)", state.primaryButtonLabel)
        assertFalse(state.primaryUsesAiQuota)
    }

    @Test
    fun activeOcrOrMap_showsProcessingAndPauseButtonWithoutQuota() {
        val ocrState = resolvePdfLibraryState(
            status = PdfStatus.INDEXED,
            completedBatches = 1,
            totalBatches = 1,
            liveProgress = null,
            mapProgress = null,
            ocrProgress = PdfOcrRunProgress(pdfId = 1L, processedPages = 2, totalTargetPages = 5, failedPages = 0, currentPage = 3, message = "Leyendo"),
            failedBatchesCount = 0,
            sectionStats = null,
            regenStaging = null,
            ocrSnapshot = null,
            pdfConceptsCount = 0,
            hasLocalFile = true
        )
        assertEquals(PdfLibraryStatusKind.PROCESSING, ocrState.statusKind)
        assertEquals(PdfLibraryPrimaryAction.PAUSE_OCR, ocrState.primaryAction)
        assertEquals("Pausar lectura", ocrState.primaryButtonLabel)
        assertFalse(ocrState.primaryUsesAiQuota)

        val mapState = resolvePdfLibraryState(
            status = PdfStatus.INDEXED,
            completedBatches = 1,
            totalBatches = 1,
            liveProgress = null,
            mapProgress = ConceptMapProgress(
                pdfId = 1L,
                completedSections = 1,
                totalSections = 4,
                noTextSections = 0,
                failedSections = 0,
                extractedConceptsCount = 5,
                message = "Creando"
            ),
            ocrProgress = null,
            failedBatchesCount = 0,
            sectionStats = null,
            regenStaging = null,
            ocrSnapshot = null,
            pdfConceptsCount = 5,
            hasLocalFile = true
        )
        assertEquals(PdfLibraryStatusKind.PROCESSING, mapState.statusKind)
        assertEquals(PdfLibraryPrimaryAction.PAUSE_MAP, mapState.primaryAction)
        assertEquals("Pausar mapa", mapState.primaryButtonLabel)
        assertFalse(mapState.primaryUsesAiQuota)
    }

    @Test
    fun failedBatchOrPendingDraft_neverMarkedReviewed() {
        val errorState = resolvePdfLibraryState(
            status = PdfStatus.INDEXED,
            completedBatches = 2,
            totalBatches = 2,
            liveProgress = null,
            mapProgress = null,
            ocrProgress = null,
            failedBatchesCount = 1,
            sectionStats = ConceptMapPdfSectionStats(totalSections = 2, indexedSections = 2),
            regenStaging = null,
            ocrSnapshot = null,
            pdfConceptsCount = 9,
            hasLocalFile = true
        )
        assertEquals(PdfLibraryStatusKind.ERROR, errorState.statusKind)
        assertEquals("Con error", errorState.statusLabel)
        assertEquals(PdfLibraryPrimaryAction.RETRY_FAILED_BATCHES, errorState.primaryAction)
        assertTrue(errorState.primaryUsesAiQuota)

        val draftState = resolvePdfLibraryState(
            status = PdfStatus.INDEXED,
            completedBatches = 2,
            totalBatches = 2,
            liveProgress = null,
            mapProgress = null,
            ocrProgress = null,
            failedBatchesCount = 0,
            sectionStats = ConceptMapPdfSectionStats(totalSections = 2, indexedSections = 2),
            regenStaging = ConceptMapRegenStagingStatus(
                pdfId = 1L,
                totalSections = 4,
                indexedSections = 1,
                noTextSections = 0,
                failedSections = 0,
                pendingSections = 3,
                stagedConceptsCount = 4,
                filteredNoiseCount = 0,
                updatedAt = 0L
            ),
            ocrSnapshot = null,
            pdfConceptsCount = 9,
            hasLocalFile = true
        )
        assertEquals(PdfLibraryStatusKind.MISSING_MAP, draftState.statusKind)
        assertEquals(PdfLibraryPrimaryAction.RESUME_DRAFT, draftState.primaryAction)
        assertTrue(draftState.primaryUsesAiQuota)
    }
}
