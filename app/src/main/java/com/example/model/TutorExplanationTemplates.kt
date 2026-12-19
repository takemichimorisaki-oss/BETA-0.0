package com.example.model

import com.example.data.local.StudyQuestionEntity
import com.example.data.pdf.PdfGroundingValidator

data class LocalMiniChallenge(
    val prompt: String,
    val expectedAnswer: String
)

/**
 * Local zero-quota templates for Infinite Exam explanations in each tutor's voice,
 * answer checking for MC / TRUE_FALSE / FILL_BLANK / CLINICAL_CASE, and mini-challenges.
 */
object TutorExplanationTemplates {

    fun questionTypeLabel(type: String): String = when (type.uppercase()) {
        "MULTIPLE_CHOICE" -> "Opción múltiple"
        "TRUE_FALSE" -> "Verdadero / Falso"
        "FILL_BLANK" -> "Completar"
        "CLINICAL_CASE" -> "Caso clínico"
        else -> "Recuerdo activo"
    }

    fun evaluateExamAnswerLocally(
        question: StudyQuestionEntity,
        userAnswer: String,
        personality: AiPersonality,
        profanityIntensity: Int
    ): EvaluationFeedback {
        val cleanUser = userAnswer.trim()
        val cleanExpected = question.correctAnswer.trim()
        val isCorrect = isAnswerMatch(question.questionType, cleanUser, cleanExpected)
        val isPartial = !isCorrect && isPartialMatch(question.questionType, cleanUser, cleanExpected)

        val effectiveLevel = profanityIntensity.coerceIn(1, 3)
        val pageLabel = when {
            question.sourcePage != null && question.sourcePage > 0 -> "Pág. ${question.sourcePage}"
            question.sourceHint.isNotBlank() -> question.sourceHint
            else -> "tu PDF"
        }

        val baseExplanation = question.explanation.trim().ifBlank {
            "Según $pageLabel, la respuesta precisa para ${question.keyConcept} es: $cleanExpected."
        }

        val senseiComment = when (personality) {
            AiPersonality.STRICT_DRILL -> if (isCorrect) {
                when (effectiveLevel) {
                    3 -> "Toshiro: Así se contesta, carajo. Respuesta firme y basada en el PDF. Mantén ese nivel."
                    2 -> "Toshiro: Bien. Correcto y sin adivinar; sigue así."
                    else -> "Toshiro: Correcto. Precisión adecuada; continúa."
                }
            } else {
                when (effectiveLevel) {
                    3 -> "Toshiro: Qué mierda de fallo, no mames. Respondiste '$cleanUser' sin revisar bien el concepto. Déjate de pendejadas y grábate la explicación real:"
                    2 -> "Toshiro: Qué cagada de error. '$cleanUser' no cuadra con tu material. Pon atención y corrígelo ahora:"
                    else -> "Toshiro: Incorrecto. '$cleanUser' no corresponde a lo establecido en $pageLabel. Revisa la corrección con rigor:"
                }
            }
            AiPersonality.CALM_MENTOR -> if (isCorrect) {
                "Sofi: ¡Excelente trabajo! Dominaste ${question.keyConcept} con seguridad."
            } else {
                "Sofi: No pasa nada, vamos paso a paso para aclarar este punto de $pageLabel y que te quede bien firme."
            }
            AiPersonality.OPTIMISTIC_COACH -> if (isCorrect) {
                "Marco: ¡Muy bien hecho! Vas sumando aciertos con calma y buena base."
            } else {
                "Marco: ¡Ánimo! Fue un buen intento. Lo vemos desde otro ángulo para que en la próxima salga solo."
            }
        }

        val whatIsWrong = when {
            isCorrect -> "Respuesta correcta."
            isPartial -> "Te acercaste, pero '$cleanUser' quedó incompleto frente a '$cleanExpected'."
            else -> "Respondiste '$cleanUser', pero la respuesta correcta en $pageLabel es '$cleanExpected'."
        }

        val whyIsWrong = when (personality) {
            AiPersonality.STRICT_DRILL -> baseExplanation
            AiPersonality.CALM_MENTOR -> "Paso a paso: $baseExplanation"
            AiPersonality.OPTIMISTIC_COACH -> "En pocas palabras: $baseExplanation"
        }

        val challenge = resolveMiniChallenge(question)

        return EvaluationFeedback(
            isCorrect = isCorrect,
            isPartial = isPartial,
            scorePercent = when {
                isCorrect -> 100
                isPartial -> 55
                else -> 0
            },
            whatIsWrong = whatIsWrong,
            whyIsWrong = whyIsWrong,
            howToFix = "Según $pageLabel: $cleanExpected",
            followUpQuestion = challenge.prompt,
            senseiComment = senseiComment,
            usedOfflineFallback = true
        )
    }

