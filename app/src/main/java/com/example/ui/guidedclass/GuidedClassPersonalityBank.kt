package com.example.ui.guidedclass

import com.example.model.AiPersonality

/**
 * Nivel de conocimiento previo declarado por el estudiante al iniciar una clase guiada.
 * Se conserva únicamente en memoria para la sesión de clase actual.
 */
enum class PriorKnowledgeLevel(
    val id: String,
    val label: String,
    val shortBadge: String,
    val minQuestionsPerBlock: Int,
    val maxQuestionsPerBlock: Int
) {
    ALREADY_STUDIED(
        id = "already_studied",
        label = "Sí, lo estudié",
        shortBadge = "Repaso exigente",
        minQuestionsPerBlock = 2,
        maxQuestionsPerBlock = 2
    ),
    SKIMMED(
        id = "skimmed",
        label = "Lo leí por encima",
        shortBadge = "Puntos clave y profundidad",
        minQuestionsPerBlock = 2,
        maxQuestionsPerBlock = 3
    ),
    NOT_READ(
        id = "not_read",
        label = "No lo he leído",
        shortBadge = "Desde cero",
        minQuestionsPerBlock = 3,
        maxQuestionsPerBlock = 3
    )
}

/**
 * Banco local de frases diferenciadas por personalidad (sin repetir consecutivamente y sin humillar).
 * Toshiro: catedrático implacable, formal, directo y breve.
 * Sofi: paciente, cálida, cercana, guía con pistas y analogías cotidianas.
 * Marco: el de los trucos, amigable, humor ligero, mnemotecnias y casos curiosos.
 */
class GuidedClassPhraseSelector {

    private val lastIndexByKey = mutableMapOf<String, Int>()

    private fun pickNonRepeating(key: String, pool: List<String>): String {
        if (pool.isEmpty()) return ""
        if (pool.size == 1) return pool.first()
        val prev = lastIndexByKey[key]
        val candidates = pool.indices.filter { it != prev }
        val chosen = candidates.random()
        lastIndexByKey[key] = chosen
        return pool[chosen]
    }

    fun preClassQuestion(tutor: AiPersonality): String = when (tutor) {
        AiPersonality.STRICT_DRILL -> pickNonRepeating(
            "pre_toshiro",
            listOf(
                "Antes de abrir el pizarrón, contésteme con honestidad: ¿ya estudió este material?",
                "Sin rodeos antes de empezar la sesión: ¿ya estudió este material?",
                "Necesito saber con qué base llegamos hoy. ¿Ya estudió este material?"
            )
        )
        AiPersonality.CALM_MENTOR -> pickNonRepeating(
            "pre_sofi",
            listOf(
                "Antes de comenzar, cuéntame con confianza: ¿ya estudiaste este material?",
                "Para ir al ritmo que mejor te ayude hoy: ¿ya estudiaste este material?",
                "Hola, me alegra que estés aquí. ¿Ya estudiaste este material?"
            )
        )
        AiPersonality.OPTIMISTIC_COACH -> pickNonRepeating(
            "pre_marco",
            listOf(
                "Antes de sacar mis trucos de memoria, dime la verdad: ¿ya estudiaste este material?",
                "Vamos a calentar motores. ¿Ya estudiaste este material o arrancamos desde cero?",
                "Dime cómo venimos hoy para ajustar el ritmo: ¿ya estudiaste este material?"
            )
        )
    }

