package com.example.data.tts

import com.example.model.TtsGender
import com.example.model.TtsVoiceProfile
import java.util.Locale

data class NeuralVoiceCatalogItem(
    val id: String,
    val archiveId: String,
    val displayName: String,
    val gender: TtsGender,
    val country: String,
    val localeTag: String,
    val qualityLabel: String,
    val sampleRateHz: Int,
    val speakerId: Int,
    val sizeBytes: Long,
    val downloadUrl: String,
    val modelFileName: String,
    val license: String,
    val attribution: String,
    val sourceNote: String
) {
    val sizeFormatted: String
        get() = NeuralVoiceCatalog.formatSizeMb(sizeBytes)
}

data class VoiceCreditEntry(
    val title: String,
    val detail: String,
    val license: String,
    val url: String
)

object NeuralVoiceCatalog {

    private const val BASE_RELEASE_URL =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models"

    /**
     * Only verified Piper Spanish models hosted on k2-fsa/sherpa-onnx tts-models (HTTP 200),
     * with confirmed speaker genders from official MODEL_CARD / voices.json / dataset READMEs.
     * Note: es_MX-claude-high is intentionally excluded because its gender could not be
     * verified conclusively from its official metadata.
     */
    val voices: List<NeuralVoiceCatalogItem> = listOf(
        NeuralVoiceCatalogItem(
            id = "es_MX-ald-medium",
            archiveId = "vits-piper-es_MX-ald-medium",
            displayName = "Aldo",
            gender = TtsGender.MALE,
            country = "México",
            localeTag = "es-MX",
            qualityLabel = "Media (22 kHz)",
            sampleRateHz = 22_050,
            speakerId = 0,
            sizeBytes = 67_196_497L,
            downloadUrl = "$BASE_RELEASE_URL/vits-piper-es_MX-ald-medium.tar.bz2",
            modelFileName = "es_MX-ald-medium.onnx",
            license = "Unlicense (Dominio público)",
            attribution = "Piper Spanish es_MX-ald-medium (Speaker: Aldo) — empaquetado por k2-fsa/sherpa-onnx",
            sourceNote = "Dataset mexicano (rmcpantoja / Aldo)"
        ),
        NeuralVoiceCatalogItem(
            id = "es_ES-davefx-medium",
            archiveId = "vits-piper-es_ES-davefx-medium",
            displayName = "Davefx (David)",
            gender = TtsGender.MALE,
            country = "España",
            localeTag = "es-ES",
            qualityLabel = "Media (22 kHz)",
            sampleRateHz = 22_050,
            speakerId = 0,
            sizeBytes = 67_184_952L,
            downloadUrl = "$BASE_RELEASE_URL/vits-piper-es_ES-davefx-medium.tar.bz2",
            modelFileName = "es_ES-davefx-medium.onnx",
            license = "CC0 1.0 (Dominio público)",
            attribution = "Piper Spanish es_ES-davefx-medium (David) — empaquetado por k2-fsa/sherpa-onnx",
            sourceNote = "Dataset español OHF-Voice / davefx"
        ),
        NeuralVoiceCatalogItem(
            id = "es_ES-carlfm-x_low",
            archiveId = "vits-piper-es_ES-carlfm-x_low",
            displayName = "Carlfm (Carlos)",
            gender = TtsGender.MALE,
            country = "España",
            localeTag = "es-ES",
            qualityLabel = "Ligera (16 kHz)",
            sampleRateHz = 16_000,
            speakerId = 0,
            sizeBytes = 26_520_563L,
            downloadUrl = "$BASE_RELEASE_URL/vits-piper-es_ES-carlfm-x_low.tar.bz2",
            modelFileName = "es_ES-carlfm-x_low.onnx",
            license = "Dominio público",
            attribution = "Piper Spanish es_ES-carlfm-x_low (Carlos) — empaquetado por k2-fsa/sherpa-onnx",
            sourceNote = "Voz ligera rápida para dispositivos con poco espacio"
        ),
        NeuralVoiceCatalogItem(
            id = "es_ES-sharvard-medium-m",
            archiveId = "vits-piper-es_ES-sharvard-medium",
            displayName = "Sharvard Masculina",
            gender = TtsGender.MALE,
            country = "España",
            localeTag = "es-ES",
            qualityLabel = "Media (22 kHz)",
            sampleRateHz = 22_050,
            speakerId = 0,
            sizeBytes = 80_318_184L,
            downloadUrl = "$BASE_RELEASE_URL/vits-piper-es_ES-sharvard-medium.tar.bz2",
            modelFileName = "es_ES-sharvard-medium.onnx",
            license = "CC BY 3.0",
            attribution = "SHARVARD Corpus (University of Edinburgh, speaker M=0) vía Piper / k2-fsa/sherpa-onnx",
            sourceNote = "Comparte paquete con Sharvard Femenina (2 locutores)"
        ),
        NeuralVoiceCatalogItem(
            id = "es_ES-sharvard-medium-f",
            archiveId = "vits-piper-es_ES-sharvard-medium",
            displayName = "Sharvard Femenina",
            gender = TtsGender.FEMALE,
            country = "España",
            localeTag = "es-ES",
            qualityLabel = "Media (22 kHz)",
            sampleRateHz = 22_050,
            speakerId = 1,
            sizeBytes = 80_318_184L,
            downloadUrl = "$BASE_RELEASE_URL/vits-piper-es_ES-sharvard-medium.tar.bz2",
            modelFileName = "es_ES-sharvard-medium.onnx",
            license = "CC BY 3.0",
            attribution = "SHARVARD Corpus (University of Edinburgh, speaker F=1) vía Piper / k2-fsa/sherpa-onnx",
            sourceNote = "Comparte paquete con Sharvard Masculina (2 locutores)"
        ),
        NeuralVoiceCatalogItem(
            id = "es_AR-daniela-high",
            archiveId = "vits-piper-es_AR-daniela-high",
            displayName = "Daniela",
            gender = TtsGender.FEMALE,
            country = "Argentina",
            localeTag = "es-AR",
            qualityLabel = "Alta (22 kHz)",
            sampleRateHz = 22_050,
            speakerId = 0,
            sizeBytes = 115_562_134L,
            downloadUrl = "$BASE_RELEASE_URL/vits-piper-es_AR-daniela-high.tar.bz2",
            modelFileName = "es_AR-daniela-high.onnx",
            license = "CC BY-SA 4.0",
            attribution = "Piper Spanish es_AR-daniela-high (OpenSLR 61, Argentina) — empaquetado por k2-fsa/sherpa-onnx",
            sourceNote = "Alta calidad en español rioplatense"
        )
    )

