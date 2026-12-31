package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class PdfFailedBatchCount(
    val pdfId: Long,
    val failedCount: Int
)

@Dao
interface SenseiDao {
    // --- Topics ---
    @Query("SELECT * FROM topics ORDER BY (CASE WHEN totalAttempts = 0 THEN 0 ELSE CAST(errorCount AS REAL) / totalAttempts END) DESC, name ASC")
    fun observeTopics(): Flow<List<TopicEntity>>

    @Query("SELECT * FROM topics ORDER BY name ASC")
    suspend fun getAllTopicsOnce(): List<TopicEntity>

    @Query("SELECT * FROM topics WHERE name = :name LIMIT 1")
    suspend fun getTopicByName(name: String): TopicEntity?

    @Query("SELECT * FROM topics WHERE id = :topicId LIMIT 1")
    suspend fun getTopicById(topicId: Long): TopicEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTopic(topic: TopicEntity): Long

    @Update
    suspend fun updateTopic(topic: TopicEntity)

    @Query("UPDATE topics SET totalAttempts = totalAttempts + 1, errorCount = errorCount + :errorDelta WHERE id = :topicId")
    suspend fun recordTopicAttempt(topicId: Long, errorDelta: Int)

    @Query("UPDATE topics SET examDateMillis = :examDateMillis WHERE id = :topicId")
    suspend fun updateTopicExamDate(topicId: Long, examDateMillis: Long?)

    @Query("DELETE FROM topics WHERE id = :topicId")
    suspend fun deleteTopic(topicId: Long)

    // --- PDF Documents ---
    @Transaction
    @Query("SELECT * FROM pdf_documents ORDER BY lastUpdatedAt DESC")
    fun observePdfsWithTopics(): Flow<List<PdfWithTopics>>

    @Transaction
    @Query("SELECT * FROM pdf_documents ORDER BY lastUpdatedAt DESC")
    suspend fun getPdfsWithTopicsOnce(): List<PdfWithTopics>

    @Query("SELECT * FROM pdf_documents WHERE id = :pdfId LIMIT 1")
    suspend fun getPdfById(pdfId: Long): PdfDocumentEntity?

    @Query("SELECT COUNT(*) FROM pdf_documents")
    suspend fun getPdfCount(): Int

    @Query("SELECT id FROM pdf_documents")
    suspend fun getAllPdfIdsOnce(): List<Long>

    @Query("SELECT COALESCE(SUM(fileSizeBytes), 0) FROM pdf_documents")
    suspend fun getTotalPdfBytes(): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPdf(pdf: PdfDocumentEntity): Long

    @Update
    suspend fun updatePdf(pdf: PdfDocumentEntity)

    @Query("DELETE FROM pdf_documents WHERE id = :pdfId")
    suspend fun deletePdf(pdfId: Long)

    @Query("SELECT * FROM pdf_documents WHERE status = 'PROCESSING'")
    suspend fun getProcessingPdfsOnce(): List<PdfDocumentEntity>

    @Query("SELECT * FROM pdf_documents WHERE status = 'PAUSED_RETRY'")
    suspend fun getPausedRetryPdfsOnce(): List<PdfDocumentEntity>

    // --- PDF <-> Topic CrossRefs ---
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPdfTopicCrossRef(ref: PdfTopicCrossRef)

    @Query("DELETE FROM pdf_topic_cross_ref WHERE pdfId = :pdfId")
    suspend fun clearTopicsForPdf(pdfId: Long)

    @Query("SELECT topicId FROM pdf_topic_cross_ref WHERE pdfId = :pdfId")
    suspend fun getTopicIdsForPdf(pdfId: Long): List<Long>

    @Query("SELECT * FROM pdf_topic_cross_ref")
    suspend fun getAllCrossRefsOnce(): List<PdfTopicCrossRef>

    @Query("SELECT * FROM pdf_topic_cross_ref")
    fun observeAllCrossRefs(): Flow<List<PdfTopicCrossRef>>

