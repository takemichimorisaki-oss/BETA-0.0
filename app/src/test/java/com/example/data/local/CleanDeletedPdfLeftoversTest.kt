package com.example.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ui.guidedclass.GuidedClassProgressStore
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CleanDeletedPdfLeftoversTest {

    private lateinit var context: Context
    private lateinit var db: SenseiDatabase
    private lateinit var dao: SenseiDao

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("sensei_guided_class_store", Context.MODE_PRIVATE)
            .edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, SenseiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.senseiDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `scan and clean removes only checked orphan records empty auto topics and orphan caches`() = runTest {
        val deletedPdfId = 777L
        val deletedUncheckedPdfId = 888L
        val livePdfId = dao.insertPdf(
            PdfDocumentEntity(
                title = "Actual.pdf",
                originalFileName = "Actual.pdf",
                localFilePath = "",
                fileSizeBytes = 1024L,
                pageCount = 4
            )
        )

        val orphanAutoTopicId = dao.insertTopic(
            TopicEntity(
                name = "AutoBorrado",
                description = "${SenseiDao.AUTO_TOPIC_DESCRIPTION_PREFIX}Borrado.pdf"
            )
        )
        val uncheckedAutoTopicId = dao.insertTopic(
            TopicEntity(
                name = "AutoSinMarcar",
                description = "${SenseiDao.AUTO_TOPIC_DESCRIPTION_PREFIX}SinMarcar.pdf"
            )
        )
        val emptyAutoTopicId = dao.insertTopic(
            TopicEntity(
                name = "AutoVacio",
                description = "${SenseiDao.AUTO_TOPIC_DESCRIPTION_PREFIX}Vacio.pdf"
            )
        )
        val manualTopicId = dao.insertTopic(
            TopicEntity(
                name = "Manual",
                description = "Creado por el usuario"
            )
        )
        val generalTopicId = dao.insertTopic(
            TopicEntity(
                name = "General",
                description = "${SenseiDao.AUTO_TOPIC_DESCRIPTION_PREFIX}Viejo.pdf"
            )
        )
        val sharedTopicId = dao.insertTopic(
            TopicEntity(
                name = "Compartido",
                description = "${SenseiDao.AUTO_TOPIC_DESCRIPTION_PREFIX}Actual.pdf"
            )
        )
        dao.insertPdfTopicCrossRef(PdfTopicCrossRef(livePdfId, sharedTopicId))

        // Restos huérfanos en orphanAutoTopicId
        dao.insertQuestion(StudyQuestionEntity(topicId = orphanAutoTopicId, pdfId = deletedPdfId, chunkId = null, questionText = "Q1", correctAnswer = "A", keyConcept = "K"))
        dao.insertNotebookFlashcard(NotebookFlashcardEntity(topicId = orphanAutoTopicId, pdfId = deletedPdfId, frontQuestion = "C1", backAnswer = "B"))
        dao.insertErrorHistory(ErrorHistoryEntity(topicId = orphanAutoTopicId, topicName = "AutoBorrado", pdfId = deletedPdfId, questionId = null, questionText = "E1", userAnswer = "M", whatIsWrong = "M", whyIsWrong = "P", howToFix = "F", followUpQuestion = "R", personalityUsed = "CALM_MENTOR"))

        // Restos huérfanos que el usuario desmarcará
        dao.insertQuestion(StudyQuestionEntity(topicId = uncheckedAutoTopicId, pdfId = deletedUncheckedPdfId, chunkId = null, questionText = "Q_keep", correctAnswer = "A", keyConcept = "K"))

        // Apunte manual (pdfId = null) dentro de tema manual + registro huérfano dentro del mismo tema manual
        dao.insertQuestion(StudyQuestionEntity(topicId = manualTopicId, pdfId = null, chunkId = null, questionText = "Q_manual", correctAnswer = "A", keyConcept = "K"))
        dao.insertQuestion(StudyQuestionEntity(topicId = manualTopicId, pdfId = deletedPdfId, chunkId = null, questionText = "Q_manual_orphan", correctAnswer = "A", keyConcept = "K"))

        // Registro de PDF actual en tema compartido
        dao.insertQuestion(StudyQuestionEntity(topicId = sharedTopicId, pdfId = livePdfId, chunkId = null, questionText = "Q_live", correctAnswer = "A", keyConcept = "K"))

        // Sesión que nunca debe borrarse
        dao.insertSession(StudySessionEntity(mode = "ACTIVE_STUDY", topicNamesSummary = "Manual", totalQuestions = 2, correctCount = 2, scorePercent = 100, failedTopicsSummary = ""))

        // Cachés en GuidedClassProgressStore (uno huérfano y uno vigente)
        val store = GuidedClassProgressStore(context)
        store.saveProgress(pdfId = deletedPdfId, topicId = orphanAutoTopicId, stepIndex = 1, totalSteps = 3, completed = false)
        store.saveProgress(pdfId = livePdfId, topicId = sharedTopicId, stepIndex = 2, totalSteps = 5, completed = false)

        val existingIds = dao.getAllPdfIdsOnce().toSet()
        val report = OrphanContentFilter.buildCleanupPreview(
            topics = dao.getAllTopicsOnce(),
            existingPdfIds = existingIds,
            crossRefs = dao.getAllCrossRefsOnce(),
            questions = dao.getAllQuestionsOnce(),
            flashcards = dao.getAllNotebookFlashcardsOnce(),
            errors = dao.getAllErrorHistoryOnce(),
            cachedPdfIds = store.knownPdfIds()
        )

        assertTrue(report.hasLeftovers)
        assertEquals(setOf(deletedPdfId), report.orphanCachePdfIds)
        val byTopic = report.groups.associateBy { it.topicId }
        assertTrue(byTopic.getValue(orphanAutoTopicId).willDeleteAutoTopic)
        assertTrue(byTopic.getValue(emptyAutoTopicId).isEmptyAutoTopicOnly)
        assertFalse(byTopic.getValue(manualTopicId).willDeleteAutoTopic)
        assertFalse(generalTopicId in byTopic)
        assertFalse(sharedTopicId in byTopic)

        // Usuario desmarca uncheckedAutoTopicId
        val selected = report.groups.filterNot { it.topicId == uncheckedAutoTopicId }
        val result = dao.cleanSelectedPdfLeftovers(
            selected.map {
                SenseiDao.OrphanCleanupSelection(
                    topicId = it.topicId,
                    orphanPdfIds = it.orphanPdfIds.toList(),
                    allowDeleteEmptyAutoTopic = it.willDeleteAutoTopic
                )
            }
        )
        // Limpiar caché solo del pdfId borrado
        (result.cleanedPdfIds + report.orphanCachePdfIds)
            .filter { it !in existingIds }
            .forEach { store.clearForPdf(it, result.deletedTopicIds) }

        assertEquals(2, result.deletedQuestions) // Q1 + Q_manual_orphan
        assertEquals(1, result.deletedFlashcards) // C1
        assertEquals(1, result.deletedErrors) // E1
        assertEquals(setOf(orphanAutoTopicId, emptyAutoTopicId), result.deletedTopicIds.toSet())

        // Conservados
        assertNotNull(dao.getTopicById(uncheckedAutoTopicId))
        assertNotNull(dao.getTopicById(manualTopicId))
        assertNotNull(dao.getTopicById(generalTopicId))
        assertNotNull(dao.getTopicById(sharedTopicId))
        assertNotNull(dao.getPdfById(livePdfId))
        assertEquals(1, dao.getAllSessionsOnce().size)
        val remainingQTexts = dao.getAllQuestionsOnce().map { it.questionText }.toSet()
        assertEquals(setOf("Q_keep", "Q_manual", "Q_live"), remainingQTexts)

        // Caché huérfano limpio, caché vigente intacto
        assertNull(store.getProgress(deletedPdfId))
        assertNotNull(store.getProgress(livePdfId))
    }

    @Test
    fun `empty database reports no leftovers`() = runTest {
        val report = OrphanContentFilter.buildCleanupPreview(
            topics = dao.getAllTopicsOnce(),
            existingPdfIds = dao.getAllPdfIdsOnce().toSet(),
            crossRefs = dao.getAllCrossRefsOnce(),
            questions = dao.getAllQuestionsOnce(),
            flashcards = dao.getAllNotebookFlashcardsOnce(),
            errors = dao.getAllErrorHistoryOnce(),
            cachedPdfIds = emptySet()
        )
        assertFalse(report.hasLeftovers)
    }
}
