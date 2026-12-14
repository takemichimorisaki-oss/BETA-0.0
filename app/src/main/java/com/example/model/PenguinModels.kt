package com.example.model

import java.util.Calendar
import kotlin.math.roundToInt

enum class PenguinAnimationAction(val label: String) {
    IDLE("Tranquilo"),
    SITTING("Sentado"),
    LOOKING_AT_USER("Mirándote"),
    WALKING("Caminando"),
    JUMPING("Saltando"),
    GREETING("Saludando"),
    DANCING("Bailando"),
    CLAPPING("Aplaudiendo"),
    EATING("Comiendo pescado"),
    SLEEPING("Durmiendo"),
    WAKING_UP("Despertando"),
    PETTED("Recibiendo caricias"),
    SAD_GENTLE("Tiernamente triste"),
    CELEBRATING("Celebrando"),
    STUDYING_REACTION("Acompañando estudio")
}

enum class WardrobeCategory(val title: String) {
    GORROS("Gorros"),
    SOMBREROS("Sombreros"),
    CAMISAS("Camisas"),
    SUETERES("Suéteres"),
    BUFANDAS("Bufandas"),
    ACCESORIOS_ESPECIALES("Accesorios especiales"),
    DISFRACES_TEMATICOS("Disfraces temáticos")
}

enum class PenguinHat(
    val id: String,
    val title: String,
    val description: String,
    val costFish: Int,
    val category: WardrobeCategory
) {
    NONE(
        id = "NONE",
        title = "Sin gorro/sombrero",
        description = "Cabecita azul natural con su copete kawaii.",
        costFish = 0,
        category = WardrobeCategory.GORROS
    ),
    KNIT_BEANIE(
        id = "KNIT_BEANIE",
        title = "Gorro Tejido Azul",
        description = "Gorro suave de punto azul celeste muy abrigador.",
        costFish = 3,
        category = WardrobeCategory.GORROS
    ),
    POMPOM_WINTER(
        id = "POMPOM_WINTER",
        title = "Gorro con Pompón",
        description = "Gorro invernal coral con pompón blanco esponjoso.",
        costFish = 5,
        category = WardrobeCategory.GORROS
    ),
    SLEEP_CAP(
        id = "SLEEP_CAP",
        title = "Gorro de Dormir",
        description = "Gorrito nocturno lila con estrellita dorada.",
        costFish = 4,
        category = WardrobeCategory.GORROS
    ),
    STUDY_BERET(
        id = "STUDY_BERET",
        title = "Boina Artística",
        description = "Sombrero boina color vino clásico de biblioteca.",
        costFish = 6,
        category = WardrobeCategory.SOMBREROS
    ),
    GRADUATION_CAP(
        id = "GRADUATION_CAP",
        title = "Birrete de Graduado",
        description = "Birrete académico con borla dorada de excelencia.",
        costFish = 12,
        category = WardrobeCategory.SOMBREROS
    );

    companion object {
        fun fromId(id: String): PenguinHat = entries.firstOrNull { it.id == id } ?: NONE
    }
}

enum class PenguinScarf(
    val id: String,
    val title: String,
    val description: String,
    val costFish: Int
) {
    NONE(
        id = "NONE",
        title = "Sin bufanda",
        description = "Cuellito libre y natural.",
        costFish = 0
    ),
    RED_DOJO_SCARF(
        id = "RED_DOJO_SCARF",
        title = "Bufanda Roja del Dojo",
        description = "Bufanda carmesí cálida y suavecita.",
        costFish = 4
    ),
    SKY_WINTER_SCARF(
        id = "SKY_WINTER_SCARF",
        title = "Bufanda Celeste Polar",
        description = "Bufanda tejida azul cielo con rayas blancas.",
        costFish = 5
    ),
    SAKURA_SCARF(
        id = "SAKURA_SCARF",
        title = "Bufanda Sakura",
        description = "Bufanda rosa pastel con toque primaveral.",
        costFish = 6
    ),
    GOLD_HONOR_SCARF(
        id = "GOLD_HONOR_SCARF",
        title = "Bufanda Dorada de Honor",
        description = "Bufanda brillante para campeones de racha.",
        costFish = 10
    );

    companion object {
        fun fromId(id: String): PenguinScarf = entries.firstOrNull { it.id == id } ?: NONE
    }
}

enum class PenguinFoodItem(
    val id: String,
    val title: String,
    val description: String,
    val costFish: Int,
    val hungerGain: Int,
    val happinessGain: Int
) {
    ORANGE_FISH(
        id = "ORANGE_FISH",
        title = "Pescadito Naranja",
        description = "El favorito de Pingüinito, fresco y crujiente.",
        costFish = 1,
        hungerGain = 25,
        happinessGain = 15
    ),
    SALMON_ONIGIRI(
        id = "SALMON_ONIGIRI",
        title = "Bento de Salmón",
        description = "Porción doble nutritiva para largas sesiones.",
        costFish = 2,
        hungerGain = 45,
        happinessGain = 20
    ),
    FISH_FEAST(
        id = "FISH_FEAST",
        title = "Banquete de Pescados",
        description = "Festín completo que llena energía y felicidad.",
        costFish = 3,
        hungerGain = 65,
        happinessGain = 25
    )
}

enum class PenguinSoundEffect {
    GREETING,
    HAPPY,
    PET,
    EAT_FISH,
    WAKE_UP,
    SLEEP,
    STREAK_CELEBRATION,
    UNLOCK_ACCESSORY,
    SAD_GENTLE
}