    @Query("SELECT COUNT(*) FROM pdf_topic_cross_ref WHERE topicId = :topicId")
    suspend fun countPdfsForTopic(topicId: Long): Int

    // --- PDF Chunks ---
    @Query("SELECT * FROM pdf_chunks WHERE pdfId = :pdfId ORDER BY batchIndex ASC, startPage ASC")
    fun observeChunksForPdf(pdfId: Long): Flow<List<PdfChunkEntity>>

    @Query("SELECT * FROM pdf_chunks WHERE pdfId = :pdfId ORDER BY batchIndex ASC, startPage ASC")
    suspend fun getChunksForPdfOnce(pdfId: Long): List<PdfChunkEntity>

    @Query("SELECT * FROM pdf_chunks ORDER BY pdfId ASC, batchIndex ASC")
    suspend fun getAllChunksOnce(): List<PdfChunkEntity>

    @Query("""
        SELECT c.* FROM pdf_chunks c
        INNER JOIN pdf_topic_cross_ref r ON c.pdfId = r.pdfId
        WHERE r.topicId IN (:topicIds)
        ORDER BY c.pdfId ASC, c.batchIndex ASC
    """)
    suspend fun getChunksForTopics(topicIds: List<Long>): List<PdfChunkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChunk(chunk: PdfChunkEntity): Long

    @Query("DELETE FROM pdf_chunks WHERE pdfId = :pdfId AND batchIndex = :batchIndex")
    suspend fun deleteChunksForBatch(pdfId: Long, batchIndex: Int)

    @Query("SELECT pdfId, COUNT(*) AS failedCount FROM pdf_chunks WHERE batchStatus = 'FAILED' GROUP BY pdfId")
    fun observeFailedChunkCountsByPdf(): Flow<List<PdfFailedBatchCount>>

    @Query("SELECT * FROM pdf_chunks WHERE pdfId = :pdfId AND batchStatus = 'FAILED' ORDER BY batchIndex ASC")
    suspend fun getFailedChunksForPdf(pdfId: Long): List<PdfChunkEntity>

    @Query("UPDATE pdf_chunks SET batchStatus = 'PENDING', failedAttempts = 0, lastErrorMessage = '' WHERE pdfId = :pdfId AND batchStatus = 'FAILED'")
    suspend fun resetFailedChunksForPdf(pdfId: Long)

    // --- Study Questions (Spaced Repetition + Error Rate Priority) ---
    @Query("SELECT * FROM study_questions ORDER BY id DESC")
    fun observeAllQuestions(): Flow<List<StudyQuestionEntity>>

    @Query("SELECT * FROM study_questions ORDER BY id ASC")
    suspend fun getAllQuestionsOnce(): List<StudyQuestionEntity>

    @Query("""
        SELECT * FROM study_questions
        WHERE topicId IN (:topicIds)
          AND isReportedBad = 0
        ORDER BY
            (CASE WHEN lastResult = 'WRONG' THEN 3 WHEN lastResult = 'PARTIAL' THEN 2 WHEN lastResult = 'UNSEEN' THEN 1 ELSE 0 END) DESC,
            (errorCount * 10 - attemptCount) DESC,
            nextReviewAt ASC
    """)
    suspend fun getPrioritizedQuestionsForTopics(topicIds: List<Long>): List<StudyQuestionEntity>

