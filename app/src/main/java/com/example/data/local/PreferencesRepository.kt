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
import com.example.model.AiPersonality
import com.example.model.AppColorPalette
import com.example.model.PenguinAccessory
import com.example.model.PenguinMascotState
import com.example.model.PenguinOutfit
import com.example.model.TtsVoiceProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.senseiDataStore: DataStore<Preferences> by preferencesDataStore(name = "sensei_prefs")

data class UserStudyPreferences(
    val personality: AiPersonality = AiPersonality.STRICT_DRILL,
    val profanityIntensity: Int = 2, // Default 2: Toshiro severo sin filtros, configurable 0..2
    val voiceProfile: TtsVoiceProfile = TtsVoiceProfile.STRICT_TUTOR,
    val ttsEnabled: Boolean = true,
    val ttsSpeechRate: Float = 1.0f,
    val autoReadFeedback: Boolean = false,
    val syncVoiceWithPersonality: Boolean = true,
    val lastBackupTimestamp: Long = 0L,
    val colorPalette: AppColorPalette = AppColorPalette.KYOTO_NIGHT,
    val examDateMillis: Long? = null,
    val examTitle: String = "Próximo examen",
    val dailyStudyMinutes: Int = 45,
    val completedPlanDays: Set<String> = emptySet()
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val PERSONALITY = stringPreferencesKey("personality")
        val PROFANITY_INTENSITY = intPreferencesKey("profanity_intensity")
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
        val PENGUIN_UNLOCKED_OUTFITS = stringSetPreferencesKey("penguin_unlocked_outfits")
        val PENGUIN_UNLOCKED_ACCESSORIES = stringSetPreferencesKey("penguin_unlocked_accessories")
        val PENGUIN_REWARDED_ATTEMPTS = stringSetPreferencesKey("penguin_rewarded_attempts")
        val PENGUIN_STUDY_STREAK = intPreferencesKey("penguin_study_streak")
        val PENGUIN_LAST_STUDY_DAY = stringPreferencesKey("penguin_last_study_day")

        // Exam Date & Daily Study Plan
        val EXAM_DATE_MILLIS = longPreferencesKey("exam_date_millis")
        val EXAM_TITLE = stringPreferencesKey("exam_title")
        val DAILY_STUDY_MINUTES = intPreferencesKey("daily_study_minutes")
        val COMPLETED_PLAN_DAYS = stringSetPreferencesKey("completed_plan_days")
    }

    val preferencesFlow: Flow<UserStudyPreferences> = context.senseiDataStore.data.map { prefs ->
        UserStudyPreferences(
            personality = AiPersonality.fromId(prefs[Keys.PERSONALITY] ?: AiPersonality.STRICT_DRILL.id),
            profanityIntensity = (prefs[Keys.PROFANITY_INTENSITY] ?: 2).coerceIn(0, 2),
            voiceProfile = TtsVoiceProfile.fromId(prefs[Keys.VOICE_PROFILE] ?: TtsVoiceProfile.STRICT_TUTOR.id),
            ttsEnabled = prefs[Keys.TTS_ENABLED] ?: true,
            ttsSpeechRate = (prefs[Keys.TTS_SPEECH_RATE] ?: 1.0f).coerceIn(0.7f, 1.6f),
            autoReadFeedback = prefs[Keys.AUTO_READ_FEEDBACK] ?: false,
            syncVoiceWithPersonality = prefs[Keys.SYNC_VOICE] ?: true,
            lastBackupTimestamp = prefs[Keys.LAST_BACKUP] ?: 0L,
            colorPalette = AppColorPalette.fromId(prefs[Keys.COLOR_PALETTE] ?: AppColorPalette.KYOTO_NIGHT.id),
            examDateMillis = prefs[Keys.EXAM_DATE_MILLIS]?.takeIf { it > 0L },
            examTitle = prefs[Keys.EXAM_TITLE] ?: "Próximo examen",
            dailyStudyMinutes = (prefs[Keys.DAILY_STUDY_MINUTES] ?: 45).coerceIn(15, 180),
            completedPlanDays = prefs[Keys.COMPLETED_PLAN_DAYS] ?: emptySet()
        )
    }

    private fun computeEffectiveHunger(storedHunger: Int, lastFedTs: Long, now: Long): Int {
        if (lastFedTs <= 0L || now <= lastFedTs) return storedHunger.coerceIn(0, 100)
        val hoursElapsed = ((now - lastFedTs) / 3_600_000L).toInt()
        val decay = (hoursElapsed / 2) * 3
        return (storedHunger - decay).coerceIn(15, 100)
    }

    val penguinMascotFlow: Flow<PenguinMascotState> = context.senseiDataStore.data.map { prefs ->
        val unlockedOutfits = (prefs[Keys.PENGUIN_UNLOCKED_OUTFITS] ?: emptySet()) + PenguinOutfit.CLASSIC_DOJO.id
        val unlockedAccessories = (prefs[Keys.PENGUIN_UNLOCKED_ACCESSORIES] ?: emptySet()) + PenguinAccessory.NONE.id
        val lastFed = prefs[Keys.PENGUIN_LAST_FED] ?: 0L
        val storedHunger = (prefs[Keys.PENGUIN_HUNGER] ?: 75).coerceIn(0, 100)
        val effectiveHunger = computeEffectiveHunger(storedHunger, lastFed, System.currentTimeMillis())
        PenguinMascotState(
            petName = prefs[Keys.PENGUIN_NAME]?.takeIf { it.isNotBlank() } ?: "Pingüi",
            fishCount = (prefs[Keys.PENGUIN_FISH_COUNT] ?: 5).coerceAtLeast(0),
            totalFishEarned = (prefs[Keys.PENGUIN_TOTAL_FISH] ?: 5).coerceAtLeast(0),
            hungerLevel = effectiveHunger,
            happinessLevel = (prefs[Keys.PENGUIN_HAPPINESS] ?: 80).coerceIn(0, 100),
            careInteractionsCount = (prefs[Keys.PENGUIN_CARE_COUNT] ?: 0).coerceAtLeast(0),
            lastFedTimestamp = lastFed,
            equippedOutfit = PenguinOutfit.fromId(prefs[Keys.PENGUIN_OUTFIT] ?: PenguinOutfit.CLASSIC_DOJO.id),
            equippedAccessory = PenguinAccessory.fromId(prefs[Keys.PENGUIN_ACCESSORY] ?: PenguinAccessory.NONE.id),
            unlockedOutfits = unlockedOutfits,
            unlockedAccessories = unlockedAccessories,
            studyStreakDays = (prefs[Keys.PENGUIN_STUDY_STREAK] ?: 0).coerceAtLeast(0),
            lastStudyDayKey = prefs[Keys.PENGUIN_LAST_STUDY_DAY] ?: ""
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
        context.senseiDataStore.edit { it[Keys.PROFANITY_INTENSITY] = level.coerceIn(0, 2) }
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

    suspend fun setColorPalette(palette: AppColorPalette) {
        context.senseiDataStore.edit { it[Keys.COLOR_PALETTE] = palette.id }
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
            prefs[Keys.PENGUIN_STUDY_STREAK] = newStreak
            prefs[Keys.PENGUIN_LAST_STUDY_DAY] = todayKey
        }
        return newStreak
    }

    suspend fun renamePenguin(name: String) {
        val clean = name.trim().take(24).ifBlank { "Pingüi" }
        context.senseiDataStore.edit { it[Keys.PENGUIN_NAME] = clean }
    }

    suspend fun feedPenguin(fishCost: Int = 1): Result<PenguinMascotState> {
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
            if (currentFish < fishCost) {
                errorMsg = "No tienes pescaditos suficientes. Responde bien en tus sesiones o exámenes para ganar +1 pez."
                return@edit
            }
            val hungerGain = if (fishCost >= 3) 65 else 25
            val happyGain = if (fishCost >= 3) 25 else 15
            val nextFish = currentFish - fishCost
            val nextHunger = (currentHunger + hungerGain).coerceAtMost(100)
            val nextHappiness = (currentHappiness + happyGain).coerceAtMost(100)
            val nextCareCount = (prefs[Keys.PENGUIN_CARE_COUNT] ?: 0) + 1
            prefs[Keys.PENGUIN_FISH_COUNT] = nextFish
            prefs[Keys.PENGUIN_HUNGER] = nextHunger
            prefs[Keys.PENGUIN_HAPPINESS] = nextHappiness
            prefs[Keys.PENGUIN_CARE_COUNT] = nextCareCount
            prefs[Keys.PENGUIN_LAST_FED] = now
            updatedState = PenguinMascotState(
                petName = prefs[Keys.PENGUIN_NAME]?.takeIf { it.isNotBlank() } ?: "Pingüi",
                fishCount = nextFish,
                totalFishEarned = (prefs[Keys.PENGUIN_TOTAL_FISH] ?: 5).coerceAtLeast(0),
                hungerLevel = nextHunger,
                happinessLevel = nextHappiness,
                careInteractionsCount = nextCareCount,
                lastFedTimestamp = now,
                equippedOutfit = PenguinOutfit.fromId(prefs[Keys.PENGUIN_OUTFIT] ?: PenguinOutfit.CLASSIC_DOJO.id),
                equippedAccessory = PenguinAccessory.fromId(prefs[Keys.PENGUIN_ACCESSORY] ?: PenguinAccessory.NONE.id),
                unlockedOutfits = (prefs[Keys.PENGUIN_UNLOCKED_OUTFITS] ?: emptySet()) + PenguinOutfit.CLASSIC_DOJO.id,
                unlockedAccessories = (prefs[Keys.PENGUIN_UNLOCKED_ACCESSORIES] ?: emptySet()) + PenguinAccessory.NONE.id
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
            prefs[Keys.PENGUIN_NAME] = state.petName.ifBlank { "Pingüi" }
            prefs[Keys.PENGUIN_FISH_COUNT] = state.fishCount.coerceAtLeast(0)
            prefs[Keys.PENGUIN_TOTAL_FISH] = state.totalFishEarned.coerceAtLeast(state.fishCount)
            prefs[Keys.PENGUIN_HUNGER] = state.hungerLevel.coerceIn(0, 100)
            prefs[Keys.PENGUIN_HAPPINESS] = state.happinessLevel.coerceIn(0, 100)
            prefs[Keys.PENGUIN_CARE_COUNT] = state.careInteractionsCount.coerceAtLeast(0)
            prefs[Keys.PENGUIN_LAST_FED] = state.lastFedTimestamp
            prefs[Keys.PENGUIN_OUTFIT] = state.equippedOutfit.id
            prefs[Keys.PENGUIN_ACCESSORY] = state.equippedAccessory.id
            prefs[Keys.PENGUIN_UNLOCKED_OUTFITS] = state.unlockedOutfits + PenguinOutfit.CLASSIC_DOJO.id
            prefs[Keys.PENGUIN_UNLOCKED_ACCESSORIES] = state.unlockedAccessories + PenguinAccessory.NONE.id
            prefs[Keys.PENGUIN_STUDY_STREAK] = state.studyStreakDays.coerceAtLeast(0)
            if (state.lastStudyDayKey.isNotBlank()) {
                prefs[Keys.PENGUIN_LAST_STUDY_DAY] = state.lastStudyDayKey
            }
        }
    }

    suspend fun buyOrEquipOutfit(outfit: PenguinOutfit): Result<Boolean> {
        var purchasedNow = false
        var errorMsg: String? = null
        context.senseiDataStore.edit { prefs ->
            val unlocked = (prefs[Keys.PENGUIN_UNLOCKED_OUTFITS] ?: emptySet()) + PenguinOutfit.CLASSIC_DOJO.id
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
}