    fun openingMessage(tutor: AiPersonality, level: PriorKnowledgeLevel): String {
        val greeting = when (tutor) {
            AiPersonality.STRICT_DRILL -> when (level) {
                PriorKnowledgeLevel.NOT_READ -> pickNonRepeating(
                    "scold_toshiro",
                    listOf(
                        "No se presenta a una clase sin haber leído el material. Empezamos desde cero, y exijo atención total en cada bloque.",
                        "Llegar sin leer no es un hábito aceptable en este nivel. Corrija eso en la próxima sesión; hoy lo explico desde la base con rigor.",
                        "Esa falta de preparación se nota después en el examen. Ahora preste atención absoluta porque construimos todo desde cero."
                    )
                )
                PriorKnowledgeLevel.SKIMMED -> pickNonRepeating(
                    "greet_skim_toshiro",
                    listOf(
                        "Bien, tiene una idea general. Iremos directo a lo esencial y profundizaremos en lo más exigente.",
                        "Leer por encima no basta para responder bien. Aseguremos los conceptos clave y las conexiones difíciles."
                    )
                )
                PriorKnowledgeLevel.ALREADY_STUDIED -> pickNonRepeating(
                    "greet_study_toshiro",
                    listOf(
                        "Excelente. Omitimos lo básico y pasamos a razonamiento, aplicaciones y casos más exigentes.",
                        "Si ya lo estudió, demuestre dominio real. Iré directo a preguntas de análisis y aplicación."
                    )
                )
            }
            AiPersonality.CALM_MENTOR -> when (level) {
                PriorKnowledgeLevel.NOT_READ -> pickNonRepeating(
                    "scold_sofi",
                    listOf(
                        "Te confieso que lo ideal es darle una leída antes para que te resulte más ligero. No te preocupes, lo construimos paso a paso desde cero.",
                        "Ojalá puedas hojear el documento antes la próxima vez; te quitará estrés. Hoy te acompañaré con calma y ejemplos claros desde el inicio.",
                        "Ay, qué importante es llegar con una lectura previa para aprovechar mejor el tiempo. Respira tranquilo, hoy lo veremos todo desde la base."
                    )
                )
                PriorKnowledgeLevel.SKIMMED -> pickNonRepeating(
                    "greet_skim_sofi",
                    listOf(
                        "Muy bien, ya tienes el mapa general en mente. Repasemos lo esencial y detengámonos con calma en las partes difíciles.",
                        "Me alegra que ya le dieras un vistazo. Vamos a afianzar los puntos clave y aclarar los conceptos más complejos."
                    )
                )
                PriorKnowledgeLevel.ALREADY_STUDIED -> pickNonRepeating(
                    "greet_study_sofi",
                    listOf(
                        "Qué buen esfuerzo el haberlo estudiado antes. Saltemos lo elemental y practiquemos con casos y preguntas que te reten.",
                        "Se nota tu constancia. Aprovechemos esa base para analizar situaciones reales y afinar los detalles finos."
                    )
                )
            }
            AiPersonality.OPTIMISTIC_COACH -> when (level) {
                PriorKnowledgeLevel.NOT_READ -> pickNonRepeating(
                    "scold_marco",
                    listOf(
                        "Uy, hoy viniste sin calentamiento previo, ¿eh? Para la próxima dale aunque sea una hojeada; hoy nos toca armar los trucos desde cero.",
                        "Llegaste con la libreta en blanco, pero al menos fuiste sincero. No se repite la próxima vez; hoy arrancamos desde el cimiento y bien claro.",
                        "Un pequeño jalón de orejas por no leerlo antes, con cariño. Ahora sí, ponte cómodo porque vamos a fijar cada idea con ejemplos memorables."
                    )
                )
                PriorKnowledgeLevel.SKIMMED -> pickNonRepeating(
                    "greet_skim_marco",
                    listOf(
                        "Con una lectura por encima ya tenemos el borrador. Ahora lo pasamos en limpio con atajos mentales y ejemplos que no se olvidan.",
                        "Bien, ya tienes el radar encendido. Vamos directo a los puntos clave y le metemos trucos a los conceptos más pesados."
                    )
                )
                PriorKnowledgeLevel.ALREADY_STUDIED -> pickNonRepeating(
                    "greet_study_marco",
                    listOf(
                        "Eso es actitud. Como ya traes la teoría fresca, nos saltamos lo obvio y vamos con casos curiosos y retos de nivel.",
                        "Excelente base. Vamos a poner a prueba esos conocimientos con preguntas de aplicación y algún caso para pensar fuera de la caja."
                    )
                )
            }
        }
        return greeting
    }

    fun correctReaction(tutor: AiPersonality): String = when (tutor) {
        AiPersonality.STRICT_DRILL -> pickNonRepeating(
            "ok_toshiro",
            listOf(
                "Aceptable. Continuemos.",
                "Correcto. Mantenga ese nivel.",
                "Bien razonado. Siguiente punto.",
                "Preciso. No se confíe todavía.",
                "Respuesta sólida. Avanzamos."
            )
        )
        AiPersonality.CALM_MENTOR -> pickNonRepeating(
            "ok_sofi",
            listOf(
                "Vas bien, esa respuesta recoge exactamente la idea del texto.",
                "Muy bien hecho. Se nota que lo estás conectando con claridad.",
                "¡Exacto! Lo explicaste muy bien. Sigamos avanzando.",
                "Excelente paso, vas tomando mucha seguridad con este bloque.",
                "¡Así se hace! Todo va encajando."
            )
        )
        AiPersonality.OPTIMISTIC_COACH -> pickNonRepeating(
            "ok_marco",
            listOf(
                "¡Clavada! Ese truco mental sí hizo efecto.",
                "¡Punto para ti! La agarraste al vuelo.",
                "¡Exacto! Así no se te va a olvidar en el examen.",
                "Muy buena conexión, ahí se nota que estás pensando el caso.",
                "¡Excelente! Guárdala en la memoria porque esa siempre suma puntos."
            )
        )
    }