    @Query("""
        SELECT * FROM study_questions
        WHERE topicId IN (:topicIds)
          AND isReportedBad = 0
        ORDER BY
            (CASE
                WHEN lastResult = 'WRONG' THEN 5
                WHEN lastResult = 'PARTIAL' THEN 4
                WHEN nextReviewAt > 0 AND nextReviewAt <= :nowMillis THEN 3
                WHEN lastResult = 'UNSEEN' THEN 2
                ELSE 1
            END) DESC,
            nextReviewAt ASC,
            errorCount DESC
    """)
    suspend fun getSpacedFlashcardsForTopics(topicIds: List<Long>, nowMillis: Long): List<StudyQuestionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQuestions(questions: List<StudyQuestionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQuestion(question: StudyQuestionEntity): Long

    @Update
    suspend fun updateQuestion(question: StudyQuestionEntity)

    @Query("UPDATE study_questions SET isReportedBad = 1 WHERE id = :questionId")
    suspend fun reportQuestionBad(questionId: Long)

    @Query("DELETE FROM study_questions WHERE chunkId = :chunkId")
    suspend fun deleteQuestionsForChunk(chunkId: Long)

    @Query("DELETE FROM study_questions WHERE pdfId = :pdfId")
    suspend fun deleteQuestionsForPdf(pdfId: Long)

    @Query("SELECT COUNT(*) FROM study_questions WHERE topicId = :topicId")
    suspend fun countQuestionsForTopic(topicId: Long): Int

    @Query("DELETE FROM study_questions WHERE topicId = :topicId AND pdfId IS NOT NULL AND pdfId IN (:orphanPdfIds)")
    suspend fun deleteOrphanQuestionsForTopic(topicId: Long, orphanPdfIds: List<Long>): Int

    // --- Error History ---
    @Query("SELECT * FROM error_history ORDER BY timestamp DESC")
    fun observeErrorHistory(): Flow<List<ErrorHistoryEntity>>

    @Query("SELECT * FROM error_history ORDER BY timestamp DESC")
    suspend fun getAllErrorHistoryOnce(): List<ErrorHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertErrorHistory(entry: ErrorHistoryEntity): Long

    @Query("UPDATE error_history SET resolved = 1 WHERE id = :id")
    suspend fun markErrorResolved(id: Long)

    @Query("DELETE FROM error_history WHERE id = :id")
    suspend fun deleteErrorById(id: Long)

    @Query("DELETE FROM error_history")
    suspend fun deleteAllErrors()

    @Query("DELETE FROM error_history WHERE pdfId = :pdfId")
    suspend fun deleteErrorsForPdf(pdfId: Long)

    @Query("SELECT COUNT(*) FROM error_history WHERE topicId = :topicId")
    suspend fun countErrorsForTopic(topicId: Long): Int

    @Query("DELETE FROM error_history WHERE topicId = :topicId AND pdfId IS NOT NULL AND pdfId IN (:orphanPdfIds)")
    suspend fun deleteOrphanErrorsForTopic(topicId: Long, orphanPdfIds: List<Long>): Int

    // --- Sessions ---
    @Query("SELECT * FROM study_sessions ORDER BY completedAt DESC LIMIT 30")
    fun observeRecentSessions(): Flow<List<StudySessionEntity>>

    @Query("SELECT * FROM study_sessions ORDER BY completedAt DESC")
    suspend fun getAllSessionsOnce(): List<StudySessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: StudySessionEntity): Long

    // --- Concept Map & Section Coverage ---
    @Query("SELECT * FROM concept_map ORDER BY pdfId ASC, startPage ASC, id ASC")
    fun observeAllConcepts(): Flow<List<ConceptEntity>>

    @Query("SELECT * FROM concept_map WHERE pdfId = :pdfId ORDER BY startPage ASC, endPage ASC, id ASC")
    fun observeConceptsForPdf(pdfId: Long): Flow<List<ConceptEntity>>

    @Query("SELECT * FROM concept_map WHERE pdfId = :pdfId ORDER BY startPage ASC, endPage ASC, id ASC")
    suspend fun getConceptsForPdfOnce(pdfId: Long): List<ConceptEntity>

    @Query("""
        SELECT DISTINCT cm.* FROM concept_map cm
        INNER JOIN pdf_topic_cross_ref r ON cm.pdfId = r.pdfId
        WHERE r.topicId IN (:topicIds)
        ORDER BY cm.pdfId ASC, cm.startPage ASC, cm.id ASC
    """)
    suspend fun getConceptsForTopicsOnce(topicIds: List<Long>): List<ConceptEntity>