data class PenguinExamReminder(
    val id: String,
    val subject: String,
    val examName: String,
    val examDateMillis: Long,
    val examTimeText: String = "",
    val createdAt: Long = System.currentTimeMillis()
) {
    fun daysUntil(nowMillis: Long = System.currentTimeMillis()): Int {
        val todayStart = startOfDayMillis(nowMillis)
        val examStart = startOfDayMillis(examDateMillis)
        return ((examStart - todayStart) / 86_400_000.0).roundToInt()
    }

    fun countdownLabel(nowMillis: Long = System.currentTimeMillis()): String {
        val days = daysUntil(nowMillis)
        val timeSuffix = if (examTimeText.isNotBlank()) " a las $examTimeText" else ""
        return when {
            days < 0 -> "Finalizado hace ${-days} día(s)"
            days == 0 -> "¡Hoy es tu examen$timeSuffix!"
            days == 1 -> "¡Mañana es tu examen$timeSuffix!"
            else -> "Faltan $days días$timeSuffix"
        }
    }

    fun notificationMessageForDays(daysLeft: Int): String = when {
        daysLeft >= 7 -> "¡Hola! 🐧 Te recuerdo que faltan $daysLeft días para tu examen de $subject ($examName)."
        daysLeft == 3 -> "¡Solo quedan 3 días para $examName de $subject! ¿Estudiamos un poquito juntos?"
        daysLeft == 1 -> "¡Mañana tienes examen de $subject ($examName)! No olvides repasar."
        daysLeft == 0 -> {
            val timePart = if (examTimeText.isNotBlank()) " a las $examTimeText" else ""
            "¡Hoy es tu examen de $subject$timePart! Muchísima suerte, estoy contigo."
        }
        else -> "¡Faltan $daysLeft días para tu examen de $subject! Vamos paso a paso."
    }

    companion object {
        fun startOfDayMillis(timeMillis: Long): Long {
            val cal = Calendar.getInstance().apply {
                this.timeInMillis = timeMillis
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            return cal.timeInMillis
        }
    }
}

data class PenguinNotificationSettings(
    val enabled: Boolean = true,
    val remind7Days: Boolean = true,
    val remind3Days: Boolean = true,
    val remind1Day: Boolean = true,
    val remindSameDay: Boolean = true,
    val reminderHour: Int = 9,
    val reminderMinute: Int = 0
) {
    fun enabledDaysSet(): Set<Int> = buildSet {
        if (remind7Days) add(7)
        if (remind3Days) add(3)
        if (remind1Day) add(1)
        if (remindSameDay) add(0)
    }
}

data class PenguinSoundSettings(
    val enabled: Boolean = true,
    val volume: Float = 0.70f,
    val greetingSoundOnLaunch: Boolean = false
)

object PenguinPhraseBank {
    val streakMilestones = listOf(3, 7, 15, 30, 100)

    val launchGreetings = listOf(
        "¡Holaaa! ¡Qué bueno verte! 🐧",
        "¿Estudiamos juntos hoy?",
        "¡Listo para acompañarte con tus apuntes!",
        "¡Vamos! ¡Tú puedes con todo lo que te propongas!",
        "¡Me encanta cuando aprendemos juntos!"
    )

    val petPhrases = listOf(
        "¡Pío pío! Qué caricia tan suavecita ♥",
        "¡Jeje, eso se siente muy bonito! ♥",
        "¡Gracias por mimarme! Ahora tengo más ánimo ♥",
        "¡Me encanta pasar tiempo contigo! ♥"
    )

    val feedPhrases = listOf(
        "¡Ñam ñam! ¡Qué delicioso pescadito naranja! 🐟",
        "¡Un pescadito para mí, qué rico! ¡Gracias! 🐟",
        "¡Mmm, riquísimo! Ya tengo energía para estudiar ✨"
    )

    val hungryPhrases = listOf(
        "¡Un pescadito para mí, por favor! 🐟",
        "¡Pío! Mi pancita pide un pescadito naranja..."
    )

    val sleepPhrases = listOf(
        "Zzz... creo que hoy no hemos estudiado mucho",
        "Zzz... descansando las alitas hasta que volvamos a repasar"
    )

    val wakeUpPhrases = listOf(
        "¡Despierta! ¡Tenemos conocimientos que conquistar!",
        "¡Ya desperté! Qué alegría verte de vuelta para estudiar 🐧✨"
    )

    val studyEncouragements = listOf(
        "¡Estoy muy orgulloso de ti!",
        "¡Me encanta cuando aprendemos!",
        "¡Paso a paso lo estás logrando!",
        "¡Nuestra racha sigue creciendo!"
    )

    fun streakMilestonePhrase(days: Int): String = when (days) {
        3 -> "¡3 días seguidos estudiando! ¡Gran comienzo de racha! 🔥"
        7 -> "¡Una semana entera! 7 días de racha imparable 🔥🐧"
        15 -> "¡15 días consecutivos! ¡Eres un ejemplo de constancia! ✨"
        30 -> "¡30 DÍAS DE RACHA! ¡Todo un mes aprendiendo juntos! 🏆"
        100 -> "¡100 DÍAS DE RACHA! ¡Nivel legendario alcanzado! 👑🔥"
        else -> "¡Nuestra racha sigue creciendo: $days días! 🔥"
    }

    fun gentleStreakLostPhrase(previousDays: Int): String =
        "Pausamos nuestra racha de $previousDays días... No te preocupes, pasa a veces. ¡Hoy podemos empezar una nueva juntos! 💙"
}
