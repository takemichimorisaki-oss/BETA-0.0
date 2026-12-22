package com.example.voice.supertonic

import com.example.model.AiPersonality

/**
 * Configuración oficial de Supertonic 3 (ONNX Runtime local).
 * Repositorio de código de referencia: https://github.com/supertone-inc/supertonic (ejemplo java/)
 * Repositorio oficial de modelos: https://huggingface.co/Supertone/supertonic-3
 *
 * Los modelos NO van incluidos en el APK ni en GitHub: se descargan una vez en filesDir/supertonic3/.
 */
object SupertonicConfig {
    const val MODEL_REPO_BASE_URL = "https://huggingface.co/Supertone/supertonic-3/resolve/main/"
    const val MODELS_DIR_NAME = "supertonic3"
    const val PREFS_NAME = "supertonic_reader_prefs"
    const val KEY_AUTO_READ_ENABLED = "auto_read_enabled"
    const val DEFAULT_LANG = "es"
    const val DEFAULT_TOTAL_STEPS = 5
    const val DEFAULT_SPEED = 1.0f
    const val MAX_CHUNK_CHARS = 300
    const val SILENCE_BETWEEN_CHUNKS_SEC = 0.25f

    data class ModelAsset(
        val relativePath: String,
        val approxBytes: Long,
        val label: String
    ) {
        val downloadUrl: String get() = "$MODEL_REPO_BASE_URL$relativePath"
    }

    data class VoiceStyleSpec(
        val styleId: String,
        val relativePath: String,
        val isFemale: Boolean,
        val displayLabel: String
    )

    /** Voces distintas en español para los 6 tutores (3 femeninas, 3 masculinas). */
    fun voiceForTutor(personality: AiPersonality): VoiceStyleSpec = when (personality) {
        // Masculinas
        AiPersonality.STRICT_DRILL -> VoiceStyleSpec(
            styleId = "M1",
            relativePath = "voice_styles/M1.json",
            isFemale = false,
            displayLabel = "Voz masculina M1 (Dr. Toshiro Nakamura)"
        )
        AiPersonality.OPTIMISTIC_COACH -> VoiceStyleSpec(
            styleId = "M2",
            relativePath = "voice_styles/M2.json",
            isFemale = false,
            displayLabel = "Voz masculina M2 (Dr. Marco Rivas)"
        )
        AiPersonality.KIND_PSYCHOLOGIST -> VoiceStyleSpec(
            styleId = "M3",
            relativePath = "voice_styles/M3.json",
            isFemale = false,
            displayLabel = "Voz masculina M3 (Psic. Diego Fuentes)"
        )
        // Femeninas
        AiPersonality.CALM_MENTOR -> VoiceStyleSpec(
            styleId = "F1",
            relativePath = "voice_styles/F1.json",
            isFemale = true,
            displayLabel = "Voz femenina F1 (Dra. Sofía Méndez)"
        )
        AiPersonality.CLINICAL_CASES -> VoiceStyleSpec(
            styleId = "F2",
            relativePath = "voice_styles/F2.json",
            isFemale = true,
            displayLabel = "Voz femenina F2 (Dra. Valeria Castellanos)"
        )
        AiPersonality.COMPETITIVE_COACH -> VoiceStyleSpec(
            styleId = "F3",
            relativePath = "voice_styles/F3.json",
            isFemale = true,
            displayLabel = "Voz femenina F3 (Dra. Camila Herrera)"
        )
    }

    /** Archivos exactos publicados en huggingface.co/Supertone/supertonic-3. */
    val REQUIRED_ASSETS: List<ModelAsset> = listOf(
        ModelAsset("onnx/tts.json", 8_500L, "Configuración (tts.json)"),
        ModelAsset("onnx/unicode_indexer.json", 278_000L, "Índice Unicode"),
        ModelAsset("onnx/duration_predictor.onnx", 3_700_000L, "Predictor de duración"),
        ModelAsset("onnx/text_encoder.onnx", 36_400_000L, "Codificador de texto"),
        ModelAsset("onnx/vector_estimator.onnx", 257_000_000L, "Estimador de voz"),
        ModelAsset("onnx/vocoder.onnx", 101_000_000L, "Vocoder de audio"),
        ModelAsset("voice_styles/M1.json", 291_000L, "Voz Dr. Toshiro (M1)"),
        ModelAsset("voice_styles/M2.json", 291_000L, "Voz Dr. Marco (M2)"),
        ModelAsset("voice_styles/M3.json", 291_000L, "Voz Psic. Diego (M3)"),
        ModelAsset("voice_styles/F1.json", 291_000L, "Voz Dra. Sofía (F1)"),
        ModelAsset("voice_styles/F2.json", 291_000L, "Voz Dra. Valeria (F2)"),
        ModelAsset("voice_styles/F3.json", 291_000L, "Voz Dra. Camila (F3)")
    )

    val TOTAL_APPROX_BYTES: Long = REQUIRED_ASSETS.sumOf { it.approxBytes }
    val TOTAL_APPROX_MB: Int = ((TOTAL_APPROX_BYTES / (1024L * 1024L))).toInt().coerceAtLeast(1)
}
