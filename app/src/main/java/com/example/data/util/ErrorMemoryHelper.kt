package com.example.data.util

import com.example.data.local.ErrorHistoryEntity
import com.example.data.local.StudyQuestionEntity
import com.example.model.AiPersonality

/**
 * Helper compartido por los 6 tutores para leer el historial de errores local (error_history)
 * filtrado estrictamente por el/los tema(s) actual(es), sin borrar ni alterar datos existentes.
 */
object ErrorMemoryHelper {

    fun filterUnresolvedForTopics(
        allErrors: List<ErrorHistoryEntity>,
        topicIds: Set<Long>,
        maxCount: Int = 6
    ): List<ErrorHistoryEntity> {
        if (topicIds.isEmpty()) return emptyList()
        return allErrors
            .asSequence()
            .filter { !it.resolved && it.topicId in topicIds }
            .sortedByDescending { it.timestamp }
            .take(maxCount)
            .toList()
    }

    /**
     * Resumen compacto para enviar a la IA: incluye SOLO errores no resueltos del tema actual,
     * compartidos entre todos los tutores sin importar quién los registró.
     */
    fun formatTopicErrorsForAi(
        errors: List<ErrorHistoryEntity>,
        maxCount: Int = 5
    ): String {
        val selected = errors.filter { !it.resolved }.sortedByDescending { it.timestamp }.take(maxCount)
        if (selected.isEmpty()) return ""
        return buildString {
            appendLine("HISTORIAL DE ERRORES PENDIENTES DEL ESTUDIANTE EN ESTE TEMA (compartido entre todos los tutores):")
            selected.forEachIndexed { idx, e ->
                val wrongAns = e.userAnswer.trim().replace("\n", " ").take(140).ifBlank { "(sin respuesta)" }
                val issue = e.whatIsWrong.trim().replace("\n", " ").take(160).ifBlank { e.whyIsWrong.take(160) }
                val fix = e.howToFix.trim().replace("\n", " ").take(160)
                val qText = e.questionText.trim().replace("\n", " ").take(140)
                append("${idx + 1}. [${e.topicName}] Pregunta: \"$qText\" | ")
                append("Respuesta mala previa: \"$wrongAns\" | ")
                append("Error: $issue")
                if (fix.isNotBlank()) append(" | Corrección esperada: $fix")
                appendLine()
            }
            append(
                "INSTRUCCIÓN: Si vas a repasar o corregir este punto, recuerda con tu propia personalidad e intensidad " +
                    "(Psicólogo Diego siempre con amabilidad y sin groserías) el error previo del estudiante. " +
                    "Si el estudiante ahora responde bien, felicítalo y menciona qué corrigió respecto a su error anterior."
            )
        }.trim()
    }

    fun findMatchingUnresolvedErrors(
        allErrors: List<ErrorHistoryEntity>,
        topicId: Long,
        questionId: Long?,
        questionText: String,
        keyConcept: String = "",
        explicitErrorId: Long? = null
    ): List<ErrorHistoryEntity> {
        val normalizedQ = normalizeForMatch(questionText)
        val normalizedConcept = normalizeForMatch(keyConcept)
        val qTokens = significantTokens(questionText)

        return allErrors.filter { e ->
            if (e.resolved) return@filter false
            if (explicitErrorId != null && e.id == explicitErrorId) return@filter true
            if (e.topicId != topicId) return@filter false
            if (questionId != null && questionId > 0L && e.questionId == questionId) return@filter true

            val errQ = normalizeForMatch(e.questionText)
            if (normalizedQ.isNotBlank() && errQ.isNotBlank()) {
                if (errQ == normalizedQ) return@filter true
                if (normalizedQ.length >= 18 && errQ.contains(normalizedQ)) return@filter true
                if (errQ.length >= 18 && normalizedQ.contains(errQ)) return@filter true
            }
            if (qTokens.size >= 3) {
                val errTokens = significantTokens(e.questionText + " " + e.whatIsWrong)
                val overlap = qTokens.count { it in errTokens }
                if (overlap.toFloat() / qTokens.size.coerceAtLeast(1) >= 0.6f) return@filter true
            }
            normalizedConcept.length >= 6 &&
                errQ.contains(normalizedConcept) &&
                e.questionText.startsWith("Recuerdo activo", ignoreCase = true)
        }.distinctBy { it.id }
    }

    fun findMatchingUnresolvedErrorsForQuestion(
        allErrors: List<ErrorHistoryEntity>,
        question: StudyQuestionEntity,
        explicitErrorId: Long? = null
    ): List<ErrorHistoryEntity> = findMatchingUnresolvedErrors(
        allErrors = allErrors,
        topicId = question.topicId,
        questionId = question.id.takeIf { it > 0L },
        questionText = question.questionText,
        keyConcept = question.keyConcept,
        explicitErrorId = explicitErrorId
    )

