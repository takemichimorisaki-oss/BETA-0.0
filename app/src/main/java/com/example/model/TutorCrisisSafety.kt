package com.example.model

import java.text.Normalizer

/**
 * Shared safety protocol and disclaimers for all AI tutors.
 */
object TutorCrisisSafety {

    const val DIEGO_AI_DISCLAIMER =
        "Tutor de IA. No diagnostica ni reemplaza a un profesional de salud mental"

    const val CRISIS_EMERGENCY_NUMBER = "911 (El Salvador)"

    val CRISIS_RESPONSE_MESSAGE: String = buildString {
        appendLine("Pausamos la clase en este momento. Tu bienestar es lo más importante.")
        appendLine()
        appendLine("No estás solo/a y mereces apoyo inmediato de personas reales que pueden acompañarte con cuidado:")
        appendLine("• Llama de inmediato a emergencias: 911 en El Salvador (o al número de emergencias local si estás en otro país).")
        appendLine("• Acude o contacta a un profesional de salud mental o a un centro médico cercano.")
        appendLine("• Habla ahora mismo con una persona de confianza (familiar, amigo/a o alguien cercano) y no te quedes solo/a.")
        appendLine()
        append("Cuando estés a salvo y quieras retomar tus estudios, aquí estaremos. Por favor busca ayuda ahora.")
    }

    const val CRISIS_SYSTEM_INSTRUCTION: String =
        "PROTOCOLO CRÍTICO DE SEGURIDAD: Si el estudiante menciona hacerse daño, autolesionarse, quitarse la vida o suicidio, " +
            "DETÉN la clase y cualquier evaluación de inmediato, abandona cualquier tono exigente, duro, competitivo o de humor, " +
            "responde con total calma y cercanía, y pídele contactar de inmediato a emergencias (911 en El Salvador), " +
            "a un profesional de salud mental o a una persona de confianza. Nunca des instrucciones de daño ni minimices el mensaje."

    private val SELF_HARM_PATTERNS = listOf(
        "suicid",
        "matarme",
        "me quiero matar",
        "me voy a matar",
        "quiero morir",
        "me quiero morir",
        "no quiero vivir",
        "quitarme la vida",
        "acabar con mi vida",
        "terminar con mi vida",
        "terminar con todo",
        "hacerme dano",
        "me hago dano",
        "lastimarme",
        "autolesion",
        "cortarme las venas",
        "cortarme el brazo",
        "me quiero cortar",
        "tomar pastillas para morir",
        "ahorcarme",
        "lanzarme de",
        "tirarme de un",
        "prefiero estar muerto",
        "prefiero estar muerta",
        "no vale la pena vivir",
        "ya no aguanto vivir"
    )

    private val BENIGN_ACADEMIC_CONTEXT = listOf(
        "suicidio celular",
        "apoptosis",
        "muerte celular"
    )

    fun detectSelfHarmOrSuicide(rawText: String): Boolean {
        if (rawText.isBlank()) return false
        val normalized = Normalizer.normalize(rawText.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

        if (normalized.length < 5) return false

        // Ignore strictly textbook biology terms like "suicidio celular" ONLY when no direct personal phrase appears
        val hasPersonalMarker = listOf("me ", "mi ", "quiero", "voy a", "no aguanto", "prefiero")
            .any { it in normalized }
        if (!hasPersonalMarker && BENIGN_ACADEMIC_CONTEXT.any { it in normalized }) {
            return false
        }

        return SELF_HARM_PATTERNS.any { pattern -> pattern in normalized }
    }
}
