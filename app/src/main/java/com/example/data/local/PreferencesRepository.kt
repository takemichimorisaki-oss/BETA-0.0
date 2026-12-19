package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.ai.GeminiRateLimiterQueue
import com.example.data.notifications.ExamReminderScheduler
import com.example.data.notifications.SmartReviewReminderScheduler
import com.example.model.AiPersonality
import com.example.model.AppColorPalette
import com.example.model.CountryTheme
import com.example.model.PenguinAccessory
import com.example.model.PenguinExamReminder
import com.example.model.PenguinFoodItem
import com.example.model.PenguinHat
import com.example.model.PenguinMascotState
import com.example.model.PenguinNotificationSettings
import com.example.model.PenguinOutfit
import com.example.model.PenguinScarf
import com.example.model.PenguinSoundSettings
import com.example.model.SmartReviewReminderSettings
import com.example.model.SpacedRepetitionPlanner
import com.example.data.tts.NeuralVoiceCatalog
import com.example.model.TtsVoiceProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.senseiDataStore: DataStore<Preferences> by preferencesDataStore(name = "sensei_prefs")

data class TutorVoiceSettings(
    val neuralVoiceId: String = "",
    val pitch: Float = 1.0f,
    val speechRate: Float = 1.0f
)

data class UserStudyPreferences(
    val personality: AiPersonality = AiPersonality.STRICT_DRILL,
    val profanityIntensity: Int = 3, // Default 3: Toshiro más duro sin filtros, configurable 1..3
    val voiceProfile: TtsVoiceProfile = TtsVoiceProfile.STRICT_TUTOR,
    val ttsEnabled: Boolean = true,
    val ttsSpeechRate: Float = 1.0f,
    val autoReadFeedback: Boolean = false,
    val syncVoiceWithPersonality: Boolean = true,
    val tutorVoiceSettings: Map<TtsVoiceProfile, TutorVoiceSettings> = TtsVoiceProfile.entries.associateWith {
        TutorVoiceSettings(neuralVoiceId = "", pitch = it.pitch, speechRate = it.rateMultiplier)
    },
    val lastBackupTimestamp: Long = 0L,
    val colorPalette: AppColorPalette = AppColorPalette.KYOTO_NIGHT,
    val examDateMillis: Long? = null,
    val examTitle: String = "Próximo examen",
    val dailyStudyMinutes: Int = 45,
    val completedPlanDays: Set<String> = emptySet(),
    val geminiRpmLimit: Int = GeminiRateLimiterQueue.DEFAULT_RPM,
    val dailyQuotaResetAtMs: Long = 0L,
    val dailyQuotaResetLabel: String = ""
) {
    fun voiceSettingsFor(profile: TtsVoiceProfile): TutorVoiceSettings {
        val raw = tutorVoiceSettings[profile] ?: TutorVoiceSettings(
            neuralVoiceId = "",
            pitch = profile.pitch,
            speechRate = profile.rateMultiplier
        )
        val safeVoiceId = if (NeuralVoiceCatalog.isAllowedForTutor(profile, raw.neuralVoiceId)) {
            raw.neuralVoiceId
        } else {
            ""
        }
        return raw.copy(neuralVoiceId = safeVoiceId)
    }
}

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val PERSONALITY = stringPreferencesKey("personality")
        val PROFANITY_INTENSITY = intPreferencesKey("profanity_intensity")
        val PROFANITY_SCALE_V3 = booleanPreferencesKey("profanity_scale_v3")
        val VOICE_PROFILE = stringPreferencesKey("voice_profile")
        val TTS_ENABLED = booleanPreferencesKey("tts_enabled")
        val TTS_SPEECH_RATE = floatPreferencesKey("tts_speech_rate")
        val AUTO_READ_FEEDBACK = booleanPreferencesKey("auto_read_feedback")
        val SYNC_VOICE = booleanPreferencesKey("sync_voice")
        val LAST_BACKUP = longPreferencesKey("last_backup")
        val COLOR_PALETTE = stringPreferencesKey("color_palette")

        // Independent Penguin Mascot & Fish Rewards
        val PENGUIN_NAME = stringPreferencesKey("penguin_name")
        val PENGUIN_FISH_COUNT = intPreferencesKey("penguin_fish_count")
        val PENGUIN_TOTAL_FISH = intPreferencesKey("penguin_total_fish")
        val PENGUIN_HUNGER = intPreferencesKey("penguin_hunger")
        val PENGUIN_HAPPINESS = intPreferencesKey("penguin_happiness")
        val PENGUIN_CARE_COUNT = intPreferencesKey("penguin_care_count")
        val PENGUIN_LAST_FED = longPreferencesKey("penguin_last_fed")
        val PENGUIN_OUTFIT = stringPreferencesKey("penguin_outfit")
        val PENGUIN_ACCESSORY = stringPreferencesKey("penguin_accessory")
        val PENGUIN_HAT = stringPreferencesKey("penguin_hat")
        val PENGUIN_SCARF = stringPreferencesKey("penguin_scarf")
        val PENGUIN_UNLOCKED_OUTFITS = stringSetPreferencesKey("penguin_unlocked_outfits")
        val PENGUIN_UNLOCKED_ACCESSORIES = stringSetPreferencesKey("penguin_unlocked_accessories")
        val PENGUIN_UNLOCKED_HATS = stringSetPreferencesKey("penguin_unlocked_hats")
        val PENGUIN_UNLOCKED_SCARVES = stringSetPreferencesKey("penguin_unlocked_scarves")
        val PENGUIN_REWARDED_ATTEMPTS = stringSetPreferencesKey("penguin_rewarded_attempts")
        val PENGUIN_STUDY_STREAK = intPreferencesKey("penguin_study_streak")
        val PENGUIN_BEST_STREAK = intPreferencesKey("penguin_best_streak")
        val PENGUIN_LAST_STUDY_DAY = stringPreferencesKey("penguin_last_study_day")
        val PENGUIN_STUDY_HISTORY_DAYS = stringSetPreferencesKey("penguin_study_history_days")
        val PENGUIN_CELEBRATED_MILESTONES = stringSetPreferencesKey("penguin_celebrated_milestones")
        val PENGUIN_LAST_STUDY_TS = longPreferencesKey("penguin_last_study_ts")
        val PENGUIN_LOST_STREAK_NOTICE = intPreferencesKey("penguin_lost_streak_notice")
        val PENGUIN_FLOATING_VISIBLE = booleanPreferencesKey("penguin_floating_visible")
        val PENGUIN_ANIMATIONS_ENABLED = booleanPreferencesKey("penguin_animations_enabled")

        // Exams & Notifications
        val PENGUIN_EXAMS_JSON = stringPreferencesKey("penguin_exams_json")
        val NOTIF_ENABLED = booleanPreferencesKey("pinguinito_notif_enabled")
        val NOTIF_7D = booleanPreferencesKey("pinguinito_notif_7d")
        val NOTIF_3D = booleanPreferencesKey("pinguinito_notif_3d")
        val NOTIF_1D = booleanPreferencesKey("pinguinito_notif_1d")
        val NOTIF_0D = booleanPreferencesKey("pinguinito_notif_0d")
        val NOTIF_HOUR = intPreferencesKey("pinguinito_notif_hour")
        val NOTIF_MINUTE = intPreferencesKey("pinguinito_notif_minute")

        // Smart Review Daily Reminder (WorkManager, 100% local)
        val SMART_REVIEW_REMINDER_ENABLED = booleanPreferencesKey("smart_review_reminder_enabled")
        val SMART_REVIEW_REMINDER_HOUR = intPreferencesKey("smart_review_reminder_hour")
        val SMART_REVIEW_REMINDER_MINUTE = intPreferencesKey("smart_review_reminder_minute")

        // Sound Preferences
        val SOUND_ENABLED = booleanPreferencesKey("pinguinito_sound_enabled")
        val SOUND_VOLUME = floatPreferencesKey("pinguinito_sound_volume")
        val SOUND_GREETING_ON_LAUNCH = booleanPreferencesKey("pinguinito_sound_greeting")

        // Exam Date & Daily Study Plan
        val EXAM_DATE_MILLIS = longPreferencesKey("exam_date_millis")
        val EXAM_TITLE = stringPreferencesKey("exam_title")
        val DAILY_STUDY_MINUTES = intPreferencesKey("daily_study_minutes")
        val COMPLETED_PLAN_DAYS = stringSetPreferencesKey("completed_plan_days")

        // Gemini Quota Control
        val GEMINI_RPM_LIMIT = intPreferencesKey("gemini_rpm_limit")
        val DAILY_QUOTA_RESET_AT_MS = longPreferencesKey("daily_quota_reset_at_ms")
        val DAILY_QUOTA_RESET_LABEL = stringPreferencesKey("daily_quota_reset_label")

        // Per-tutor local neural TTS settings
        fun tutorNeuralVoiceId(profile: TtsVoiceProfile) =
            stringPreferencesKey("tutor_neural_voice_${profile.id}")
        fun tutorPitch(profile: TtsVoiceProfile) =
            floatPreferencesKey("tutor_pitch_${profile.id}")
        fun tutorRate(profile: TtsVoiceProfile) =
            floatPreferencesKey("tutor_rate_${profile.id}")
    }

    val preferencesFlow: Flow<UserStudyPreferences> = context.senseiDataStore.data.map { prefs ->
        UserStudyPreferences(
            personality = AiPersonality.fromId(prefs[Keys.PERSONALITY] ?: AiPersonality.STRICT_DRILL.id),
            profanityIntensity = run {
                val raw = prefs[Keys.PROFANITY_INTENSITY]
                when {
                    raw == null -> 3
                    prefs[Keys.PROFANITY_SCALE_V3] == true -> raw.coerceIn(1, 3)
                    else -> (raw + 1).coerceIn(1, 3)
                }
            },
            voiceProfile = TtsVoiceProfile.fromId(prefs[Keys.VOICE_PROFILE] ?: TtsVoiceProfile.STRICT_TUTOR.id),
            ttsEnabled = prefs[Keys.TTS_ENABLED] ?: true,
            ttsSpeechRate = (prefs[Keys.TTS_SPEECH_RATE] ?: 1.0f).coerceIn(0.7f, 1.6f),
            autoReadFeedback = prefs[Keys.AUTO_READ_FEEDBACK] ?: false,
            syncVoiceWithPersonality = prefs[Keys.SYNC_VOICE] ?: true,
            tutorVoiceSettings = TtsVoiceProfile.entries.associateWith { profile ->
                val savedVoiceId = prefs[Keys.tutorNeuralVoiceId(profile)].orEmpty()
                val safeVoiceId = if (NeuralVoiceCatalog.isAllowedForTutor(profile, savedVoiceId)) {
                    savedVoiceId
                } else {
                    ""
                }
                TutorVoiceSettings(
                    neuralVoiceId = safeVoiceId,
                    pitch = (prefs[Keys.tutorPitch(profile)] ?: profile.pitch).coerceIn(0.70f, 1.30f),
                    speechRate = (prefs[Keys.tutorRate(profile)] ?: profile.rateMultiplier).coerceIn(0.70f, 1.60f)
                )
            },
            lastBackupTimestamp = prefs[Keys.LAST_BACKUP] ?: 0L,
            colorPalette = AppColorPalette.fromId(prefs[Keys.COLOR_PALETTE] ?: AppColorPalette.KYOTO_NIGHT.id),
            examDateMillis = prefs[Keys.EXAM_DATE_MILLIS]?.takeIf { it > 0L },
            examTitle = prefs[Keys.EXAM_TITLE] ?: "Próximo examen",
            dailyStudyMinutes = (prefs[Keys.DAILY_STUDY_MINUTES] ?: 45).coerceIn(15, 180),
            completedPlanDays = prefs[Keys.COMPLETED_PLAN_DAYS] ?: emptySet(),
            geminiRpmLimit = (prefs[Keys.GEMINI_RPM_LIMIT] ?: GeminiRateLimiterQueue.DEFAULT_RPM)
                .coerceIn(GeminiRateLimiterQueue.MIN_RPM, GeminiRateLimiterQueue.MAX_RPM),
            dailyQuotaResetAtMs = prefs[Keys.DAILY_QUOTA_RESET_AT_MS] ?: 0L,
            dailyQuotaResetLabel = prefs[Keys.DAILY_QUOTA_RESET_LABEL] ?: ""
        )
    }

    private fun computeEffectiveHunger(storedHunger: Int, lastFedTs: Long, now: Long): Int {
        if (lastFedTs <= 0L || now <= lastFedTs) return storedHunger.coerceIn(0, 100)
        val hoursElapsed = ((now - lastFedTs) / 3_600_000L).toInt()
        val decay = (hoursElapsed / 2) * 3
        return (storedHunger - decay).coerceIn(15, 100)
    }

    private fun computeIsSleeping(lastStudyTs: Long, now: Long): Boolean {
        if (lastStudyTs <= 0L || now <= lastStudyTs) return false
        return (now - lastStudyTs) >= 36L * 3_600_000L
    }

    val penguinMascotFlow: Flow<PenguinMascotState> = context.senseiDataStore.data.map { prefs ->
        val now = System.currentTimeMillis()
        val unlockedOutfits = (prefs[Keys.PENGUIN_UNLOCKED_OUTFITS] ?: emptySet()) +
            PenguinOutfit.NATURAL.id +
            PenguinOutfit.CLASSIC_DOJO.id +
            PenguinOutfit.SAKURA_KIMONO.id +
            PenguinOutfit.EL_SALVADOR_GUAYABERA.id +
            PenguinOutfit.MEXICO_CHARRO_PONCHO.id +
            PenguinOutfit.KOREA_HANBOK.id +
            PenguinOutfit.CHINA_TANG_SUIT.id
        val unlockedAccessories = (prefs[Keys.PENGUIN_UNLOCKED_ACCESSORIES] ?: emptySet()) + PenguinAccessory.NONE.id
        val unlockedHats = (prefs[Keys.PENGUIN_UNLOCKED_HATS] ?: emptySet()) + PenguinHat.NONE.id
        val unlockedScarves = (prefs[Keys.PENGUIN_UNLOCKED_SCARVES] ?: emptySet()) + PenguinScarf.NONE.id
        val lastFed = prefs[Keys.PENGUIN_LAST_FED] ?: 0L
        val storedHunger = (prefs[Keys.PENGUIN_HUNGER] ?: 75).coerceIn(0, 100)
        val effectiveHunger = computeEffectiveHunger(storedHunger, lastFed, now)
        val streak = (prefs[Keys.PENGUIN_STUDY_STREAK] ?: 0).coerceAtLeast(0)
        val bestStreak = maxOf((prefs[Keys.PENGUIN_BEST_STREAK] ?: 0).coerceAtLeast(0), streak)
        val milestones = (prefs[Keys.PENGUIN_CELEBRATED_MILESTONES] ?: emptySet())
            .mapNotNull { it.toIntOrNull() }
            .toSet()
        val lastStudyTs = prefs[Keys.PENGUIN_LAST_STUDY_TS] ?: 0L

        PenguinMascotState(
            petName = prefs[Keys.PENGUIN_NAME]?.takeIf { it.isNotBlank() } ?: "Pingüinito",
            fishCount = (prefs[Keys.PENGUIN_FISH_COUNT] ?: 5).coerceAtLeast(0),
            totalFishEarned = (prefs[Keys.PENGUIN_TOTAL_FISH] ?: 5).coerceAtLeast(0),
            hungerLevel = effectiveHunger,
            happinessLevel = (prefs[Keys.PENGUIN_HAPPINESS] ?: 80).coerceIn(0, 100),
            careInteractionsCount = (prefs[Keys.PENGUIN_CARE_COUNT] ?: 0).coerceAtLeast(0),
            lastFedTimestamp = lastFed,
            equippedOutfit = PenguinOutfit.fromId(prefs[Keys.PENGUIN_OUTFIT] ?: PenguinOutfit.NATURAL.id),
            equippedAccessory = PenguinAccessory.fromId(prefs[Keys.PENGUIN_ACCESSORY] ?: PenguinAccessory.NONE.id),
            equippedHat = PenguinHat.fromId(prefs[Keys.PENGUIN_HAT] ?: PenguinHat.NONE.id),
            equippedScarf = PenguinScarf.fromId(prefs[Keys.PENGUIN_SCARF] ?: PenguinScarf.NONE.id),
            unlockedOutfits = unlockedOutfits,
            unlockedAccessories = unlockedAccessories,
            unlockedHats = unlockedHats,
            unlockedScarves = unlockedScarves,
            studyStreakDays = streak,
            bestStreakDays = bestStreak,
            lastStudyDayKey = prefs[Keys.PENGUIN_LAST_STUDY_DAY] ?: "",
            studyHistoryDays = prefs[Keys.PENGUIN_STUDY_HISTORY_DAYS] ?: emptySet(),
            celebratedMilestones = milestones,
            lastStudyTimestamp = lastStudyTs,
            lostStreakDaysNotice = (prefs[Keys.PENGUIN_LOST_STREAK_NOTICE] ?: 0).coerceAtLeast(0),
            isSleeping = computeIsSleeping(lastStudyTs, now),
            floatingMascotVisible = prefs[Keys.PENGUIN_FLOATING_VISIBLE] ?: true,
            soundEnabled = prefs[Keys.SOUND_ENABLED] ?: true,
            animationsEnabled = prefs[Keys.PENGUIN_ANIMATIONS_ENABLED] ?: true
        )
    }

    val penguinExamsFlow: Flow<List<PenguinExamReminder>> = context.senseiDataStore.data.map { prefs ->
        ExamReminderScheduler.decodeExamsFromJson(prefs[Keys.PENGUIN_EXAMS_JSON] ?: "[]")
    }

    val notificationSettingsFlow: Flow<PenguinNotificationSettings> = context.senseiDataStore.data.map { prefs ->
        PenguinNotificationSettings(
            enabled = prefs[Keys.NOTIF_ENABLED] ?: true,
            remind7Days = prefs[Keys.NOTIF_7D] ?: true,
            remind3Days = prefs[Keys.NOTIF_3D] ?: true,
            remind1Day = prefs[Keys.NOTIF_1D] ?: true,
            remindSameDay = prefs[Keys.NOTIF_0D] ?: true,
            reminderHour = (prefs[Keys.NOTIF_HOUR] ?: 9).coerceIn(0, 23),
            reminderMinute = (prefs[Keys.NOTIF_MINUTE] ?: 0).coerceIn(0, 59)
        )
    }

    val soundSettingsFlow: Flow<PenguinSoundSettings> = context.senseiDataStore.data.map { prefs ->
        PenguinSoundSettings(
            enabled = prefs[Keys.SOUND_ENABLED] ?: true,
            volume = (prefs[Keys.SOUND_VOLUME] ?: 0.70f).coerceIn(0f, 1f),
            greetingSoundOnLaunch = prefs[Keys.SOUND_GREETING_ON_LAUNCH] ?: false
        )
    }

    suspend fun setPersonality(personality: AiPersonality) {
        context.senseiDataStore.edit { prefs ->
            prefs[Keys.PERSONALITY] = personality.id
            if (prefs[Keys.SYNC_VOICE] != false) {
                val mappedVoice = when (personality) {
                    AiPersonality.STRICT_DRILL -> TtsVoiceProfile.STRICT_TUTOR
                    AiPersonality.CALM_MENTOR -> TtsVoiceProfile.ANALYTIC_REVIEWER
                    AiPersonality.OPTIMISTIC_COACH -> TtsVoiceProfile.RAPID_COACH
                }
                prefs[Keys.VOICE_PROFILE] = mappedVoice.id
            }
        }
    }

    suspend fun setProfanityIntensity(level: Int) {
        context.senseiDataStore.edit {
            it[Keys.PROFANITY_INTENSITY] = level.coerceIn(1, 3)
            it[Keys.PROFANITY_SCALE_V3] = true
        }
    }

    suspend fun setVoiceProfile(profile: TtsVoiceProfile) {
        context.senseiDataStore.edit { it[Keys.VOICE_PROFILE] = profile.id }
    }

    suspend fun setTtsEnabled(enabled: Boolean) {
        context.senseiDataStore.edit { it[Keys.TTS_ENABLED] = enabled }
    }

    suspend fun setTtsSpeechRate(rate: Float) {
        context.senseiDataStore.edit { it[Keys.TTS_SPEECH_RATE] = rate.coerceIn(0.7f, 1.6f) }
    }

    suspend fun setAutoReadFeedback(enabled: Boolean) {
        context.senseiDataStore.edit { it[Keys.AUTO_READ_FEEDBACK] = enabled }
    }

    suspend fun setSyncVoiceWithPersonality(sync: Boolean) {
        context.senseiDataStore.edit { it[Keys.SYNC_VOICE] = sync }
    }

    /**
     * Hard gender wall on persistence: refuses to save any neural voice whose gender
     * does not match the tutor's fixed gender (Toshiro/Marco = MALE, Sofi = FEMALE).
     */
    suspend fun setTutorNeuralVoice(profile: TtsVoiceProfile, voiceId: String): Result<Unit> {
        val cleanId = voiceId.trim()
        val validation = NeuralVoiceCatalog.validateAssignment(profile, cleanId)
        if (validation.isFailure) {
            return Result.failure(validation.exceptionOrNull() ?: IllegalArgumentException("Género de voz no compatible."))
        }
        context.senseiDataStore.edit { prefs ->
            if (cleanId.isEmpty()) {
                prefs.remove(Keys.tutorNeuralVoiceId(profile))
            } else {
                prefs[Keys.tutorNeuralVoiceId(profile)] = cleanId
            }
        }
        return Result.success(Unit)
    }

    suspend fun clearNeuralVoiceFromAllTutors(voiceIds: Collection<String>) {
        if (voiceIds.isEmpty()) return
        val idSet = voiceIds.toSet()
        context.senseiDataStore.edit { prefs ->
            TtsVoiceProfile.entries.forEach { profile ->
                val current = prefs[Keys.tutorNeuralVoiceId(profile)].orEmpty()
                if (current in idSet) {
                    prefs.remove(Keys.tutorNeuralVoiceId(profile))
                }
            }
        }
    }

    suspend fun setTutorPitch(profile: TtsVoiceProfile, pitch: Float) {
        context.senseiDataStore.edit {
            it[Keys.tutorPitch(profile)] = pitch.coerceIn(0.70f, 1.30f)
        }
    }

    suspend fun setTutorSpeechRate(profile: TtsVoiceProfile, rate: Float) {
        context.senseiDataStore.edit {
            it[Keys.tutorRate(profile)] = rate.coerceIn(0.70f, 1.60f)
        }
    }

    suspend fun setColorPalette(palette: AppColorPalette) {
        context.senseiDataStore.edit { prefs ->
            prefs[Keys.COLOR_PALETTE] = palette.id
            val country = palette.countryTheme
            val unlocked = (prefs[Keys.PENGUIN_UNLOCKED_OUTFITS] ?: emptySet()) +
                PenguinOutfit.NATURAL.id + PenguinOutfit.CLASSIC_DOJO.id + country.signatureOutfit.id
            prefs[Keys.PENGUIN_UNLOCKED_OUTFITS] = unlocked
            prefs[Keys.PENGUIN_OUTFIT] = country.signatureOutfit.id
        }
    }

    suspend fun setCountryTheme(country: CountryTheme) {
        context.senseiDataStore.edit { prefs ->
            prefs[Keys.COLOR_PALETTE] = country.defaultPalette.id
            val unlocked = (prefs[Keys.PENGUIN_UNLOCKED_OUTFITS] ?: emptySet()) +
                PenguinOutfit.NATURAL.id + PenguinOutfit.CLASSIC_DOJO.id + country.signatureOutfit.id
            prefs[Keys.PENGUIN_UNLOCKED_OUTFITS] = unlocked
            prefs[Keys.PENGUIN_OUTFIT] = country.signatureOutfit.id
        }
    }

    suspend fun recordBackupTimestamp(timestamp: Long = System.currentTimeMillis()) {
        context.senseiDataStore.edit { it[Keys.LAST_BACKUP] = timestamp }
    }

    suspend fun setExamSchedule(examDateMillis: Long?, examTitle: String? = null) {
        context.senseiDataStore.edit { prefs ->
            if (examDateMillis == null || examDateMillis <= 0L) {
                prefs.remove(Keys.EXAM_DATE_MILLIS)
            } else {
                prefs[Keys.EXAM_DATE_MILLIS] = examDateMillis
            }
            if (examTitle != null) {
                prefs[Keys.EXAM_TITLE] = examTitle.trim().ifBlank { "Próximo examen" }
            }
        }
    }

    suspend fun setDailyStudyMinutes(minutes: Int) {
        context.senseiDataStore.edit {
            it[Keys.DAILY_STUDY_MINUTES] = minutes.coerceIn(15, 180)
        }
    }

    suspend fun setGeminiRpmLimit(rpm: Int) {
        context.senseiDataStore.edit {
            it[Keys.GEMINI_RPM_LIMIT] = rpm.coerceIn(GeminiRateLimiterQueue.MIN_RPM, GeminiRateLimiterQueue.MAX_RPM)
        }
    }

    suspend fun setDailyQuotaBlock(resetAtMs: Long, resetLabel: String) {
        context.senseiDataStore.edit { prefs ->
            prefs[Keys.DAILY_QUOTA_RESET_AT_MS] = resetAtMs.coerceAtLeast(0L)
            prefs[Keys.DAILY_QUOTA_RESET_LABEL] = resetLabel
        }
    }

    suspend fun clearDailyQuotaBlock() {
        context.senseiDataStore.edit { prefs ->
            prefs.remove(Keys.DAILY_QUOTA_RESET_AT_MS)
            prefs.remove(Keys.DAILY_QUOTA_RESET_LABEL)
        }
    }

    suspend fun togglePlanDayCompleted(dateKey: String) {
        context.senseiDataStore.edit { prefs ->
            val current = prefs[Keys.COMPLETED_PLAN_DAYS] ?: emptySet()
            prefs[Keys.COMPLETED_PLAN_DAYS] = if (dateKey in current) {
                current - dateKey
            } else {
                (current + dateKey).toList().takeLast(60).toSet()
            }
        }
    }

    suspend fun markPlanDayCompleted(dateKey: String) {
        context.senseiDataStore.edit { prefs ->
            val current = prefs[Keys.COMPLETED_PLAN_DAYS] ?: emptySet()
            prefs[Keys.COMPLETED_PLAN_DAYS] = (current + dateKey).toList().takeLast(60).toSet()
        }
    }

    suspend fun addFish(amount: Int): Int {
        if (amount <= 0) return 0
        var updatedBalance = 0
        context.senseiDataStore.edit { prefs ->
            val current = (prefs[Keys.PENGUIN_FISH_COUNT] ?: 5).coerceAtLeast(0)
            val total = (prefs[Keys.PENGUIN_TOTAL_FISH] ?: 5).coerceAtLeast(0)
            updatedBalance = current + amount
            prefs[Keys.PENGUIN_FISH_COUNT] = updatedBalance
            prefs[Keys.PENGUIN_TOTAL_FISH] = total + amount
        }
        return updatedBalance
    }

    /**
     * Awards lesson-completion fish atomically at most once per attemptId.
     * Returns Pair(wasGranted, updatedFishBalance).
     */
    suspend fun awardLessonCompletionFish(attemptId: String, amount: Int): Pair<Boolean, Int> {
        if (amount <= 0 || attemptId.isBlank()) return false to 0
        var granted = false
        var updatedBalance = 0
        context.senseiDataStore.edit { prefs ->
            val current = (prefs[Keys.PENGUIN_FISH_COUNT] ?: 5).coerceAtLeast(0)
            val total = (prefs[Keys.PENGUIN_TOTAL_FISH] ?: 5).coerceAtLeast(0)
            val rewarded = prefs[Keys.PENGUIN_REWARDED_ATTEMPTS] ?: emptySet()
            if (attemptId in rewarded) {
                updatedBalance = current
                granted = false
                return@edit
            }
            updatedBalance = current + amount
            prefs[Keys.PENGUIN_FISH_COUNT] = updatedBalance
            prefs[Keys.PENGUIN_TOTAL_FISH] = total + amount
            prefs[Keys.PENGUIN_REWARDED_ATTEMPTS] = (rewarded + attemptId).toList().takeLast(250).toSet()
            granted = true
        }
        return granted to updatedBalance
    }

    suspend fun recordDailyStudyStreak(todayKey: String, yesterdayKey: String): Int {
        var newStreak = 1
        context.senseiDataStore.edit { prefs ->
            val lastDay = prefs[Keys.PENGUIN_LAST_STUDY_DAY] ?: ""
            val currentStreak = (prefs[Keys.PENGUIN_STUDY_STREAK] ?: 0).coerceAtLeast(0)
            newStreak = when (lastDay) {
                todayKey -> currentStreak.coerceAtLeast(1)
                yesterdayKey -> currentStreak + 1
                else -> 1
            }
            val best = maxOf((prefs[Keys.PENGUIN_BEST_STREAK] ?: 0).coerceAtLeast(0), newStreak)
            val history = (prefs[Keys.PENGUIN_STUDY_HISTORY_DAYS] ?: emptySet()) + todayKey
            prefs[Keys.PENGUIN_STUDY_STREAK] = newStreak
            prefs[Keys.PENGUIN_BEST_STREAK] = best
            prefs[Keys.PENGUIN_LAST_STUDY_DAY] = todayKey
            prefs[Keys.PENGUIN_STUDY_HISTORY_DAYS] = history.toList().takeLast(365).toSet()
            prefs[Keys.PENGUIN_LAST_STUDY_TS] = System.currentTimeMillis()
            prefs[Keys.PENGUIN_LOST_STREAK_NOTICE] = 0
        }
        return newStreak
    }

    suspend fun detectAndRecordBrokenStreakIfNeeded(todayKey: String, yesterdayKey: String): Int {
        var brokenPrevious = 0
        context.senseiDataStore.edit { prefs ->
            val lastDay = prefs[Keys.PENGUIN_LAST_STUDY_DAY] ?: ""
            val currentStreak = (prefs[Keys.PENGUIN_STUDY_STREAK] ?: 0).coerceAtLeast(0)
            if (currentStreak > 0 && lastDay.isNotBlank() && lastDay != todayKey && lastDay != yesterdayKey) {
                brokenPrevious = currentStreak
                val best = maxOf((prefs[Keys.PENGUIN_BEST_STREAK] ?: 0).coerceAtLeast(0), currentStreak)
                prefs[Keys.PENGUIN_BEST_STREAK] = best
                prefs[Keys.PENGUIN_STUDY_STREAK] = 0
                prefs[Keys.PENGUIN_LOST_STREAK_NOTICE] = currentStreak
            }
        }
        return brokenPrevious
    }

    suspend fun markStreakMilestoneCelebrated(milestoneDays: Int) {
        context.senseiDataStore.edit { prefs ->
            val current = prefs[Keys.PENGUIN_CELEBRATED_MILESTONES] ?: emptySet()
            prefs[Keys.PENGUIN_CELEBRATED_MILESTONES] = current + milestoneDays.toString()
        }
    }

    suspend fun dismissLostStreakNotice() {
        context.senseiDataStore.edit { it[Keys.PENGUIN_LOST_STREAK_NOTICE] = 0 }
    }

    suspend fun renamePenguin(name: String) {
        val clean = name.trim().take(24).ifBlank { "Pingüinito" }
        context.senseiDataStore.edit { it[Keys.PENGUIN_NAME] = clean }
    }

    suspend fun feedPenguin(fishCost: Int = 1): Result<PenguinMascotState> {
        val item = when {
            fishCost >= 3 -> PenguinFoodItem.FISH_FEAST
            fishCost == 2 -> PenguinFoodItem.SALMON_ONIGIRI
            else -> PenguinFoodItem.ORANGE_FISH
        }
        return feedPenguinFood(item)
    }

    suspend fun feedPenguinFood(item: PenguinFoodItem): Result<PenguinMascotState> {
        var errorMsg: String? = null
        var updatedState: PenguinMascotState? = null
        context.senseiDataStore.edit { prefs ->
            val now = System.currentTimeMillis()
            val currentFish = (prefs[Keys.PENGUIN_FISH_COUNT] ?: 5).coerceAtLeast(0)
            val currentHunger = computeEffectiveHunger(
                storedHunger = (prefs[Keys.PENGUIN_HUNGER] ?: 75).coerceIn(0, 100),
                lastFedTs = prefs[Keys.PENGUIN_LAST_FED] ?: 0L,
                now = now
            )
            val currentHappiness = (prefs[Keys.PENGUIN_HAPPINESS] ?: 80).coerceIn(0, 100)
            if (currentFish < item.costFish) {
                errorMsg = "Necesitas ${item.costFish} pescadito(s) para darle '${item.title}'. ¡Estudia o repasa para ganar más!"
                return@edit
            }
            val nextFish = currentFish - item.costFish
            val nextHunger = (currentHunger + item.hungerGain).coerceAtMost(100)
            val nextHappiness = (currentHappiness + item.happinessGain).coerceAtMost(100)
            val nextCareCount = (prefs[Keys.PENGUIN_CARE_COUNT] ?: 0) + 1
            prefs[Keys.PENGUIN_FISH_COUNT] = nextFish
            prefs[Keys.PENGUIN_HUNGER] = nextHunger
            prefs[Keys.PENGUIN_HAPPINESS] = nextHappiness
            prefs[Keys.PENGUIN_CARE_COUNT] = nextCareCount
            prefs[Keys.PENGUIN_LAST_FED] = now
            val lastStudyTs = prefs[Keys.PENGUIN_LAST_STUDY_TS] ?: 0L
            val streak = (prefs[Keys.PENGUIN_STUDY_STREAK] ?: 0).coerceAtLeast(0)
            updatedState = PenguinMascotState(
                petName = prefs[Keys.PENGUIN_NAME]?.takeIf { it.isNotBlank() } ?: "Pingüinito",
                fishCount = nextFish,
                totalFishEarned = (prefs[Keys.PENGUIN_TOTAL_FISH] ?: 5).coerceAtLeast(0),
                hungerLevel = nextHunger,
                happinessLevel = nextHappiness,
                careInteractionsCount = nextCareCount,
                lastFedTimestamp = now,
                equippedOutfit = PenguinOutfit.fromId(prefs[Keys.PENGUIN_OUTFIT] ?: PenguinOutfit.NATURAL.id),
                equippedAccessory = PenguinAccessory.fromId(prefs[Keys.PENGUIN_ACCESSORY] ?: PenguinAccessory.NONE.id),
                equippedHat = PenguinHat.fromId(prefs[Keys.PENGUIN_HAT] ?: PenguinHat.NONE.id),
                equippedScarf = PenguinScarf.fromId(prefs[Keys.PENGUIN_SCARF] ?: PenguinScarf.NONE.id),
                unlockedOutfits = (prefs[Keys.PENGUIN_UNLOCKED_OUTFITS] ?: emptySet()) +
                    PenguinOutfit.NATURAL.id +
                    PenguinOutfit.CLASSIC_DOJO.id +
                    PenguinOutfit.SAKURA_KIMONO.id +
                    PenguinOutfit.EL_SALVADOR_GUAYABERA.id +
                    PenguinOutfit.MEXICO_CHARRO_PONCHO.id +
                    PenguinOutfit.KOREA_HANBOK.id +
                    PenguinOutfit.CHINA_TANG_SUIT.id,
                unlockedAccessories = (prefs[Keys.PENGUIN_UNLOCKED_ACCESSORIES] ?: emptySet()) + PenguinAccessory.NONE.id,
                unlockedHats = (prefs[Keys.PENGUIN_UNLOCKED_HATS] ?: emptySet()) + PenguinHat.NONE.id,
                unlockedScarves = (prefs[Keys.PENGUIN_UNLOCKED_SCARVES] ?: emptySet()) + PenguinScarf.NONE.id,
                studyStreakDays = streak,
                bestStreakDays = maxOf((prefs[Keys.PENGUIN_BEST_STREAK] ?: 0).coerceAtLeast(0), streak),
                lastStudyDayKey = prefs[Keys.PENGUIN_LAST_STUDY_DAY] ?: "",
                studyHistoryDays = prefs[Keys.PENGUIN_STUDY_HISTORY_DAYS] ?: emptySet(),
                celebratedMilestones = (prefs[Keys.PENGUIN_CELEBRATED_MILESTONES] ?: emptySet())
                    .mapNotNull { it.toIntOrNull() }
                    .toSet(),
                lastStudyTimestamp = lastStudyTs,
                lostStreakDaysNotice = (prefs[Keys.PENGUIN_LOST_STREAK_NOTICE] ?: 0).coerceAtLeast(0),
                isSleeping = computeIsSleeping(lastStudyTs, now),
                floatingMascotVisible = prefs[Keys.PENGUIN_FLOATING_VISIBLE] ?: true,
                soundEnabled = prefs[Keys.SOUND_ENABLED] ?: true,
                animationsEnabled = prefs[Keys.PENGUIN_ANIMATIONS_ENABLED] ?: true
            )
        }
        return errorMsg?.let { Result.failure(IllegalStateException(it)) }
            ?: Result.success(updatedState ?: PenguinMascotState())
    }

    suspend fun careForPenguin(): Int {
        var newHappiness = 80
        context.senseiDataStore.edit { prefs ->
            val current = (prefs[Keys.PENGUIN_HAPPINESS] ?: 80).coerceIn(0, 100)
            newHappiness = (current + 10).coerceAtMost(100)
            prefs[Keys.PENGUIN_HAPPINESS] = newHappiness
            prefs[Keys.PENGUIN_CARE_COUNT] = (prefs[Keys.PENGUIN_CARE_COUNT] ?: 0) + 1
        }
        return newHappiness
    }

    suspend fun petTapCare(): Int {
        var newHappiness = 80
        context.senseiDataStore.edit { prefs ->
            val current = (prefs[Keys.PENGUIN_HAPPINESS] ?: 80).coerceIn(0, 100)
            newHappiness = (current + 3).coerceAtMost(100)
            prefs[Keys.PENGUIN_HAPPINESS] = newHappiness
            prefs[Keys.PENGUIN_CARE_COUNT] = (prefs[Keys.PENGUIN_CARE_COUNT] ?: 0) + 1
        }
        return newHappiness
    }

    suspend fun restoreMascotState(state: PenguinMascotState) {
        context.senseiDataStore.edit { prefs ->
            prefs[Keys.PENGUIN_NAME] = state.petName.ifBlank { "Pingüinito" }
            prefs[Keys.PENGUIN_FISH_COUNT] = state.fishCount.coerceAtLeast(0)
            prefs[Keys.PENGUIN_TOTAL_FISH] = state.totalFishEarned.coerceAtLeast(state.fishCount)
            prefs[Keys.PENGUIN_HUNGER] = state.hungerLevel.coerceIn(0, 100)
            prefs[Keys.PENGUIN_HAPPINESS] = state.happinessLevel.coerceIn(0, 100)
            prefs[Keys.PENGUIN_CARE_COUNT] = state.careInteractionsCount.coerceAtLeast(0)
            prefs[Keys.PENGUIN_LAST_FED] = state.lastFedTimestamp
            prefs[Keys.PENGUIN_OUTFIT] = state.equippedOutfit.id
            prefs[Keys.PENGUIN_ACCESSORY] = state.equippedAccessory.id
            prefs[Keys.PENGUIN_HAT] = state.equippedHat.id
            prefs[Keys.PENGUIN_SCARF] = state.equippedScarf.id
            prefs[Keys.PENGUIN_UNLOCKED_OUTFITS] = state.unlockedOutfits +
                PenguinOutfit.NATURAL.id + PenguinOutfit.CLASSIC_DOJO.id
            prefs[Keys.PENGUIN_UNLOCKED_ACCESSORIES] = state.unlockedAccessories + PenguinAccessory.NONE.id
            prefs[Keys.PENGUIN_UNLOCKED_HATS] = state.unlockedHats + PenguinHat.NONE.id
            prefs[Keys.PENGUIN_UNLOCKED_SCARVES] = state.unlockedScarves + PenguinScarf.NONE.id
            prefs[Keys.PENGUIN_STUDY_STREAK] = state.studyStreakDays.coerceAtLeast(0)
            prefs[Keys.PENGUIN_BEST_STREAK] = maxOf(state.bestStreakDays, state.studyStreakDays).coerceAtLeast(0)
            if (state.lastStudyDayKey.isNotBlank()) {
                prefs[Keys.PENGUIN_LAST_STUDY_DAY] = state.lastStudyDayKey
            }
            if (state.studyHistoryDays.isNotEmpty()) {
                prefs[Keys.PENGUIN_STUDY_HISTORY_DAYS] = state.studyHistoryDays
            }
            if (state.celebratedMilestones.isNotEmpty()) {
                prefs[Keys.PENGUIN_CELEBRATED_MILESTONES] = state.celebratedMilestones.map { it.toString() }.toSet()
            }
            if (state.lastStudyTimestamp > 0L) {
                prefs[Keys.PENGUIN_LAST_STUDY_TS] = state.lastStudyTimestamp
            }
            prefs[Keys.PENGUIN_LOST_STREAK_NOTICE] = state.lostStreakDaysNotice.coerceAtLeast(0)
            prefs[Keys.PENGUIN_FLOATING_VISIBLE] = state.floatingMascotVisible
            prefs[Keys.SOUND_ENABLED] = state.soundEnabled
        }
    }

    suspend fun buyOrEquipOutfit(outfit: PenguinOutfit): Result<Boolean> {
        var purchasedNow = false
        var errorMsg: String? = null
        context.senseiDataStore.edit { prefs ->
            val unlocked = (prefs[Keys.PENGUIN_UNLOCKED_OUTFITS] ?: emptySet()) +
                PenguinOutfit.NATURAL.id +
                PenguinOutfit.CLASSIC_DOJO.id +
                PenguinOutfit.SAKURA_KIMONO.id +
                PenguinOutfit.EL_SALVADOR_GUAYABERA.id +
                PenguinOutfit.MEXICO_CHARRO_PONCHO.id +
                PenguinOutfit.KOREA_HANBOK.id +
                PenguinOutfit.CHINA_TANG_SUIT.id
            val currentFish = (prefs[Keys.PENGUIN_FISH_COUNT] ?: 5).coerceAtLeast(0)
            if (outfit.id in unlocked) {
                prefs[Keys.PENGUIN_OUTFIT] = outfit.id
            } else if (currentFish >= outfit.costFish) {
                prefs[Keys.PENGUIN_FISH_COUNT] = currentFish - outfit.costFish
                prefs[Keys.PENGUIN_UNLOCKED_OUTFITS] = unlocked + outfit.id
                prefs[Keys.PENGUIN_OUTFIT] = outfit.id
                purchasedNow = true
            } else {
                errorMsg = "Necesitas ${outfit.costFish - currentFish} pescaditos más para desbloquear '${outfit.title}'."
            }
        }
        return errorMsg?.let { Result.failure(IllegalStateException(it)) } ?: Result.success(purchasedNow)
    }

    suspend fun buyOrEquipAccessory(accessory: PenguinAccessory): Result<Boolean> {
        var purchasedNow = false
        var errorMsg: String? = null
        context.senseiDataStore.edit { prefs ->
            val unlocked = (prefs[Keys.PENGUIN_UNLOCKED_ACCESSORIES] ?: emptySet()) + PenguinAccessory.NONE.id
            val currentFish = (prefs[Keys.PENGUIN_FISH_COUNT] ?: 5).coerceAtLeast(0)
            if (accessory.id in unlocked) {
                prefs[Keys.PENGUIN_ACCESSORY] = accessory.id
            } else if (currentFish >= accessory.costFish) {
                prefs[Keys.PENGUIN_FISH_COUNT] = currentFish - accessory.costFish
                prefs[Keys.PENGUIN_UNLOCKED_ACCESSORIES] = unlocked + accessory.id
                prefs[Keys.PENGUIN_ACCESSORY] = accessory.id
                purchasedNow = true
            } else {
                errorMsg = "Necesitas ${accessory.costFish - currentFish} pescaditos más para desbloquear '${accessory.title}'."
            }
        }
        return errorMsg?.let { Result.failure(IllegalStateException(it)) } ?: Result.success(purchasedNow)
    }

    suspend fun buyOrEquipHat(hat: PenguinHat): Result<Boolean> {
        var purchasedNow = false
        var errorMsg: String? = null
        context.senseiDataStore.edit { prefs ->
            val unlocked = (prefs[Keys.PENGUIN_UNLOCKED_HATS] ?: emptySet()) + PenguinHat.NONE.id
            val currentFish = (prefs[Keys.PENGUIN_FISH_COUNT] ?: 5).coerceAtLeast(0)
            if (hat.id in unlocked) {
                prefs[Keys.PENGUIN_HAT] = hat.id
            } else if (currentFish >= hat.costFish) {
                prefs[Keys.PENGUIN_FISH_COUNT] = currentFish - hat.costFish
                prefs[Keys.PENGUIN_UNLOCKED_HATS] = unlocked + hat.id
                prefs[Keys.PENGUIN_HAT] = hat.id
                purchasedNow = true
            } else {
                errorMsg = "Necesitas ${hat.costFish - currentFish} pescaditos más para desbloquear '${hat.title}'."
            }
        }
        return errorMsg?.let { Result.failure(IllegalStateException(it)) } ?: Result.success(purchasedNow)
    }

    suspend fun buyOrEquipScarf(scarf: PenguinScarf): Result<Boolean> {
        var purchasedNow = false
        var errorMsg: String? = null
        context.senseiDataStore.edit { prefs ->
            val unlocked = (prefs[Keys.PENGUIN_UNLOCKED_SCARVES] ?: emptySet()) + PenguinScarf.NONE.id
            val currentFish = (prefs[Keys.PENGUIN_FISH_COUNT] ?: 5).coerceAtLeast(0)
            if (scarf.id in unlocked) {
                prefs[Keys.PENGUIN_SCARF] = scarf.id
            } else if (currentFish >= scarf.costFish) {
                prefs[Keys.PENGUIN_FISH_COUNT] = currentFish - scarf.costFish
                prefs[Keys.PENGUIN_UNLOCKED_SCARVES] = unlocked + scarf.id
                prefs[Keys.PENGUIN_SCARF] = scarf.id
                purchasedNow = true
            } else {
                errorMsg = "Necesitas ${scarf.costFish - currentFish} pescaditos más para desbloquear '${scarf.title}'."
            }
        }
        return errorMsg?.let { Result.failure(IllegalStateException(it)) } ?: Result.success(purchasedNow)
    }

    suspend fun resetMascotToOriginalAppearance() {
        context.senseiDataStore.edit { prefs ->
            prefs[Keys.PENGUIN_OUTFIT] = PenguinOutfit.NATURAL.id
            prefs[Keys.PENGUIN_ACCESSORY] = PenguinAccessory.NONE.id
            prefs[Keys.PENGUIN_HAT] = PenguinHat.NONE.id
            prefs[Keys.PENGUIN_SCARF] = PenguinScarf.NONE.id
        }
    }

    suspend fun setFloatingMascotVisible(visible: Boolean) {
        context.senseiDataStore.edit { it[Keys.PENGUIN_FLOATING_VISIBLE] = visible }
    }

    suspend fun setPenguinAnimationsEnabled(enabled: Boolean) {
        context.senseiDataStore.edit { it[Keys.PENGUIN_ANIMATIONS_ENABLED] = enabled }
    }

    private fun readNotificationSettingsFrom(prefs: Preferences): PenguinNotificationSettings =
        PenguinNotificationSettings(
            enabled = prefs[Keys.NOTIF_ENABLED] ?: true,
            remind7Days = prefs[Keys.NOTIF_7D] ?: true,
            remind3Days = prefs[Keys.NOTIF_3D] ?: true,
            remind1Day = prefs[Keys.NOTIF_1D] ?: true,
            remindSameDay = prefs[Keys.NOTIF_0D] ?: true,
            reminderHour = (prefs[Keys.NOTIF_HOUR] ?: 9).coerceIn(0, 23),
            reminderMinute = (prefs[Keys.NOTIF_MINUTE] ?: 0).coerceIn(0, 59)
        )

    suspend fun upsertExamReminder(exam: PenguinExamReminder): List<PenguinExamReminder> {
        var updatedList = emptyList<PenguinExamReminder>()
        var notifSettings = PenguinNotificationSettings()
        context.senseiDataStore.edit { prefs ->
            val current = ExamReminderScheduler.decodeExamsFromJson(prefs[Keys.PENGUIN_EXAMS_JSON] ?: "[]")
            updatedList = (current.filterNot { it.id == exam.id } + exam).sortedBy { it.examDateMillis }
            prefs[Keys.PENGUIN_EXAMS_JSON] = ExamReminderScheduler.encodeExamsToJson(updatedList)
            notifSettings = readNotificationSettingsFrom(prefs)
        }
        ExamReminderScheduler.syncCacheAndReschedule(context, updatedList, notifSettings)
        return updatedList
    }

    suspend fun deleteExamReminder(examId: String): List<PenguinExamReminder> {
        var updatedList = emptyList<PenguinExamReminder>()
        var notifSettings = PenguinNotificationSettings()
        context.senseiDataStore.edit { prefs ->
            val current = ExamReminderScheduler.decodeExamsFromJson(prefs[Keys.PENGUIN_EXAMS_JSON] ?: "[]")
            updatedList = current.filterNot { it.id == examId }
            prefs[Keys.PENGUIN_EXAMS_JSON] = ExamReminderScheduler.encodeExamsToJson(updatedList)
            notifSettings = readNotificationSettingsFrom(prefs)
        }
        ExamReminderScheduler.syncCacheAndReschedule(context, updatedList, notifSettings)
        return updatedList
    }

    suspend fun replaceAllExamReminders(exams: List<PenguinExamReminder>) {
        val sorted = exams.sortedBy { it.examDateMillis }
        var notifSettings = PenguinNotificationSettings()
        context.senseiDataStore.edit { prefs ->
            prefs[Keys.PENGUIN_EXAMS_JSON] = ExamReminderScheduler.encodeExamsToJson(sorted)
            notifSettings = readNotificationSettingsFrom(prefs)
        }
        ExamReminderScheduler.syncCacheAndReschedule(context, sorted, notifSettings)
    }

    suspend fun updateNotificationSettings(settings: PenguinNotificationSettings) {
        var currentExams = emptyList<PenguinExamReminder>()
        context.senseiDataStore.edit { prefs ->
            prefs[Keys.NOTIF_ENABLED] = settings.enabled
            prefs[Keys.NOTIF_7D] = settings.remind7Days
            prefs[Keys.NOTIF_3D] = settings.remind3Days
            prefs[Keys.NOTIF_1D] = settings.remind1Day
            prefs[Keys.NOTIF_0D] = settings.remindSameDay
            prefs[Keys.NOTIF_HOUR] = settings.reminderHour.coerceIn(0, 23)
            prefs[Keys.NOTIF_MINUTE] = settings.reminderMinute.coerceIn(0, 59)
            currentExams = ExamReminderScheduler.decodeExamsFromJson(prefs[Keys.PENGUIN_EXAMS_JSON] ?: "[]")
        }
        ExamReminderScheduler.syncCacheAndReschedule(context, currentExams, settings)
    }

    suspend fun syncExamRemindersWithSystem() {
        val exams = penguinExamsFlow.first()
        val settings = notificationSettingsFlow.first()
        ExamReminderScheduler.syncCacheAndReschedule(context, exams, settings)
    }

    fun sendTestExamReminder(nearestExam: PenguinExamReminder?): Boolean {
        if (!ExamReminderScheduler.hasNotificationPermission(context)) return false
        ExamReminderScheduler.sendTestNotification(context, nearestExam)
        return true
    }

    val smartReviewReminderSettingsFlow: Flow<SmartReviewReminderSettings> =
        context.senseiDataStore.data.map { prefs ->
            SmartReviewReminderSettings(
                enabled = prefs[Keys.SMART_REVIEW_REMINDER_ENABLED] ?: false,
                hour = (prefs[Keys.SMART_REVIEW_REMINDER_HOUR] ?: 19).coerceIn(0, 23),
                minute = (prefs[Keys.SMART_REVIEW_REMINDER_MINUTE] ?: 0).coerceIn(0, 59)
            )
        }

    suspend fun updateSmartReviewReminderSettings(settings: SmartReviewReminderSettings) {
        val safeHour = settings.hour.coerceIn(0, 23)
        val safeMinute = settings.minute.coerceIn(0, 59)
        context.senseiDataStore.edit { prefs ->
            prefs[Keys.SMART_REVIEW_REMINDER_ENABLED] = settings.enabled
            prefs[Keys.SMART_REVIEW_REMINDER_HOUR] = safeHour
            prefs[Keys.SMART_REVIEW_REMINDER_MINUTE] = safeMinute
        }
        SmartReviewReminderScheduler.scheduleDaily(
            context = context,
            enabled = settings.enabled,
            hour = safeHour,
            minute = safeMinute
        )
    }

    suspend fun updateSoundSettings(settings: PenguinSoundSettings) {
        context.senseiDataStore.edit { prefs ->
            prefs[Keys.SOUND_ENABLED] = settings.enabled
            prefs[Keys.SOUND_VOLUME] = settings.volume.coerceIn(0f, 1f)
            prefs[Keys.SOUND_GREETING_ON_LAUNCH] = settings.greetingSoundOnLaunch
        }
    }
}
