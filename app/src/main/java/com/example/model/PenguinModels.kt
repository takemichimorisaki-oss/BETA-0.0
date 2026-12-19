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
    BABY_CALL,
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
        "¡Holaaa! ¡Pío! ¡Qué alegría verte por aquí! 🐧",
        "¡Pío pío! ¿Estudiamos un ratito juntos hoy?",
        "¡Aquí estoy! Listo para acompañarte con tus apuntes ✨",
        "¡Vamos, tú puedes con todo lo que te propongas hoy!",
        "¡Me hace súper feliz aprender contigo!"
    )

    val petPhrases = listOf(
        "¡Pío pío! Qué caricia tan calentita ♥",
        "¡Jeje, me haces cosquillitas en las alitas! ♥",
        "¡Qué mimos tan ricos! Ya tengo más energía ♥",
        "¡Abrazos de pingüinito para ti! ♥",
        "¡Me derrito de ternura cuando me mimas así! ♥"
    )

    val feedPhrases = listOf(
        "¡Ñam ñam! ¡Qué delicioso pescadito! 🐟",
        "¡Pío! Gracias por alimentarme tan rico 🐟",
        "¡Mmm, pancita feliz y lista para estudiar! ✨",
        "¡Qué banquete tan sabroso! ¡Eres lo mejor! 🐟",
        "¡Ñam! Con este pescadito aprendo el doble 💙"
    )

    val hungryPhrases = listOf(
        "¡Pío! Mi pancita ruge... ¿me das 1 pescadito? 🐟",
        "¡Tengo un poquitín de hambre! Un pez me daría fuerzas 🐟",
        "¡Pío pío! Con un pescadito vuelvo a estar al 100% 🐟",
        "¿Habrá un pescadito naranja por ahí para mí? 🥺",
        "Completa una lección y ganamos pescaditos juntos 🐟",
        "Mis alitas piden energía... ¡un snack de pez, porfa! 🐟"
    )

    val fullBelliesPhrases = listOf(
        "¡Mi pancita está llenita y contenta! ✨",
        "¡Qué bien comí! Estoy listo para repasar sin parar 🐧",
        "¡Con tanta energía me siento invencible hoy! 💪",
        "¡Pancita llena, pingüinito feliz! ¿Qué tema vemos?",
        "Estoy súper satisfecho y atento a tu estudio 📚"
    )

    val highMoodPhrases = listOf(
        "¡Hoy brillo de alegría estudiando contigo! ✨",
        "¡Estoy tan feliz que quiero dar brinquitos! 🐧",
        "¡Qué buen equipo hacemos tú y yo!",
        "¡Ánimo al máximo! Nada nos detiene hoy 💙",
        "¡Pío! Contigo hasta lo difícil se siente fácil ✨"
    )

    val lowMoodPhrases = listOf(
        "¿Me das un mimo rápido en la cabecita? ♥",
        "Un ratito juntos y un mimo me suben el ánimo 🥺",
        "Hoy estoy un poquito bajito de ánimo... ¡acompáñame!",
        "¿Jugamos y repasamos un par de tarjetas juntos? 💙",
        "Con una caricia tuya vuelvo a sonreír enseguida ♥"
    )

    val morningPhrases = listOf(
        "¡Buenos días! Empecemos la mañana aprendiendo bonito ☀️",
        "¡Desperté tempranito para estudiar contigo! 🌅",
        "Un repasito mañanero y el día ya es nuestro ✨",
        "¡Pío! Café o tecito para ti, y pescadito para mí ☀️",
        "La mañana es perfecta para sumar a la racha 🔥"
    )

    val afternoonPhrases = listOf(
        "¡Buenas tardes! ¿Hacemos una ronda corta de repaso? 🌤️",
        "¡A mitad del día un estudio contigo sabe mejor! 🐧",
        "¿Cómo va tu tarde? Yo aquí cuidando tus apuntes 📚",
        "Diez minutitos esta tarde hacen una gran diferencia ✨",
        "¡Pío! Vamos con buen ritmo esta tarde 💪"
    )

    val nightPhrases = listOf(
        "¡Buenas noches! Estudiamos tranquilos bajo la luna 🌙",
        "Un último repaso suavecito antes de descansar ✨",
        "¡Pío! No te desveles mucho, pero aquí sigo contigo 🌙",
        "En la calma de la noche todo se queda mejor grabado 🦉",
        "Luego de repasar un poquito, toca descansar bonito 💙"
    )

    val sleepPhrases = listOf(
        "Zzz... hace tiempito no repasamos, aquí sigo esperándote",
        "Zzz... soñando con pescaditos hasta que volvamos a estudiar",
        "Zzz... mis alitas descansan mientras regresas al dojo 🌙",
        "Zzz... ¡pío dormidito! Tócame para despertar ✨",
        "Zzz... guardo tus apuntes calentitos hasta que vuelvas 🐧"
    )

    val wakeUpPhrases = listOf(
        "¡Desperté! ¡Pío! Qué alegría verte de vuelta 🐧✨",
        "¡Ya abrí los ojitos! ¿Conquistamos un tema juntos?",
        "¡Yupi, volviste! Me estiró las alitas y arrancamos 💪"
    )

    val studyEncouragements = listOf(
        "¡Estoy muy orgulloso de ti!",
        "¡Me encanta cuando aprendemos juntos!",
        "¡Paso a paso lo estás logrando!",
        "¡Nuestra racha sigue creciendo!"
    )

    val tapShortPhrases = listOf(
        "¡Pío! ¡Listos!",
        "¡Hola! ¿Repasamos?",
        "¡Brinco de energía!",
        "¡A darle hoy!",
        "¡Qué buen ritmo!",
        "¡Aquí sigo contigo!"
    )

    val petHappyPhrases = listOf(
        "¡Jiji, me encanta!",
        "¡Qué feliz me haces! ♥",
        "¡Más mimos, pío pío!",
        "¡Cosquillas en las alitas!",
        "¡Súper recargado! ♥"
    )

    val focusedPhrases = listOf(
        "Modo enfoque activo.",
        "Tú concéntrate, yo cuido.",
        "Respira y lee con calma.",
        "Vamos por esa respuesta."
    )

    val correctCelebratePhrases = listOf(
        "¡Bien hecho! ¡Toma confeti!",
        "¡Acertaste! ¡Un pescadito!",
        "¡Brutal! ¡Así se hace!",
        "¡Pío campeón! ¡Sigue así!"
    )

    val wrongEncouragePhrases = listOf(
        "Uy, casi... ¡tú puedes!",
        "No pasa nada, aprende y sigue.",
        "¡Ánimo! La próxima cae.",
        "Error hoy, acierto mañana."
    )

    val yawnPhrases = listOf(
        "Bostezooo... ¿un repasito?",
        "Mmm... tengo sueñito sin estudiar.",
        "¿Estudiamos 5 min antes de dormir?",
        "¡Ay, qué flojera! Tócame y vamos."
    )

    fun streakContextPhrases(days: Int): List<String> = when {
        days <= 0 -> listOf(
            "¡Hoy es un día genial para iniciar una nueva racha! 🔥",
            "Con una lección hoy arrancamos nuestra racha juntos ✨",
            "¡Primer pasito del día = primer día de racha! 🐧"
        )
        days in 1..2 -> listOf(
            "¡Ya llevamos $days día(s) de racha! Vamos por los 3 🔥",
            "¡Qué buen inicio de racha ($days d)! No la soltemos ✨",
            "Paso a paso sumamos: ya son $days día(s) seguidos 💙"
        )
        else -> listOf(
            "¡Llevas $days días seguidos estudiando! ¡Eres increíble! 🔥",
            "¡Racha de $days días! Me haces el pingüino más orgulloso 🏆",
            "¡$days días sin rendirte! Vamos por más juntos 🔥🐧"
        )
    }

    fun contextualPhrases(
        hungerLevel: Int,
        happinessLevel: Int,
        streakDays: Int,
        isSleeping: Boolean,
        hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    ): List<String> = buildList {
        if (isSleeping) {
            addAll(sleepPhrases)
            return@buildList
        }
        if (hungerLevel < 35) addAll(hungryPhrases) else if (hungerLevel >= 75) addAll(fullBelliesPhrases)
        if (happinessLevel < 55) addAll(lowMoodPhrases) else if (happinessLevel >= 80) addAll(highMoodPhrases)
        addAll(streakContextPhrases(streakDays))
        when (hourOfDay) {
            in 5..11 -> addAll(morningPhrases)
            in 12..18 -> addAll(afternoonPhrases)
            else -> addAll(nightPhrases)
        }
        addAll(launchGreetings)
    }

    fun pickNonRepeating(candidates: List<String>, lastPhrase: String?): String {
        val clean = candidates.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) return "¡Pío! Aquí estoy contigo 🐧"
        val filtered = if (lastPhrase != null && clean.size > 1) {
            clean.filterNot { it == lastPhrase }
        } else {
            clean
        }
        return filtered.random()
    }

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