    fun findById(id: String?): NeuralVoiceCatalogItem? {
        if (id.isNullOrBlank()) return null
        return voices.firstOrNull { it.id == id }
    }

    fun voicesForGender(gender: TtsGender): List<NeuralVoiceCatalogItem> =
        voices.filter { it.gender == gender }

    fun voicesForTutor(profile: TtsVoiceProfile): List<NeuralVoiceCatalogItem> =
        voicesForGender(profile.gender)

    fun voicesSharingArchive(archiveId: String): List<NeuralVoiceCatalogItem> =
        voices.filter { it.archiveId == archiveId }

    /**
     * Hard gender wall:
     * - Toshiro (STRICT_TUTOR) and Marco (RAPID_COACH) ONLY allow MALE voices.
     * - Sofi (ANALYTIC_REVIEWER) ONLY allows FEMALE voices.
     * Empty/blank voiceId is always allowed (means Android system TextToSpeech fallback).
     */
    fun isAllowedForTutor(profile: TtsVoiceProfile, voiceId: String?): Boolean {
        if (voiceId.isNullOrBlank()) return true
        val voice = findById(voiceId) ?: return false
        return voice.gender == profile.gender
    }

    fun validateAssignment(profile: TtsVoiceProfile, voiceId: String?): Result<NeuralVoiceCatalogItem?> {
        if (voiceId.isNullOrBlank()) return Result.success(null)
        val voice = findById(voiceId)
            ?: return Result.failure(IllegalArgumentException("La voz '$voiceId' no existe en el catálogo verificado."))
        if (voice.gender != profile.gender) {
            return Result.failure(
                IllegalArgumentException(
                    "Pared de género: ${profile.characterName} solo acepta voces ${profile.gender.label.lowercase(Locale.ROOT)}s. " +
                        "No se puede asignar '${voice.displayName}' (${voice.gender.label})."
                )
            )
        }
        return Result.success(voice)
    }

    fun formatSizeMb(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.1f MB", mb)
    }

    fun creditsSummary(): List<VoiceCreditEntry> = listOf(
        VoiceCreditEntry(
            title = "Motor sherpa-onnx (v1.12.15)",
            detail = "Inferencia local ONNX de texto a voz en dispositivo, sin cuota ni servidor.",
            license = "Apache-2.0",
            url = "https://github.com/k2-fsa/sherpa-onnx"
        ),
        VoiceCreditEntry(
            title = "Piper TTS (rhasspy/piper)",
            detail = "Arquitectura VITS y modelos de voz neurales en español exportados para sherpa-onnx.",
            license = "MIT",
            url = "https://github.com/rhasspy/piper"
        ),
        VoiceCreditEntry(
            title = "Aldo — es_MX-ald-medium (México, Masculina)",
            detail = "Voz española de México basada en el corpus Aldo (rmcpantoja).",
            license = "Unlicense (Dominio público)",
            url = "$BASE_RELEASE_URL/vits-piper-es_MX-ald-medium.tar.bz2"
        ),
        VoiceCreditEntry(
            title = "Davefx — es_ES-davefx-medium (España, Masculina)",
            detail = "Voz española de España (David / OHF-Voice).",
            license = "CC0 1.0 (Dominio público)",
            url = "$BASE_RELEASE_URL/vits-piper-es_ES-davefx-medium.tar.bz2"
        ),
        VoiceCreditEntry(
            title = "Carlfm — es_ES-carlfm-x_low (España, Masculina)",
            detail = "Voz ligera en español de España (Carlos).",
            license = "Dominio público",
            url = "$BASE_RELEASE_URL/vits-piper-es_ES-carlfm-x_low.tar.bz2"
        ),
        VoiceCreditEntry(
            title = "SHARVARD — es_ES-sharvard-medium (España, M y F)",
            detail = "Corpus SHARVARD (University of Edinburgh). Locutores 0 (Masculina) y 1 (Femenina).",
            license = "CC BY 3.0",
            url = "https://datashare.ed.ac.uk/handle/10283/574"
        ),
        VoiceCreditEntry(
            title = "Daniela — es_AR-daniela-high (Argentina, Femenina)",
            detail = "Voz femenina de alta calidad en español de Argentina basada en OpenSLR 61.",
            license = "CC BY-SA 4.0",
            url = "https://www.openslr.org/61/"
        )
    )
}
