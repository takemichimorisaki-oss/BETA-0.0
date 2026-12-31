package com.example.data.local

/**
 * Filtro puro (sin borrado) compartido por Dojo, Dar clase, Examen oral,
 * Tarjetas y Repaso inteligente para excluir restos de PDFs eliminados.
 *
 * Reglas:
 * - Un tema se oculta SOLO si NO es "General", su descripción empieza con
 *   [SenseiDao.AUTO_TOPIC_DESCRIPTION_PREFIX], no tiene ningún PDF existente
 *   vinculado y no tiene preguntas, tarjetas ni errores con pdfId == null.
 * - Un registro (pregunta, tarjeta o error) se excluye si pdfId != null y no
 *   pertenece a ningún PDF existente. Los registros con pdfId == null siempre
 *   se conservan.
 */
object OrphanContentFilter {

    fun isOrphanPdfReference(pdfId: Long?, existingPdfIds: Set<Long>): Boolean =
        pdfId != null && pdfId !in existingPdfIds

    fun filterQuestions(
        questions: List<StudyQuestionEntity>,
        existingPdfIds: Set<Long>
    ): List<StudyQuestionEntity> =
        questions.filterNot { isOrphanPdfReference(it.pdfId, existingPdfIds) }

    fun filterFlashcards(
        flashcards: List<NotebookFlashcardEntity>,
        existingPdfIds: Set<Long>
    ): List<NotebookFlashcardEntity> =
        flashcards.filterNot { isOrphanPdfReference(it.pdfId, existingPdfIds) }

    fun filterErrors(
        errors: List<ErrorHistoryEntity>,
        existingPdfIds: Set<Long>
    ): List<ErrorHistoryEntity> =
        errors.filterNot { isOrphanPdfReference(it.pdfId, existingPdfIds) }

    fun shouldHideTopic(
        topic: TopicEntity,
        linkedExistingPdfTopicIds: Set<Long>,
        manualQuestionTopicIds: Set<Long>,
        manualFlashcardTopicIds: Set<Long>,
        manualErrorTopicIds: Set<Long>
    ): Boolean {
        if (topic.name.equals("General", ignoreCase = true)) return false
        if (!topic.description.startsWith(SenseiDao.AUTO_TOPIC_DESCRIPTION_PREFIX)) return false
        if (topic.id in linkedExistingPdfTopicIds) return false
        if (topic.id in manualQuestionTopicIds) return false
        if (topic.id in manualFlashcardTopicIds) return false
        if (topic.id in manualErrorTopicIds) return false
        return true
    }

    fun filterVisibleTopics(
        topics: List<TopicEntity>,
        existingPdfIds: Set<Long>,
        crossRefs: List<PdfTopicCrossRef>,
        questions: List<StudyQuestionEntity>,
        flashcards: List<NotebookFlashcardEntity>,
        errors: List<ErrorHistoryEntity>
    ): List<TopicEntity> {
        val linkedExistingPdfTopicIds = crossRefs
            .asSequence()
            .filter { it.pdfId in existingPdfIds }
            .map { it.topicId }
            .toSet()
        val manualQuestionTopicIds = questions
            .asSequence()
            .filter { it.pdfId == null }
            .map { it.topicId }
            .toSet()
        val manualFlashcardTopicIds = flashcards
            .asSequence()
            .filter { it.pdfId == null }
            .map { it.topicId }
            .toSet()
        val manualErrorTopicIds = errors
            .asSequence()
            .filter { it.pdfId == null }
            .map { it.topicId }
            .toSet()

        return topics.filterNot { topic ->
            shouldHideTopic(
                topic = topic,
                linkedExistingPdfTopicIds = linkedExistingPdfTopicIds,
                manualQuestionTopicIds = manualQuestionTopicIds,
                manualFlashcardTopicIds = manualFlashcardTopicIds,
                manualErrorTopicIds = manualErrorTopicIds
            )
        }
    }

    data class DeletedPdfTopicLeftoverGroup(
        val topicId: Long,
        val topicName: String,
        val orphanPdfIds: Set<Long>,
        val questionCount: Int,
        val flashcardCount: Int,
        val errorCount: Int,
        val willDeleteAutoTopic: Boolean
    ) {
        val totalRecords: Int get() = questionCount + flashcardCount + errorCount
        val isEmptyAutoTopicOnly: Boolean get() = totalRecords == 0 && willDeleteAutoTopic
    }