    fun wrongReaction(
        tutor: AiPersonality,
        retryAttempt: Int,
        isFinalReveal: Boolean
    ): String {
        if (isFinalReveal) {
            return when (tutor) {
                AiPersonality.STRICT_DRILL -> pickNonRepeating(
                    "reveal_toshiro",
                    listOf(
                        "Se agotaron los reintentos. No deje este vacío sin corregir: esta es la respuesta exacta según el documento.",
                        "Tras dos reintentos, queda evidente que debe reforzar este punto. Revise la respuesta correcta con atención."
                    )
                )
                AiPersonality.CALM_MENTOR -> pickNonRepeating(
                    "reveal_sofi",
                    listOf(
                        "Gracias por intentarlo varias veces. Te muestro la respuesta correcta con calma para que te quede completamente clara.",
                        "No te desanimes, algunos conceptos requieren verlos una vez más. Aquí tienes la explicación correcta del documento."
                    )
                )
                AiPersonality.OPTIMISTIC_COACH -> pickNonRepeating(
                    "reveal_marco",
                    listOf(
                        "A veces un dato se pone terco, pero ya lo atrapamos. Aquí está la respuesta exacta para que la fijes bien.",
                        "Buen intento tras intentar varias veces. Mira la respuesta correcta y quédate con este truco para recordarla."
                    )
                )
            }
        }
        return when (tutor) {
            AiPersonality.STRICT_DRILL -> if (retryAttempt == 0) {
                pickNonRepeating(
                    "bad1_toshiro",
                    listOf(
                        "Incorrecto. No puedo dejar pasar ese error. Observe otro ejemplo distinto y vuelva a responder.",
                        "Respuesta insuficiente. Analice este segundo ejemplo del mismo principio y corrija.",
                        "No responde con precisión. Revise el enfoque con un ejemplo diferente e inténtelo de nuevo."
                    )
                )
            } else {
                pickNonRepeating(
                    "bad2_toshiro",
                    listOf(
                        "Sigue siendo incorrecto. Es su último reintento: lea el ejemplo nuevo y conteste con exactitud.",
                        "Todavía falla el punto central. Piense con rigor antes de este último intento."
                    )
                )
            }
            AiPersonality.CALM_MENTOR -> if (retryAttempt == 0) {
                pickNonRepeating(
                    "bad1_sofi",
                    listOf(
                        "Casi, vas por buen camino pero falta precisar un detalle. Mira otro ejemplo cotidiano y una pista para que lo vuelvas a intentar.",
                        "No pasa nada, vamos paso a paso. Te doy una pista y un ejemplo distinto para guiarte antes de responder de nuevo.",
                        "Tómate un respiro; revisemos la idea desde otro ángulo con esta pista y un ejemplo nuevo."
                    )
                )
            } else {
                pickNonRepeating(
                    "bad2_sofi",
                    listOf(
                        "Estás muy cerca de verlo. Aquí va una pista más directa y otro ejemplo; inténtalo una vez más con calma.",
                        "Vamos una última vez juntos antes de mostrarte la respuesta: apóyate en esta pista."
                    )
                )
            }
            AiPersonality.OPTIMISTIC_COACH -> if (retryAttempt == 0) {
                pickNonRepeating(
                    "bad1_marco",
                    listOf(
                        "¡Se escapó por poquito! Vamos a mirarlo con otro ejemplo distinto para enganchar la idea.",
                        "Buen disparo, pero pegó en el poste. Prueba con esta comparación nueva y lánzala otra vez.",
                        "Cambiemos de ángulo para que haga clic. Checa este ejemplo distinto y reintenta."
                    )
                )
            } else {
                pickNonRepeating(
                    "bad2_marco",
                    listOf(
                        "Último intento antes de abrir el telón. Mira el ejemplo nuevo y confía en la pista.",
                        "Ya casi cae. Una mirada rápida al ejemplo alterno y dame tu mejor versión."
                    )
                )
            }
        }
    }

