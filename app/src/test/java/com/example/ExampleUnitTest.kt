package com.example

import com.example.model.PenguinMascotState
import com.example.model.PenguinPhraseBank
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun addition_isCorrect() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun lessonFishReward_matchesOneToSixAndSevenToTenRules() {
        assertEquals(0, PenguinMascotState.calculateLessonFishReward(0f))
        assertEquals(0, PenguinMascotState.calculateLessonFishReward(0.9f))
        assertEquals(1, PenguinMascotState.calculateLessonFishReward(1.0f))
        assertEquals(1, PenguinMascotState.calculateLessonFishReward(5.0f))
        assertEquals(1, PenguinMascotState.calculateLessonFishReward(6.9f))
        assertEquals(5, PenguinMascotState.calculateLessonFishReward(7.0f))
        assertEquals(5, PenguinMascotState.calculateLessonFishReward(10.0f))
    }

    @Test
    fun penguinPhraseBank_hasRichContextualPhrasesAndNeverRepeatsBackToBack() {
        val allUnique = buildSet {
            addAll(PenguinPhraseBank.launchGreetings)
            addAll(PenguinPhraseBank.petPhrases)
            addAll(PenguinPhraseBank.feedPhrases)
            addAll(PenguinPhraseBank.hungryPhrases)
            addAll(PenguinPhraseBank.fullBelliesPhrases)
            addAll(PenguinPhraseBank.highMoodPhrases)
            addAll(PenguinPhraseBank.lowMoodPhrases)
            addAll(PenguinPhraseBank.morningPhrases)
            addAll(PenguinPhraseBank.afternoonPhrases)
            addAll(PenguinPhraseBank.nightPhrases)
            addAll(PenguinPhraseBank.sleepPhrases)
            addAll(PenguinPhraseBank.wakeUpPhrases)
            addAll(PenguinPhraseBank.streakContextPhrases(0))
            addAll(PenguinPhraseBank.streakContextPhrases(2))
            addAll(PenguinPhraseBank.streakContextPhrases(7))
        }
        assertTrue("Expected >= 45 phrases, got ${allUnique.size}", allUnique.size >= 45)

        val candidates = PenguinPhraseBank.contextualPhrases(
            hungerLevel = 25,
            happinessLevel = 45,
            streakDays = 4,
            isSleeping = false,
            hourOfDay = 9
        )
        var previous: String? = null
        repeat(40) {
            val next = PenguinPhraseBank.pickNonRepeating(candidates, previous)
            assertNotEquals(previous, next)
            previous = next
        }
    }
}