    data class DeletedPdfLeftoversReport(
        val groups: List<DeletedPdfTopicLeftoverGroup>,
        val orphanCachePdfIds: Set<Long>
    ) {
        val hasLeftovers: Boolean get() = groups.isNotEmpty() || orphanCachePdfIds.isNotEmpty()
    }

    fun buildCleanupPreview(
        topics: List<TopicEntity>,
        existingPdfIds: Set<Long>,
        crossRefs: List<PdfTopicCrossRef>,
        questions: List<StudyQuestionEntity>,
        flashcards: List<NotebookFlashcardEntity>,
        errors: List<ErrorHistoryEntity>,
        cachedPdfIds: Set<Long> = emptySet()
    ): DeletedPdfLeftoversReport {
        val topicsById = topics.associateBy { it.id }
        val linkedExistingPdfTopicIds = crossRefs
            .asSequence()
            .filter { it.pdfId in existingPdfIds }
            .map { it.topicId }
            .toSet()
        val manualQuestionTopicIds = questions
            .asSequence()
            .filter { it.pdfId == null }
            .map { it.topicId }
            .toSet()
        val manualFlashcardTopicIds = flashcards
            .asSequence()
            .filter { it.pdfId == null }
            .map { it.topicId }
            .toSet()
        val manualErrorTopicIds = errors
            .asSequence()
            .filter { it.pdfId == null }
            .map { it.topicId }
            .toSet()

        val orphanQuestionsByTopic = questions
            .filter { isOrphanPdfReference(it.pdfId, existingPdfIds) }
            .groupBy { it.topicId }
        val orphanFlashcardsByTopic = flashcards
            .filter { isOrphanPdfReference(it.pdfId, existingPdfIds) }
            .groupBy { it.topicId }
        val orphanErrorsByTopic = errors
            .filter { isOrphanPdfReference(it.pdfId, existingPdfIds) }
            .groupBy { it.topicId }

        val eligibleEmptyAutoTopicIds = topics
            .filter { topic ->
                shouldHideTopic(
                    topic = topic,
                    linkedExistingPdfTopicIds = linkedExistingPdfTopicIds,
                    manualQuestionTopicIds = manualQuestionTopicIds,
                    manualFlashcardTopicIds = manualFlashcardTopicIds,
                    manualErrorTopicIds = manualErrorTopicIds
                )
            }
            .map { it.id }
            .toSet()

        val candidateTopicIds = (
            orphanQuestionsByTopic.keys +
                orphanFlashcardsByTopic.keys +
                orphanErrorsByTopic.keys +
                eligibleEmptyAutoTopicIds
            ).toSet()

        val groups = candidateTopicIds.mapNotNull { topicId ->
            val qList = orphanQuestionsByTopic[topicId].orEmpty()
            val cList = orphanFlashcardsByTopic[topicId].orEmpty()
            val eList = orphanErrorsByTopic[topicId].orEmpty()
            val topic = topicsById[topicId]
            val willDeleteTopic = topic != null && topicId in eligibleEmptyAutoTopicIds
            if (qList.isEmpty() && cList.isEmpty() && eList.isEmpty() && !willDeleteTopic) {
                return@mapNotNull null
            }
            val orphanPdfIds = buildSet {
                qList.mapNotNullTo(this) { it.pdfId }
                cList.mapNotNullTo(this) { it.pdfId }
                eList.mapNotNullTo(this) { it.pdfId }
            }
            DeletedPdfTopicLeftoverGroup(
                topicId = topicId,
                topicName = topic?.name ?: "(Tema eliminado #$topicId)",
                orphanPdfIds = orphanPdfIds,
                questionCount = qList.size,
                flashcardCount = cList.size,
                errorCount = eList.size,
                willDeleteAutoTopic = willDeleteTopic
            )
        }.sortedWith(compareByDescending<DeletedPdfTopicLeftoverGroup> { it.totalRecords }.thenBy { it.topicName.lowercase() })

        val orphanCacheIds = cachedPdfIds.filter { it !in existingPdfIds }.toSet()
        return DeletedPdfLeftoversReport(
            groups = groups,
            orphanCachePdfIds = orphanCacheIds
        )
    }
}
