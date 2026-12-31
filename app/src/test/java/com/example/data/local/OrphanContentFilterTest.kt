package com.example.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OrphanContentFilterTest {

    private lateinit var context: Context
    private lateinit var db: SenseiDatabase
    private lateinit var dao: SenseiDao

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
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
    fun `filter hides only orphaned auto topics and keeps manual general existing and null-pdf records without deleting`() = runTest {
        val deletedPdfId = 999L // PDF que ya no existe en pdf_documents
        val livePdfId = dao.insertPdf(
            PdfDocumentEntity(
                title = "Vigente.pdf",
                originalFileName = "Vigente.pdf",
                localFilePath = "",
                fileSizeBytes = 1000L,
                pageCount = 4
            )
        )

        // Tema automático huérfano (sin PDF existente y sin registros pdfId == null) -> OCULTAR
        val orphanAutoTopicId = dao.insertTopic(
            TopicEntity(
                name = "HuerfanoAuto",
                description = "${SenseiDao.AUTO_TOPIC_DESCRIPTION_PREFIX}Borrado.pdf"
            )
        )
        // Tema automático SIN PDF pero CON error manual (pdfId == null) -> VISIBLE
        val autoWithNullErrorTopicId = dao.insertTopic(
            TopicEntity(
                name = "AutoConErrorManual",
                description = "${SenseiDao.AUTO_TOPIC_DESCRIPTION_PREFIX}Borrado2.pdf"
            )
        )
        // Tema automático CON PDF existente -> VISIBLE
        val autoWithLivePdfTopicId = dao.insertTopic(
            TopicEntity(
                name = "AutoConPdfVigente",
                description = "${SenseiDao.AUTO_TOPIC_DESCRIPTION_PREFIX}Vigente.pdf"
            )
        )
        // Tema manual vacío -> VISIBLE
        val manualEmptyTopicId = dao.insertTopic(
            TopicEntity(
                name = "ManualVacio",
                description = "Creado a mano"
            )
        )
        // Tema "General" -> SIEMPRE VISIBLE incluso con prefijo automático
        val generalTopicId = dao.insertTopic(
            TopicEntity(
                name = "General",
                description = "${SenseiDao.AUTO_TOPIC_DESCRIPTION_PREFIX}Borrado3.pdf"
            )
        )

        dao.insertPdfTopicCrossRef(PdfTopicCrossRef(livePdfId, autoWithLivePdfTopicId))

        // Preguntas: una huérfana, una vigente, una manual (pdfId == null)
        dao.insertQuestion(
            StudyQuestionEntity(
                topicId = orphanAutoTopicId,
                pdfId = deletedPdfId,
                chunkId = null,
                questionText = "Pregunta huerfana",
                correctAnswer = "R",
                keyConcept = "K"
            )
        )
        dao.insertQuestion(
            StudyQuestionEntity(
                topicId = autoWithLivePdfTopicId,
                pdfId = livePdfId,
                chunkId = null,
                questionText = "Pregunta vigente",
                correctAnswer = "R",
                keyConcept = "K"
            )
        )
        dao.insertQuestion(
            StudyQuestionEntity(
                topicId = manualEmptyTopicId,
                pdfId = null,
                chunkId = null,
                questionText = "Apunte manual",
                correctAnswer = "R",
                keyConcept = "K"
            )
        )

        // Tarjetas: una huérfana, una vigente, una manual (pdfId == null)
        dao.insertNotebookFlashcard(
            NotebookFlashcardEntity(
                topicId = orphanAutoTopicId,
                pdfId = deletedPdfId,
                frontQuestion = "Tarjeta huerfana",
                backAnswer = "R"
            )
        )
        dao.insertNotebookFlashcard(
            NotebookFlashcardEntity(
                topicId = autoWithLivePdfTopicId,
                pdfId = livePdfId,
                frontQuestion = "Tarjeta vigente",
                backAnswer = "R"
            )
        )
        dao.insertNotebookFlashcard(
            NotebookFlashcardEntity(
                topicId = manualEmptyTopicId,
                pdfId = null,
                frontQuestion = "Tarjeta manual",
                backAnswer = "R"
            )
        )

        // Errores: uno huérfano, uno vigente, uno manual (pdfId == null) en tema automático sin PDF
        dao.insertErrorHistory(
            ErrorHistoryEntity(
                topicId = orphanAutoTopicId,
                topicName = "HuerfanoAuto",
                pdfId = deletedPdfId,
                questionId = null,
                questionText = "Error huerfano",
                userAnswer = "M",
                whatIsWrong = "M",
                whyIsWrong = "P",
                howToFix = "B",
                followUpQuestion = "R",
                personalityUsed = "CALM_MENTOR"
            )
        )
        dao.insertErrorHistory(
            ErrorHistoryEntity(
                topicId = autoWithNullErrorTopicId,
                topicName = "AutoConErrorManual",
                pdfId = null,
                questionId = null,
                questionText = "Error manual sin pdf",
                userAnswer = "M",
                whatIsWrong = "M",
                whyIsWrong = "P",
                howToFix = "B",
                followUpQuestion = "R",
                personalityUsed = "CALM_MENTOR"
            )
        )
        dao.insertErrorHistory(
            ErrorHistoryEntity(
                topicId = autoWithLivePdfTopicId,
                topicName = "AutoConPdfVigente",
                pdfId = livePdfId,
                questionId = null,
                questionText = "Error vigente",
                userAnswer = "M",
                whatIsWrong = "M",
                whyIsWrong = "P",
                howToFix = "B",
                followUpQuestion = "R",
                personalityUsed = "CALM_MENTOR"
            )
        )

        val allTopics = dao.getAllTopicsOnce()
        val existingPdfIds = dao.getPdfsWithTopicsOnce().map { it.pdf.id }.toSet()
        val allCrossRefs = dao.getAllCrossRefsOnce()
        val allQuestions = dao.getAllQuestionsOnce()
        val allCards = dao.getNotebookFlashcardsForTopicsOnce(allTopics.map { it.id })
        val allErrors = dao.getAllErrorHistoryOnce()

        val visibleTopicIds = OrphanContentFilter.filterVisibleTopics(
            topics = allTopics,
            existingPdfIds = existingPdfIds,
            crossRefs = allCrossRefs,
            questions = allQuestions,
            flashcards = allCards,
            errors = allErrors
        ).map { it.id }.toSet()

        assertEquals(
            setOf(autoWithNullErrorTopicId, autoWithLivePdfTopicId, manualEmptyTopicId, generalTopicId),
            visibleTopicIds
        )

        // Preguntas filtradas: sin huérfana, conserva vigente y manual
        val visibleQuestions = OrphanContentFilter.filterQuestions(allQuestions, existingPdfIds)
        assertEquals(setOf("Pregunta vigente", "Apunte manual"), visibleQuestions.map { it.questionText }.toSet())

        // Tarjetas filtradas: sin huérfana, conserva vigente y manual
        val visibleCards = OrphanContentFilter.filterFlashcards(allCards, existingPdfIds)
        assertEquals(setOf("Tarjeta vigente", "Tarjeta manual"), visibleCards.map { it.frontQuestion }.toSet())

        // Errores filtrados: sin huérfano, conserva vigente y manual
        val visibleErrors = OrphanContentFilter.filterErrors(allErrors, existingPdfIds)
        assertEquals(setOf("Error vigente", "Error manual sin pdf"), visibleErrors.map { it.questionText }.toSet())

        // Comprobar que NO se borró nada de la base de datos
        assertEquals(5, dao.getAllTopicsOnce().size)
        assertEquals(3, dao.getAllQuestionsOnce().size)
        assertEquals(3, dao.getAllErrorHistoryOnce().size)
        assertTrue(dao.getNotebookFlashcardsForTopicsOnce(allTopics.map { it.id }).size == 3)
    }
}