    fun isAnswerMatch(questionType: String, userAnswer: String, expectedAnswer: String): Boolean {
        val u = PdfGroundingValidator.normalize(userAnswer)
        val e = PdfGroundingValidator.normalize(expectedAnswer)
        if (u.isBlank() || e.isBlank()) return false
        if (u == e) return true

        return when (questionType.uppercase()) {
            "TRUE_FALSE" -> {
                val uTrue = u.startsWith("v") || u == "true" || u == "si"
                val uFalse = u.startsWith("f") || u == "false" || u == "no"
                val eTrue = e.startsWith("v") || e == "true"
                val eFalse = e.startsWith("f") || e == "false"
                (uTrue && eTrue) || (uFalse && eFalse)
            }
            "FILL_BLANK" -> {
                u == e ||
                    (u.length >= 4 && (u in e || e in u)) ||
                    tokenOverlap(u, e) >= 0.75
            }
            else -> {
                // MULTIPLE_CHOICE / CLINICAL_CASE
                u == e || (e.length >= 6 && u == e.take(u.length) && u.length >= (e.length * 0.85))
            }
        }
    }

    private fun isPartialMatch(questionType: String, userAnswer: String, expectedAnswer: String): Boolean {
        if (questionType.uppercase() != "FILL_BLANK") return false
        val u = PdfGroundingValidator.normalize(userAnswer)
        val e = PdfGroundingValidator.normalize(expectedAnswer)
        if (u.length < 3 || e.length < 3) return false
        return tokenOverlap(u, e) >= 0.45
    }

    private fun tokenOverlap(a: String, b: String): Double {
        val ta = a.split(" ").filter { it.length >= 3 }.toSet()
        val tb = b.split(" ").filter { it.length >= 3 }.toSet()
        if (tb.isEmpty()) return 0.0
        val matched = tb.count { it in ta }
        return matched.toDouble() / tb.size.toDouble()
    }

    /**
     * Returns the question's stored fill-in-the-blank mini-challenge or derives one locally
     * from its explanation / correctAnswer with zero AI calls.
     */
    fun resolveMiniChallenge(question: StudyQuestionEntity): LocalMiniChallenge {
        if (question.miniChallengePrompt.isNotBlank() && question.miniChallengeAnswer.isNotBlank()) {
            return LocalMiniChallenge(
                prompt = question.miniChallengePrompt.trim(),
                expectedAnswer = question.miniChallengeAnswer.trim()
            )
        }
        val source = question.explanation.ifBlank { question.correctAnswer }
            .replace("\n", " ")
            .trim()
        val targetWords = source
            .split(Regex("\\s+"))
            .map { it.trim(',', '.', ';', ':', '(', ')', '"', '\'', '¿', '?', '¡', '!') }
            .filter { it.length >= 5 }
        val chosen = targetWords.firstOrNull { w ->
            PdfGroundingValidator.normalize(w) !in setOf("segun", "porque", "cuando", "donde", "sobre", "entre", "desde", "hasta")
        } ?: question.keyConcept.split(" ").firstOrNull { it.length >= 4 } ?: question.correctAnswer.take(18)

        val prompt = if (chosen.length >= 4 && source.contains(chosen, ignoreCase = true) && source.length >= 25) {
            "Completa el espacio: ${source.replaceFirst(Regex(Regex.escape(chosen), RegexOption.IGNORE_CASE), "_____").take(170)}"
        } else {
            "Completa el término clave de esta pregunta: _____"
        }
        return LocalMiniChallenge(
            prompt = prompt,
            expectedAnswer = chosen.trim()
        )
    }

    fun checkMiniChallengeAnswer(userInput: String, expectedAnswer: String): Pair<Boolean, String> {
        val u = PdfGroundingValidator.normalize(userInput)
        val e = PdfGroundingValidator.normalize(expectedAnswer)
        if (u.isBlank()) return false to "Escribe una palabra o pulsa \"Saltar desafío\"."
        val ok = u == e || (u.length >= 4 && (u in e || e in u)) || tokenOverlap(u, e) >= 0.7
        return if (ok) {
            true to "¡Exacto! Mini-desafío completado (\"$expectedAnswer\")."
        } else {
            false to "Casi: la palabra clave era \"$expectedAnswer\". Puedes continuar."
        }
    }
}
