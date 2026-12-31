package com.example.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ui.guidedclass.GuidedClassProgressStore
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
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
class DeletePdfAndOrphansTest {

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
    fun `deletePdfAndOrphans removes only target pdf data and eligible auto topics`() = runTest {
        // 1. PDF exclusivo con tema automático exclusivo + chunk + concepto + pregunta + tarjeta + error
        val exclusivePdfId = dao.insertPdf(
            PdfDocumentEntity(
                title = "Exclusivo.pdf",
                originalFileName = "Exclusivo.pdf",
                localFilePath = "",
                fileSizeBytes = 1024L,
                pageCount = 5
            )
        )
        val otherPdfId = dao.insertPdf(
            PdfDocumentEntity(
                title = "Otro.pdf",
                originalFileName = "Otro.pdf",
                localFilePath = "",
                fileSizeBytes = 2048L,
                pageCount = 8
            )
        )

        val exclusiveAutoTopicId = dao.insertTopic(
            TopicEntity(
                name = "Exclusivo",
                description = "${SenseiDao.AUTO_TOPIC_DESCRIPTION_PREFIX}Exclusivo.pdf"
            )
        )
        // 2. Tema compartido entre exclusivePdfId y otherPdfId (aunque tenga prefijo automático)
        val sharedAutoTopicId = dao.insertTopic(
            TopicEntity(
                name = "Compartido",
                description = "${SenseiDao.AUTO_TOPIC_DESCRIPTION_PREFIX}Exclusivo.pdf"
            )
        )
        // 3. Tema automático vinculado solo a exclusivePdfId pero con apuntes manuales (pdfId = null)
        val autoWithManualNotesTopicId = dao.insertTopic(
            TopicEntity(
                name = "ConApuntesManuales",
                description = "${SenseiDao.AUTO_TOPIC_DESCRIPTION_PREFIX}Exclusivo.pdf"
            )
        )
        // 4. Tema manual vacío vinculado solo a exclusivePdfId
        val emptyManualTopicId = dao.insertTopic(
            TopicEntity(
                name = "ManualVacio",
                description = "Creado por el usuario"
            )
        )
        // 5. Tema "General" incluso si tuviera prefijo automático y estuviera solo con este PDF
        val generalTopicId = dao.insertTopic(
            TopicEntity(
                name = "General",
                description = "${SenseiDao.AUTO_TOPIC_DESCRIPTION_PREFIX}Exclusivo.pdf"
            )
        )

        dao.insertPdfTopicCrossRef(PdfTopicCrossRef(exclusivePdfId, exclusiveAutoTopicId))
        dao.insertPdfTopicCrossRef(PdfTopicCrossRef(exclusivePdfId, sharedAutoTopicId))
        dao.insertPdfTopicCrossRef(PdfTopicCrossRef(otherPdfId, sharedAutoTopicId))
        dao.insertPdfTopicCrossRef(PdfTopicCrossRef(exclusivePdfId, autoWithManualNotesTopicId))
        dao.insertPdfTopicCrossRef(PdfTopicCrossRef(exclusivePdfId, emptyManualTopicId))
        dao.insertPdfTopicCrossRef(PdfTopicCrossRef(exclusivePdfId, generalTopicId))

        // Registros en cascada del PDF exclusivo
        val exChunkId = dao.insertChunk(
            PdfChunkEntity(
                pdfId = exclusivePdfId,
                batchIndex = 0,
                startPage = 1,
                endPage = 5,
                chapterTitle = "Cap 1",
                contentText = "Contenido exclusivo"
            )
        )
        dao.insertConceptsIgnore(
            listOf(
                ConceptEntity(
                    pdfId = exclusivePdfId,
                    conceptKey = "c1",
                    conceptName = "Concepto 1",
                    startPage = 1,
                    endPage = 1,
                    pagesCsv = "1",
                    sourceExcerpt = "Extracto"
                )
            )
        )

        // Preguntas, tarjetas y errores del PDF exclusivo
        dao.insertQuestion(
            StudyQuestionEntity(
                topicId = exclusiveAutoTopicId,
                pdfId = exclusivePdfId,
                chunkId = exChunkId,
                questionText = "Pregunta exclusivo",
                correctAnswer = "Resp",
                keyConcept = "K"
            )
        )
        dao.insertNotebookFlashcard(
            NotebookFlashcardEntity(
                topicId = exclusiveAutoTopicId,
                pdfId = exclusivePdfId,
                chunkId = exChunkId,
                frontQuestion = "Tarjeta exclusivo",
                backAnswer = "Resp"
            )
        )
        dao.insertErrorHistory(
            ErrorHistoryEntity(
                topicId = exclusiveAutoTopicId,
                topicName = "Exclusivo",
                pdfId = exclusivePdfId,
                questionId = null,
                questionText = "Pregunta error exclusivo",
                userAnswer = "Mal",
                whatIsWrong = "Mal",
                whyIsWrong = "Porque",
                howToFix = "Bien",
                followUpQuestion = "Repaso",
                personalityUsed = "CALM_MENTOR"
            )
        )

        // Pregunta, tarjeta y error del PDF compartido (uno por cada PDF)
        dao.insertQuestion(
            StudyQuestionEntity(
                topicId = sharedAutoTopicId,
                pdfId = exclusivePdfId,
                chunkId = null,
                questionText = "Pregunta compartida del borrado",
                correctAnswer = "Resp",
                keyConcept = "K"
            )
        )
        dao.insertQuestion(
            StudyQuestionEntity(
                topicId = sharedAutoTopicId,
                pdfId = otherPdfId,
                chunkId = null,
                questionText = "Pregunta compartida del vigente",
                correctAnswer = "Resp",
                keyConcept = "K"
            )
        )
        dao.insertNotebookFlashcard(
            NotebookFlashcardEntity(
                topicId = sharedAutoTopicId,
                pdfId = otherPdfId,
                frontQuestion = "Tarjeta del vigente",
                backAnswer = "Resp"
            )
        )
        dao.insertErrorHistory(
            ErrorHistoryEntity(
                topicId = sharedAutoTopicId,
                topicName = "Compartido",
                pdfId = otherPdfId,
                questionId = null,
                questionText = "Error del vigente",
                userAnswer = "Mal",
                whatIsWrong = "Mal",
                whyIsWrong = "Porque",
                howToFix = "Bien",
                followUpQuestion = "Repaso",
                personalityUsed = "CALM_MENTOR"
            )
        )

        // Apunte manual (pdfId = null) dentro del tema automático
        dao.insertQuestion(
            StudyQuestionEntity(
                topicId = autoWithManualNotesTopicId,
                pdfId = null,
                chunkId = null,
                questionText = "Apunte manual",
                correctAnswer = "Resp manual",
                keyConcept = "Manual"
            )
        )
        dao.insertQuestion(
            StudyQuestionEntity(
                topicId = autoWithManualNotesTopicId,
                pdfId = exclusivePdfId,
                chunkId = null,
                questionText = "Pregunta del PDF en tema con apuntes",
                correctAnswer = "Resp",
                keyConcept = "K"
            )
        )

        // Historial de sesiones (study_sessions) que NUNCA debe borrarse
        dao.insertSession(
            StudySessionEntity(
                mode = "ACTIVE_STUDY",
                topicNamesSummary = "Exclusivo",
                totalQuestions = 5,
                correctCount = 4,
                scorePercent = 80,
                failedTopicsSummary = ""
            )
        )

        // Ejecutar borrado transaccional
        val deletedTopicIds = dao.deletePdfAndOrphans(exclusivePdfId)

        // Solo se borró el tema automático exclusivo sin otros PDFs ni apuntes
        assertEquals(listOf(exclusiveAutoTopicId), deletedTopicIds)
        assertNull(dao.getPdfById(exclusivePdfId))
        assertNotNull(dao.getPdfById(otherPdfId))
        assertNull(dao.getTopicById(exclusiveAutoTopicId))
        assertNotNull(dao.getTopicById(sharedAutoTopicId))
        assertNotNull(dao.getTopicById(autoWithManualNotesTopicId))
        assertNotNull(dao.getTopicById(emptyManualTopicId))
        assertNotNull(dao.getTopicById(generalTopicId))

        // Cascada del PDF exclusivo
        assertTrue(dao.getChunksForPdfOnce(exclusivePdfId).isEmpty())
        assertTrue(dao.getConceptsForPdfOnce(exclusivePdfId).isEmpty())

        // Preguntas, tarjetas y errores: solo se fueron los de exclusivePdfId
        val remainingQuestions = dao.getAllQuestionsOnce()
        assertEquals(2, remainingQuestions.size)
        assertTrue(remainingQuestions.any { it.questionText == "Pregunta compartida del vigente" })
        assertTrue(remainingQuestions.any { it.questionText == "Apunte manual" && it.pdfId == null })

        val remainingCards = dao.getNotebookFlashcardsForTopicsOnce(
            listOf(exclusiveAutoTopicId, sharedAutoTopicId, autoWithManualNotesTopicId, emptyManualTopicId, generalTopicId)
        )
        assertEquals(1, remainingCards.size)
        assertEquals("Tarjeta del vigente", remainingCards.first().frontQuestion)

        val remainingErrors = dao.getAllErrorHistoryOnce()
        assertEquals(1, remainingErrors.size)
        assertEquals("Error del vigente", remainingErrors.first().questionText)

        // study_sessions intacto
        assertEquals(1, dao.getAllSessionsOnce().size)
    }

    @Test
    fun `guided class progress store clears only deleted pdf entries`() {
        val store = GuidedClassProgressStore(context)
        store.saveProgress(pdfId = 10L, topicId = 100L, stepIndex = 2, totalSteps = 5, completed = false)
        store.saveProgress(pdfId = 20L, topicId = 200L, stepIndex = 1, totalSteps = 4, completed = false)

        store.clearForPdf(pdfId = 10L, deletedTopicIds = listOf(100L))

        assertNull(store.getProgress(10L))
        assertNull(store.getLastPdfForTopic(100L))
        assertNotNull(store.getProgress(20L))
        assertEquals(20L, store.getLastPdfForTopic(200L))
    }
}