    fun farewell(tutor: AiPersonality): String = when (tutor) {
        AiPersonality.STRICT_DRILL -> pickNonRepeating(
            "bye_toshiro",
            listOf(
                "Concluimos la sesión. Repase sus fallos en cuanto pueda y no vuelva a bajar el estándar.",
                "Buen cierre. La teoría vista hoy debe quedar firme antes de su próxima evaluación.",
                "Fin de la clase. Todo punto fallado queda programado para repaso; asegúrese de dominarlo."
            )
        )
        AiPersonality.CALM_MENTOR -> pickNonRepeating(
            "bye_sofi",
            listOf(
                "Me dio mucho gusto acompañarte hoy. Lo hiciste con calma y constancia; descansa y repasa un poco mañana.",
                "¡Terminamos! Qué bueno ver cómo avanzaste paso a paso. Cada bloque cuenta muchísimo.",
                "Excelente trabajo hoy. Llevarte claras estas ideas ya es un gran avance; aquí sigo cuando quieras repasar."
            )
        )
        AiPersonality.OPTIMISTIC_COACH -> pickNonRepeating(
            "bye_marco",
            listOf(
                "¡Clase cerrada con broche de oro! Llévate tus trucos en el bolsillo y repasa los puntos que marcamos.",
                "¡Misión cumplida! Te luciste aguantando hasta las preguntas finales. Nos vemos en la próxima ronda.",
                "¡Buen trabajo! Ya tienes el mapa mental listo; dale una vuelta rápida mañana para sellarlo."
            )
        )
    }

    fun closingQuestionsIntro(tutor: AiPersonality): String = when (tutor) {
        AiPersonality.STRICT_DRILL ->
            "Antes de retirarse, un resumen de cierre y tres preguntas finales sobre toda la clase."
        AiPersonality.CALM_MENTOR ->
            "Para cerrar con tranquilidad, aquí tienes un resumen de lo visto y tres preguntas finales sobre toda la clase."
        AiPersonality.OPTIMISTIC_COACH ->
            "¡Llegamos al cierre! Te dejo un resumen rápido y tres preguntas finales para sellar toda la clase."
    }

    fun personaInstructionForClass(
        tutor: AiPersonality,
        priorKnowledge: PriorKnowledgeLevel,
        profanityIntensity: Int
    ): String {
        val levelRule = when (priorKnowledge) {
            PriorKnowledgeLevel.NOT_READ ->
                "NIVEL DE CONOCIMIENTO PREVIO: NO LO HA LEÍDO. " +
                    "Al inicio incluye un regaño breve de 1 a 2 frases (acorde a tu carácter, serio/firme pero SIN humillar jamás). " +
                    "Después enseña desde cero como un docente de alto nivel: lenguaje claro, analogías útiles, conceptos en orden lógico y un ejemplo por cada idea importante. " +
                    "Genera exactamente 3 preguntas cortas de atención que evalúen SOLO lo recién explicado en este bloque."
            PriorKnowledgeLevel.SKIMMED ->
                "NIVEL DE CONOCIMIENTO PREVIO: LO LEYÓ POR ENCIMA. " +
                    "Explica lo esencial, repasa los puntos clave y profundiza en los conceptos más difíciles de este bloque. " +
                    "Genera entre 2 y 3 preguntas cortas de atención que evalúen SOLO lo recién explicado en este bloque."
            PriorKnowledgeLevel.ALREADY_STUDIED ->
                "NIVEL DE CONOCIMIENTO PREVIO: SÍ, LO ESTUDIÓ. " +
                    "Omite lo básico y ve directo a matices, relaciones, aplicaciones y casos más exigentes. " +
                    "Genera exactamente 2 preguntas de atención MÁS EXIGENTES (razonamiento, aplicación o caso, no memoria literal) que evalúen SOLO este bloque."
        }

        val personaVoice = when (tutor) {
            AiPersonality.STRICT_DRILL ->
                "ESTILO OBLIGATORIO DE TOSHIRO (Catedrático implacable): formal, exigente, frases cortas y directas. " +
                    "No deja pasar errores; formula preguntas de razonamiento (no repetición literal). " +
                    "Elogios escuetos ('Aceptable. Continuemos.'). Regaño seco y severo pero SIN humillar ni insultar." +
                    if (profanityIntensity >= 3) " Puedes mantener un tono muy seco y severo sin ser humillante." else ""
            AiPersonality.CALM_MENTOR ->
                "ESTILO OBLIGATORIO DE SOFI (Paciente): cálida, serena y clara. " +
                    "Usa analogías de la vida cotidiana y frases de aliento ('vas bien', 'paso a paso'). " +
                    "Cuando hay error, guía con una pista clara (`hint`) antes de revelar la respuesta. " +
                    "Regaño suave y cuidadoso, jamás humillante."
            AiPersonality.OPTIMISTIC_COACH ->
                "ESTILO OBLIGATORIO DE MARCO (El de los trucos): amigable y con humor ligero. " +
                    "Convierte conceptos en mnemotecnias, acrónimos, comparaciones o mini rimas (`mnem` y `ex`). " +
                    "Pregunta con ejemplos curiosos o casos cortos. " +
                    "Regaño juguetón pero claro, jamás humillante."
        }

        return "$personaVoice\n\n$levelRule"
    }
}
