package com.example.data.tts

import com.example.data.local.TutorVoiceSettings
import com.example.data.local.UserStudyPreferences
import com.example.model.TtsGender
import com.example.model.TtsVoiceProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NeuralVoiceAndPreprocessorTest {

    @Test
    fun genderWallBlocksWrongGenderAssignmentsForAllTutors() {
        val maleVoices = NeuralVoiceCatalog.voicesForGender(TtsGender.MALE)
        val femaleVoices = NeuralVoiceCatalog.voicesForGender(TtsGender.FEMALE)

        assertTrue(maleVoices.isNotEmpty())
        assertTrue(femaleVoices.isNotEmpty())

        // Toshiro & Marco accept ONLY MALE voices
        listOf(TtsVoiceProfile.STRICT_TUTOR, TtsVoiceProfile.RAPID_COACH).forEach { maleTutor ->
            maleVoices.forEach { voice ->
                assertTrue(NeuralVoiceCatalog.isAllowedForTutor(maleTutor, voice.id))
                assertTrue(NeuralVoiceCatalog.validateAssignment(maleTutor, voice.id).isSuccess)
            }
            femaleVoices.forEach { voice ->
                assertFalse(NeuralVoiceCatalog.isAllowedForTutor(maleTutor, voice.id))
                assertTrue(NeuralVoiceCatalog.validateAssignment(maleTutor, voice.id).isFailure)
            }
            assertTrue(NeuralVoiceCatalog.isAllowedForTutor(maleTutor, ""))
        }

        // Sofi accepts ONLY FEMALE voices
        val sofi = TtsVoiceProfile.ANALYTIC_REVIEWER
        femaleVoices.forEach { voice ->
            assertTrue(NeuralVoiceCatalog.isAllowedForTutor(sofi, voice.id))
            assertTrue(NeuralVoiceCatalog.validateAssignment(sofi, voice.id).isSuccess)
        }
        maleVoices.forEach { voice ->
            assertFalse(NeuralVoiceCatalog.isAllowedForTutor(sofi, voice.id))
            assertTrue(NeuralVoiceCatalog.validateAssignment(sofi, voice.id).isFailure)
        }
        assertTrue(NeuralVoiceCatalog.isAllowedForTutor(sofi, ""))

        // Unknown voice ID is rejected
        assertFalse(NeuralVoiceCatalog.isAllowedForTutor(TtsVoiceProfile.STRICT_TUTOR, "invented_voice_id"))
        assertTrue(NeuralVoiceCatalog.validateAssignment(sofi, "invented_voice_id").isFailure)
    }

    @Test
    fun preferencesSanitizeTamperedCrossGenderVoiceIds() {
        val maleVoice = NeuralVoiceCatalog.voicesForGender(TtsGender.MALE).first()
        val femaleVoice = NeuralVoiceCatalog.voicesForGender(TtsGender.FEMALE).first()

        val prefs = UserStudyPreferences(
            tutorVoiceSettings = mapOf(
                TtsVoiceProfile.STRICT_TUTOR to TutorVoiceSettings(neuralVoiceId = femaleVoice.id, pitch = 0.85f, speechRate = 1.05f),
                TtsVoiceProfile.ANALYTIC_REVIEWER to TutorVoiceSettings(neuralVoiceId = maleVoice.id, pitch = 1.08f, speechRate = 0.92f),
                TtsVoiceProfile.RAPID_COACH to TutorVoiceSettings(neuralVoiceId = maleVoice.id, pitch = 0.96f, speechRate = 0.98f)
            )
        )

        assertEquals("", prefs.voiceSettingsFor(TtsVoiceProfile.STRICT_TUTOR).neuralVoiceId)
        assertEquals("", prefs.voiceSettingsFor(TtsVoiceProfile.ANALYTIC_REVIEWER).neuralVoiceId)
        assertEquals(maleVoice.id, prefs.voiceSettingsFor(TtsVoiceProfile.RAPID_COACH).neuralVoiceId)
    }

    @Test
    fun catalogEntriesUseVerifiedReleaseUrlsAndCompleteCredits() {
        NeuralVoiceCatalog.voices.forEach { voice ->
            assertTrue(
                voice.downloadUrl.startsWith("https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/")
            )
            assertTrue(voice.downloadUrl.endsWith(".tar.bz2"))
            assertTrue(voice.sizeBytes > 10_000_000L)
            assertTrue(voice.license.isNotBlank())
            assertTrue(voice.attribution.isNotBlank())
            assertTrue(voice.country.isNotBlank())
        }
        val credits = NeuralVoiceCatalog.creditsSummary()
        assertTrue(credits.size >= 7)
        credits.forEach { credit ->
            assertTrue(credit.title.isNotBlank())
            assertTrue(credit.license.isNotBlank())
            assertTrue(credit.url.startsWith("https://"))
        }
    }

    @Test
    fun preprocessorStripsMarkdownAndSplitsNaturalSentences() {
        val raw = """
            ### **Regla clave**
            - Revisa [tu guía](https://example.com) con `código`.
            ```
            val x = 1
            ```
            (a) Primera idea! (b) Segunda idea.

            Último párrafo.
        """.trimIndent()

        val cleaned = SpeechTextPreprocessor.cleanForSpeech(raw)
        assertFalse(cleaned.contains("#"))
        assertFalse(cleaned.contains("**"))
        assertFalse(cleaned.contains("`"))
        assertFalse(cleaned.contains("https://"))
        assertFalse(cleaned.contains("val x = 1"))
        assertTrue(cleaned.contains("tu guía"))
        assertTrue(cleaned.contains("Primero,"))
        assertTrue(cleaned.contains("Segundo,"))

        val segments = SpeechTextPreprocessor.prepareSegments(raw, sentencePauseMs = 180L, paragraphPauseMs = 320L)
        assertTrue(segments.size >= 3)
        assertEquals(0L, segments.last().pauseAfterMs)
        assertTrue(segments.dropLast(1).all { it.pauseAfterMs > 0L })
    }
}