    fun buildPreReviewReminder(
        entry: ErrorHistoryEntity,
        personality: AiPersonality,
        profanityIntensity: Int
    ): String {
        val level = profanityIntensity.coerceIn(1, 3)
        val wrongAnswer = entry.userAnswer.trim().replace("\n", " ").take(110).ifBlank { "una respuesta incompleta" }
        val topicLabel = entry.topicName.ifBlank { "este tema" }
        val issue = entry.whatIsWrong.trim().replace("\n", " ").take(120)
        val detail = if (issue.isNotBlank()) " ($issue)" else ""

        return when (personality) {
            AiPersonality.STRICT_DRILL -> when (level) {
                3 -> "${personality.characterName}: Antes de empezar, no te hagas pendejo: en $topicLabel ya la regaste diciendo «$wrongAnswer»$detail. A ver si esta vez sí piensas antes de contestar."
                2 -> "${personality.characterName}: Ojo antes de repasar: en $topicLabel ya fallaste con «$wrongAnswer»$detail. Espero rigor real esta vez, sin excusas."
                else -> "${personality.characterName}: Buen arranque, pero sin rodeos: en $topicLabel quedó pendiente el fallo «$wrongAnswer»$detail. Hoy lo dejamos firme."
            }
            AiPersonality.CALM_MENTOR ->
                "${personality.characterName}: Antes de repasar, recordemos con calma tu punto pendiente en $topicLabel: antes respondiste «$wrongAnswer»$detail. Hoy lo revisamos paso a paso y te va a salir mucho mejor."
            AiPersonality.OPTIMISTIC_COACH ->
                "${personality.characterName}: ¡Ojo clínico a la memoria! En $topicLabel antes se nos escapó con «$wrongAnswer»$detail. Hoy lo atrapamos con un buen truco para que no se vuelva a ir."
            AiPersonality.CLINICAL_CASES ->
                "${personality.characterName}: Antes de pasar visita en $topicLabel: quedó pendiente el fallo «$wrongAnswer»$detail. Pensemos como si fuera un caso clínico para corregirlo con seguridad."
            AiPersonality.COMPETITIVE_COACH ->
                "${personality.characterName}: ¡Oportunidad de revancha en $topicLabel! Tu último fallo fue «$wrongAnswer»$detail. Esta vez vamos por el detalle exacto y a romper tu marca."
            AiPersonality.KIND_PSYCHOLOGIST ->
                "${personality.characterName}: Con toda amabilidad, antes de empezar recordemos que en $topicLabel quedó pendiente cuando respondiste «$wrongAnswer»$detail. No pasa nada, equivocarse ayuda a aprender; vamos con calma y sin presión."
        }
    }

    fun buildErrorOvercomeMessage(
        entry: ErrorHistoryEntity,
        personality: AiPersonality,
        profanityIntensity: Int,
        newCorrectAnswer: String
    ): String {
        val level = profanityIntensity.coerceIn(1, 3)
        val oldWrong = entry.userAnswer.trim().replace("\n", " ").take(90).ifBlank { "tu respuesta anterior" }
        val newAns = newCorrectAnswer.trim().replace("\n", " ").take(90)
        val fixDetail = if (newAns.isNotBlank()) {
            "cambiaste «$oldWrong» por «$newAns»"
        } else {
            "corregiste el fallo de «$oldWrong»"
        }

        val core = when (personality) {
            AiPersonality.STRICT_DRILL -> when (level) {
                3 -> "¡Por fin! Dejaste de cagarla ahí: $fixDetail. Bien hecho, ese sí es el nivel."
                2 -> "Bien hecho. Corregiste con rigor: $fixDetail. Mantén ese estándar."
                else -> "¡Muy bien! Lo sacaste firme: $fixDetail. Así se domina el tema."
            }
            AiPersonality.CALM_MENTOR ->
                "¡Te felicito! Lo lograste paso a paso: $fixDetail."
            AiPersonality.OPTIMISTIC_COACH ->
                "¡Golazo a la memoria! Ya te la aprendiste: $fixDetail."
            AiPersonality.CLINICAL_CASES ->
                "¡Excelente criterio clínico! Resolviste el error previo: $fixDetail."
            AiPersonality.COMPETITIVE_COACH ->
                "¡Revancha ganada! Superaste tu marca y puliste el detalle: $fixDetail."
            AiPersonality.KIND_PSYCHOLOGIST ->
                "¡Qué gran avance, te felicito! Con calma y constancia $fixDetail. Date un momento para reconocerlo."
        }
        return "$core Error marcado como superado."
    }

    private fun normalizeForMatch(text: String): String = text
        .lowercase()
        .replace(Regex("[^a-záéíóúñü0-9\\s]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun significantTokens(text: String): Set<String> = normalizeForMatch(text)
        .split(" ")
        .filter { it.length >= 5 }
        .toSet()
}