    @Query("SELECT * FROM concept_map ORDER BY pdfId ASC, startPage ASC, id ASC")
    suspend fun getAllConceptsOnce(): List<ConceptEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertConceptsIgnore(concepts: List<ConceptEntity>): List<Long>

    @Update
    suspend fun updateConcept(concept: ConceptEntity)

    @Query("UPDATE concept_map SET masteryState = :masteryState, reviewCount = reviewCount + 1, lastReviewedAt = :reviewedAt WHERE id = :conceptId")
    suspend fun updateConceptMastery(conceptId: Long, masteryState: String, reviewedAt: Long)

    @Query("UPDATE concept_map SET masteryState = :masteryState, intervalDays = :intervalDays, nextReviewAt = :nextReviewAt, reviewCount = reviewCount + 1, lastReviewedAt = :reviewedAt WHERE id = :conceptId")
    suspend fun updateConceptSpacedReview(
        conceptId: Long,
        masteryState: String,
        intervalDays: Int,
        nextReviewAt: Long,
        reviewedAt: Long
    )

    @Query("SELECT * FROM concept_map WHERE nextReviewAt <= :endOfTodayMillis ORDER BY (CASE WHEN masteryState = 'WEAK' THEN 0 ELSE 1 END) ASC, nextReviewAt ASC")
    suspend fun getConceptsDueByOnce(endOfTodayMillis: Long): List<ConceptEntity>

    @Query("DELETE FROM concept_map WHERE pdfId = :pdfId")
    suspend fun deleteConceptsForPdf(pdfId: Long)

    @Query("SELECT * FROM pdf_concept_sections ORDER BY pdfId ASC, sectionIndex ASC")
    fun observeAllConceptSections(): Flow<List<PdfConceptSectionEntity>>

    @Query("SELECT * FROM pdf_concept_sections WHERE pdfId = :pdfId ORDER BY sectionIndex ASC")
    suspend fun getConceptSectionsForPdfOnce(pdfId: Long): List<PdfConceptSectionEntity>

    @Query("SELECT * FROM pdf_concept_sections ORDER BY pdfId ASC, sectionIndex ASC")
    suspend fun getAllConceptSectionsOnce(): List<PdfConceptSectionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConceptSections(sections: List<PdfConceptSectionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConceptSection(section: PdfConceptSectionEntity): Long

    @Query("UPDATE pdf_concept_sections SET status = 'PENDING', lastErrorMessage = '' WHERE pdfId = :pdfId AND status = 'FAILED'")
    suspend fun resetFailedConceptSectionsForPdf(pdfId: Long)

    @Query("DELETE FROM pdf_concept_sections WHERE pdfId = :pdfId")
    suspend fun deleteConceptSectionsForPdf(pdfId: Long)

    // --- Guided Class Section Cache & Progress ---
    @Query(
        """
        SELECT * FROM guided_class_sections
        WHERE pdfId = :pdfId
          AND sectionIndex = :sectionIndex
          AND tutorId = :tutorId
          AND startPage = :startPage
          AND endPage = :endPage
          AND contentFingerprint = :fingerprint
        LIMIT 1
        """
    )
    suspend fun getCachedGuidedClassSection(
        pdfId: Long,
        sectionIndex: Int,
        tutorId: String,
        startPage: Int,
        endPage: Int,
        fingerprint: String
    ): GuidedClassSectionCacheEntity?

    @Query("SELECT * FROM guided_class_sections WHERE pdfId = :pdfId AND tutorId = :tutorId ORDER BY sectionIndex ASC")
    suspend fun getCachedGuidedClassSectionsForTutor(pdfId: Long, tutorId: String): List<GuidedClassSectionCacheEntity>

    @Query("SELECT * FROM guided_class_sections WHERE pdfId = :pdfId ORDER BY sectionIndex ASC")
    suspend fun getAllCachedGuidedClassSectionsForPdf(pdfId: Long): List<GuidedClassSectionCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGuidedClassSectionCache(entry: GuidedClassSectionCacheEntity): Long

    @Query("DELETE FROM guided_class_sections WHERE pdfId = :pdfId")
    suspend fun clearGuidedClassSectionCacheForPdf(pdfId: Long)

    @Query("SELECT * FROM guided_class_progress WHERE pdfId = :pdfId LIMIT 1")
    suspend fun getGuidedClassProgress(pdfId: Long): GuidedClassProgressEntity?

    @Query("SELECT * FROM guided_class_progress")
    suspend fun getAllGuidedClassProgressOnce(): List<GuidedClassProgressEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGuidedClassProgress(progress: GuidedClassProgressEntity)

    @Query("DELETE FROM guided_class_progress WHERE pdfId = :pdfId")
    suspend fun deleteGuidedClassProgress(pdfId: Long)

    @Query("DELETE FROM concept_map WHERE id IN (:ids)")
    suspend fun deleteConceptsByIds(ids: List<Long>)

    @Transaction
    suspend fun replaceConceptMapAndSyncClassForPdf(
        pdfId: Long,
        newSections: List<PdfConceptSectionEntity>,
        newConcepts: List<ConceptEntity>,
        preservedCoveredConceptKeys: Set<String>
    ): List<ConceptEntity> {
        deleteConceptSectionsForPdf(pdfId)
        if (newSections.isNotEmpty()) {
            insertConceptSections(newSections)
        }
        deleteConceptsForPdf(pdfId)
        if (newConcepts.isNotEmpty()) {
            insertConceptsIgnore(newConcepts)
        }
        val finalInserted = getConceptsForPdfOnce(pdfId)
        clearGuidedClassSectionCacheForPdf(pdfId)

        val existingProgress = getGuidedClassProgress(pdfId)
        if (existingProgress != null) {
            val remappedCoveredIds = finalInserted
                .asSequence()
                .filter { it.conceptKey in preservedCoveredConceptKeys }
                .map { it.id }
                .toList()
                .sorted()
            val maxSecIdx = (newSections.size - 1).coerceAtLeast(0)
            upsertGuidedClassProgress(
                existingProgress.copy(
                    currentSectionIndex = existingProgress.currentSectionIndex.coerceIn(0, maxSecIdx),
                    totalSections = newSections.size.coerceAtLeast(1),
                    totalConceptCount = finalInserted.size,
                    coveredConceptIdsJson = org.json.JSONArray(remappedCoveredIds).toString(),
                    completed = existingProgress.completed &&
                        finalInserted.isNotEmpty() &&
                        remappedCoveredIds.size >= finalInserted.size,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        return finalInserted
    }

    @Transaction
    suspend fun removeNoiseConceptsAndSyncClassForPdf(
        pdfId: Long,
        conceptIdsToRemove: List<Long>
    ): Int {
        if (conceptIdsToRemove.isEmpty()) return getConceptsForPdfOnce(pdfId).size
        conceptIdsToRemove.chunked(500).forEach { batch ->
            deleteConceptsByIds(batch)
        }
        val remaining = getConceptsForPdfOnce(pdfId)
        clearGuidedClassSectionCacheForPdf(pdfId)
        val existingProgress = getGuidedClassProgress(pdfId)
        if (existingProgress != null) {
            val removedSet = conceptIdsToRemove.toHashSet()
            val prevCovered = runCatching {
                val arr = org.json.JSONArray(existingProgress.coveredConceptIdsJson)
                (0 until arr.length()).mapNotNull { i ->
                    arr.optLong(i, -1L).takeIf { it > 0L }
                }
            }.getOrDefault(emptyList())
            val filteredCovered = prevCovered.filterNot { it in removedSet }.distinct().sorted()
            upsertGuidedClassProgress(
                existingProgress.copy(
                    totalConceptCount = remaining.size,
                    coveredConceptIdsJson = org.json.JSONArray(filteredCovered).toString(),
                    completed = existingProgress.completed &&
                        remaining.isNotEmpty() &&
                        filteredCovered.size >= remaining.size,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        return remaining.size
    }

    // --- AI Response Cache (content + tutor reuse) ---
    @Query("SELECT * FROM ai_response_cache WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getCachedAiResponse(cacheKey: String): AiResponseCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAiResponseCache(entry: AiResponseCacheEntity)

    @Query("DELETE FROM ai_response_cache WHERE createdAt < :olderThanMs")
    suspend fun pruneOldAiResponseCache(olderThanMs: Long)

    // --- Infinite Exam helpers ---
    @Query("SELECT questionText FROM study_questions WHERE topicId IN (:topicIds)")
    suspend fun getQuestionTextsForTopics(topicIds: List<Long>): List<String>

    @Query("""
        SELECT * FROM study_questions
        WHERE topicId IN (:topicIds)
          AND questionType IN ('MULTIPLE_CHOICE', 'TRUE_FALSE', 'FILL_BLANK', 'CLINICAL_CASE')
        ORDER BY
            (CASE WHEN lastResult = 'WRONG' THEN 4 WHEN lastResult = 'PARTIAL' THEN 3 WHEN lastResult = 'UNSEEN' THEN 2 ELSE 1 END) DESC,
            (errorCount * 10 - attemptCount) DESC,
            nextReviewAt ASC,
            id DESC
    """)
    suspend fun getInfiniteExamQuestionsForTopics(topicIds: List<Long>): List<StudyQuestionEntity>

    // --- NotebookLM-style Flashcards ---
    @Query("SELECT * FROM notebook_flashcards ORDER BY id DESC")
    fun observeAllNotebookFlashcards(): Flow<List<NotebookFlashcardEntity>>

    @Query("""
        SELECT * FROM notebook_flashcards
        WHERE topicId IN (:topicIds)
        ORDER BY
            (CASE
                WHEN lastResult = 'WRONG' THEN 5
                WHEN lastResult = 'PARTIAL' THEN 4
                WHEN nextReviewAt > 0 AND nextReviewAt <= :nowMillis THEN 3
                WHEN lastResult = 'UNSEEN' THEN 2
                ELSE 1
            END) DESC,
            nextReviewAt ASC,
            errorCount DESC,
            id DESC
    """)
    suspend fun getSpacedNotebookFlashcardsForTopics(topicIds: List<Long>, nowMillis: Long): List<NotebookFlashcardEntity>

    @Query("SELECT frontQuestion FROM notebook_flashcards WHERE topicId IN (:topicIds)")
    suspend fun getNotebookFlashcardFrontsForTopics(topicIds: List<Long>): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNotebookFlashcards(cards: List<NotebookFlashcardEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNotebookFlashcard(card: NotebookFlashcardEntity): Long

    @Update
    suspend fun updateNotebookFlashcard(card: NotebookFlashcardEntity)

    @Query("SELECT * FROM notebook_flashcards WHERE topicId IN (:topicIds)")
    suspend fun getNotebookFlashcardsForTopicsOnce(topicIds: List<Long>): List<NotebookFlashcardEntity>

    @Query("DELETE FROM notebook_flashcards WHERE id = :id")
    suspend fun deleteNotebookFlashcard(id: Long)

    @Query("DELETE FROM notebook_flashcards WHERE pdfId = :pdfId")
    suspend fun deleteNotebookFlashcardsForPdf(pdfId: Long)

    @Query("SELECT * FROM notebook_flashcards")
    suspend fun getAllNotebookFlashcardsOnce(): List<NotebookFlashcardEntity>

    @Query("DELETE FROM notebook_flashcards WHERE topicId = :topicId AND pdfId IS NOT NULL AND pdfId IN (:orphanPdfIds)")
    suspend fun deleteOrphanFlashcardsForTopic(topicId: Long, orphanPdfIds: List<Long>): Int

    @Query("SELECT COUNT(*) FROM notebook_flashcards WHERE topicId = :topicId")
    suspend fun countNotebookFlashcardsForTopic(topicId: Long): Int

    data class OrphanCleanupSelection(
        val topicId: Long,
        val orphanPdfIds: List<Long>,
        val allowDeleteEmptyAutoTopic: Boolean
    )

    data class OrphanCleanupResult(
        val deletedQuestions: Int,
        val deletedFlashcards: Int,
        val deletedErrors: Int,
        val deletedTopicIds: List<Long>,
        val cleanedPdfIds: Set<Long>
    )

    @Transaction
    suspend fun cleanSelectedPdfLeftovers(selections: List<OrphanCleanupSelection>): OrphanCleanupResult {
        val existingPdfIds = getAllPdfIdsOnce().toSet()
        var deletedQ = 0
        var deletedC = 0
        var deletedE = 0
        val deletedTopicIds = mutableListOf<Long>()
        val cleanedPdfIds = linkedSetOf<Long>()

        for (sel in selections) {
            val safeOrphanIds = sel.orphanPdfIds.distinct().filter { it !in existingPdfIds }
            if (safeOrphanIds.isNotEmpty()) {
                deletedQ += deleteOrphanQuestionsForTopic(sel.topicId, safeOrphanIds)
                deletedC += deleteOrphanFlashcardsForTopic(sel.topicId, safeOrphanIds)
                deletedE += deleteOrphanErrorsForTopic(sel.topicId, safeOrphanIds)
                cleanedPdfIds.addAll(safeOrphanIds)
            }
            if (sel.allowDeleteEmptyAutoTopic) {
                val topic = getTopicById(sel.topicId) ?: continue
                if (topic.name.equals("General", ignoreCase = true)) continue
                if (!topic.description.startsWith(AUTO_TOPIC_DESCRIPTION_PREFIX)) continue
                if (countPdfsForTopic(sel.topicId) > 0) continue
                if (countQuestionsForTopic(sel.topicId) > 0) continue
                if (countNotebookFlashcardsForTopic(sel.topicId) > 0) continue
                if (countErrorsForTopic(sel.topicId) > 0) continue
                deleteTopic(sel.topicId)
                deletedTopicIds.add(sel.topicId)
            }
        }
        return OrphanCleanupResult(
            deletedQuestions = deletedQ,
            deletedFlashcards = deletedC,
            deletedErrors = deletedE,
            deletedTopicIds = deletedTopicIds,
            cleanedPdfIds = cleanedPdfIds
        )
    }

    @Transaction
    suspend fun deletePdfAndOrphans(pdfId: Long): List<Long> {
        val candidateTopicIds = getTopicIdsForPdf(pdfId).distinct()
        deleteQuestionsForPdf(pdfId)
        deleteNotebookFlashcardsForPdf(pdfId)
        deleteErrorsForPdf(pdfId)
        deletePdf(pdfId)

        val deletedTopicIds = mutableListOf<Long>()
        for (topicId in candidateTopicIds) {
            val topic = getTopicById(topicId) ?: continue
            if (topic.name.equals("General", ignoreCase = true)) continue
            if (!topic.description.startsWith(AUTO_TOPIC_DESCRIPTION_PREFIX)) continue
            if (countPdfsForTopic(topicId) > 0) continue
            if (countQuestionsForTopic(topicId) > 0) continue
            if (countNotebookFlashcardsForTopic(topicId) > 0) continue
            if (countErrorsForTopic(topicId) > 0) continue
            deleteTopic(topicId)
            deletedTopicIds.add(topicId)
        }
        return deletedTopicIds
    }

    companion object {
        const val AUTO_TOPIC_DESCRIPTION_PREFIX = "Tema creado automáticamente desde "
    }
}

