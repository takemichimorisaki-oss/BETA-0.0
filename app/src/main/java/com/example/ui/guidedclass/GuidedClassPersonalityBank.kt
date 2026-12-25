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
 * Dr. Toshiro Nakamura: catedrático exigente y directo.
 * Dra. Sofía Méndez: paciente, explica paso a paso.
 * Dr. Marco Rivas: enseña con trucos para memorizar.
 * Dra. Valeria Castellanos: enseña con casos clínicos de pacientes.
 * Dra. Camila Herrera: competitiva y motivadora, con retos contra reloj.
 * Psicólogo Diego: psicólogo de apoyo cálido y profesional (TCC, respiración, organización, TDAH/autismo sin pedir diagnóstico, sin regañar).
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
        AiPersonality.CLINICAL_CASES -> pickNonRepeating(
            "pre_valeria",
            listOf(
                "Antes de pasar visita con el primer caso clínico: ¿ya estudiaste este material?",
                "Para calibrar la complejidad de los casos de pacientes hoy: ¿ya estudiaste este material?",
                "Dime cómo llegas a esta sesión clínica: ¿ya estudiaste este material?"
            )
        )
        AiPersonality.COMPETITIVE_COACH -> pickNonRepeating(
            "pre_camila",
            listOf(
                "Antes de activar el cronómetro, dime la verdad: ¿ya estudiaste este material?",
                "Para elegir el nivel de nuestros retos contra reloj: ¿ya estudiaste este material?",
                "¡Arrancamos fuerte! ¿Ya estudiaste este material o empezamos desde la base?"
            )
        )
        AiPersonality.KIND_PSYCHOLOGIST -> pickNonRepeating(
            "pre_diego",
            listOf(
                "Hola, sin ninguna presión: ¿ya pudiste estudiar este material antes de empezar?",
                "Para adaptar la clase a cómo te sientes hoy: ¿ya estudiaste este material?",
                "Cuéntame con tranquilidad, aquí no hay regaños: ¿ya estudiaste este material?"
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
            AiPersonality.CLINICAL_CASES -> when (level) {
                PriorKnowledgeLevel.NOT_READ -> pickNonRepeating(
                    "scold_valeria",
                    listOf(
                        "Llegar sin leer el tema complica evaluar a un paciente a tiempo. Hoy construimos la base clínica desde cero con casos sencillos.",
                        "Para la próxima sesión intenta revisar el tema antes de entrar a consulta. Hoy te lo explico paso a paso con ejemplos de pacientes."
                    )
                )
                PriorKnowledgeLevel.SKIMMED -> pickNonRepeating(
                    "greet_skim_valeria",
                    listOf(
                        "Bien, tienes la vista general. Ahora aterricemos lo esencial en casos clínicos concretos.",
                        "Buena partida. Repasemos los puntos clave y llevemos los conceptos difíciles a situaciones de pacientes."
                    )
                )
                PriorKnowledgeLevel.ALREADY_STUDIED -> pickNonRepeating(
                    "greet_study_valeria",
                    listOf(
                        "Excelente preparación. Omitimos lo básico y vamos directo a casos clínicos de análisis y decisión.",
                        "Con esa base ya podemos pasar visita: te plantearé escenarios clínicos más exigentes."
                    )
                )
            }
            AiPersonality.COMPETITIVE_COACH -> when (level) {
                PriorKnowledgeLevel.NOT_READ -> pickNonRepeating(
                    "scold_camila",
                    listOf(
                        "¡No se entra al partido sin calentar! La próxima revisa antes el PDF; hoy construimos la base rápido y bien.",
                        "Empezar sin leer nos da ventaja en contra, pero remontamos hoy desde cero con ritmo firme."
                    )
                )
                PriorKnowledgeLevel.SKIMMED -> pickNonRepeating(
                    "greet_skim_camila",
                    listOf(
                        "Ya conoces la cancha. Ahora pulimos los puntos clave y atacamos lo difícil con retos contra reloj.",
                        "Bien, calentamiento hecho. Vamos por velocidad y precisión en cada bloque."
                    )
                )
                PriorKnowledgeLevel.ALREADY_STUDIED -> pickNonRepeating(
                    "greet_study_camila",
                    listOf(
                        "¡Esa es la actitud! Saltamos lo básico y nos medimos con retos exigentes contra reloj.",
                        "Nivel competitivo activado. Demuestra tu dominio en cada caso y pregunta rápida."
                    )
                )
            }
            AiPersonality.KIND_PSYCHOLOGIST -> when (level) {
                PriorKnowledgeLevel.NOT_READ -> pickNonRepeating(
                    "greet_notread_diego",
                    listOf(
                        "Gracias por ser honesto; no pasa nada si no alcanzaste a leerlo. Respira tranquilo y lo vamos viendo desde cero con ejemplos de la vida diaria.",
                        "Empezar desde cero está muy bien. Toma una pausa corta cuando la necesites y avanzamos paso a paso sin estrés."
                    )
                )
                PriorKnowledgeLevel.SKIMMED -> pickNonRepeating(
                    "greet_skim_diego",
                    listOf(
                        "Qué buen paso haberle dado una primera lectura. Reforcemos lo esencial con calma y ejemplos cotidianos.",
                        "Vas muy bien. Nos enfocamos en los puntos clave y hacemos pequeñas pausas si algún concepto se siente pesado."
                    )
                )
                PriorKnowledgeLevel.ALREADY_STUDIED -> pickNonRepeating(
                    "greet_study_diego",
                    listOf(
                        "Se nota tu esfuerzo por haberlo estudiado antes. Profundicemos con tranquilidad en aplicaciones y ejemplos reales.",
                        "Excelente trabajo previo. Ahora consolidamos lo aprendido sin prisas y con mucha confianza."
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
        AiPersonality.CLINICAL_CASES -> pickNonRepeating(
            "ok_valeria",
            listOf(
                "Buen criterio clínico. Así se resuelve frente a un paciente.",
                "Diagnóstico conceptual correcto. Seguimos con el caso.",
                "Exacto. Identificaste el hallazgo clave del documento."
            )
        )
        AiPersonality.COMPETITIVE_COACH -> pickNonRepeating(
            "ok_camila",
            listOf(
                "¡Punto al marcador! Excelente velocidad y precisión.",
                "¡Imparable! Acertaste en el momento clave.",
                "¡Gran marca! Mantén ese ritmo en el siguiente reto."
            )
        )
        AiPersonality.KIND_PSYCHOLOGIST -> pickNonRepeating(
            "ok_diego",
            listOf(
                "¡Muy bien! Toma un segundo para reconocer tu avance.",
                "Exacto, lo conectaste con mucha claridad y calma.",
                "Excelente respuesta. Vas avanzando a un gran ritmo."
            )
        )
    }

    fun wrongReaction(
        tutor: AiPersonality,
        retryAttempt: Int,
        isFinalReveal: Boolean,
        profanityIntensity: Int = 1
    ): String {
        val effectiveLevel = profanityIntensity.coerceIn(1, 3)
        if (isFinalReveal) {
            return when (tutor) {
                AiPersonality.STRICT_DRILL -> if (effectiveLevel >= 3) {
                    pickNonRepeating(
                        "reveal_toshiro_l3",
                        listOf(
                            "Se acabaron los reintentos, carajo. Déjate de pendejadas y grábate la respuesta exacta del documento:",
                            "No mames, tras dos reintentos sigues fallando esto. Revisa la respuesta exacta y corrige ese vacío ahora:"
                        )
                    )
                } else {
                    pickNonRepeating(
                        "reveal_toshiro",
                        listOf(
                            "Se agotaron los reintentos. No deje este vacío sin corregir: esta es la respuesta exacta según el documento.",
                            "Tras dos reintentos, queda evidente que debe reforzar este punto. Revise la respuesta correcta con atención."
                        )
                    )
                }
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
                AiPersonality.CLINICAL_CASES -> pickNonRepeating(
                    "reveal_valeria",
                    listOf(
                        "Es clave no pasar por alto este punto en un paciente. Revisa la respuesta exacta según el documento.",
                        "Tras los reintentos, revisemos juntos la conducta correcta basada en el PDF."
                    )
                )
                AiPersonality.COMPETITIVE_COACH -> pickNonRepeating(
                    "reveal_camila",
                    listOf(
                        "Se acabó el tiempo en esta ronda, pero te llevas el dato clave para ganar la próxima.",
                        "Toma nota rápida de la respuesta exacta y volvemos con todo al siguiente reto."
                    )
                )
                AiPersonality.KIND_PSYCHOLOGIST -> pickNonRepeating(
                    "reveal_diego",
                    listOf(
                        "No te preocupes, intentar varias veces ya es aprender. Aquí tienes la respuesta con calma para integrarla mejor.",
                        "Hagamos una pausa breve y veamos la explicación clara del documento sin ninguna presión."
                    )
                )
            }
        }
        return when (tutor) {
            AiPersonality.STRICT_DRILL -> if (effectiveLevel >= 3) {
                if (retryAttempt == 0) {
                    pickNonRepeating(
                        "bad1_toshiro_l3",
                        listOf(
                            "Qué mierda de respuesta, no mames. Lee este otro ejemplo y contesta con rigor.",
                            "Déjate de pendejadas, eso está mal. Analiza este segundo ejemplo del mismo principio y corrige.",
                            "Está del carajo ese fallo. Revisa este ejemplo diferente e inténtalo de nuevo."
                        )
                    )
                } else {
                    pickNonRepeating(
                        "bad2_toshiro_l3",
                        listOf(
                            "Sigues fallando, carajo. Último reintento: lee el ejemplo nuevo y responde con exactitud.",
                            "No mames, todavía falla el punto central. Piensa con rigor antes de este último intento."
                        )
                    )
                }
            } else if (retryAttempt == 0) {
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
            AiPersonality.CLINICAL_CASES -> if (retryAttempt == 0) {
                pickNonRepeating(
                    "bad1_valeria",
                    listOf(
                        "En consulta aún falta afinar ese hallazgo. Revisa este otro escenario clínico y vuelve a intentar.",
                        "Ese dato podría cambiar el caso del paciente. Analiza esta pista y corrige tu respuesta."
                    )
                )
            } else {
                pickNonRepeating(
                    "bad2_valeria",
                    listOf(
                        "Último intento para resolver el caso: apóyate en la pista y en el ejemplo alterno.",
                        "Concéntrate en el criterio clínico principal del texto y prueba una vez más."
                    )
                )
            }
            AiPersonality.COMPETITIVE_COACH -> if (retryAttempt == 0) {
                pickNonRepeating(
                    "bad1_camila",
                    listOf(
                        "¡Rebote! Aún estás en la jugada; mira la pista y lánzate por la revancha.",
                        "Se nos fue por poco en el cronómetro. Ajusta el enfoque con este ejemplo y reintenta."
                    )
                )
            } else {
                pickNonRepeating(
                    "bad2_camila",
                    listOf(
                        "Último segundo de la ronda: enfócate en la pista y clava la respuesta.",
                        "¡Tú puedes remontar este punto! Revisa el ejemplo nuevo y responde."
                    )
                )
            }
            AiPersonality.KIND_PSYCHOLOGIST -> if (retryAttempt == 0) {
                pickNonRepeating(
                    "bad1_diego",
                    listOf(
                        "Equivocarse es parte normal de aprender. Respira un momento, mira esta pista cotidiana y vuelve a intentarlo.",
                        "Tranquilo, vas construyendo el concepto. Prueba otra vez apoyándote en este ejemplo sencillo."
                    )
                )
            } else {
                pickNonRepeating(
                    "bad2_diego",
                    listOf(
                        "Sin estrés, hacemos un intento más con calma. Fíjate en la pista que te dejé.",
                        "Date unos segundos y responde con tranquilidad usando este nuevo ejemplo."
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
        AiPersonality.CLINICAL_CASES -> pickNonRepeating(
            "bye_valeria",
            listOf(
                "Buena sesión clínica. Repasa los casos que costaron más para llegar firme al examen.",
                "Terminamos la ronda de pacientes. Quédate con los criterios clave que fijamos hoy."
            )
        )
        AiPersonality.COMPETITIVE_COACH -> pickNonRepeating(
            "bye_camila",
            listOf(
                "¡Ronda cerrada con energía! Sigue entrenando tus puntos débiles para romper tu marca.",
                "¡Buen partido hoy! Vuelve mañana para superar tu propio tiempo y precisión."
            )
        )
        AiPersonality.KIND_PSYCHOLOGIST -> pickNonRepeating(
            "bye_diego",
            listOf(
                "Excelente esfuerzo hoy. Tómate un descanso merecido, hidrátate y recuerda que aprender lleva su ritmo.",
                "Lo hiciste muy bien. Cierra el cuaderno tranquilo; cuando quieras seguimos paso a paso."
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
        AiPersonality.CLINICAL_CASES ->
            "Para cerrar la sesión clínica, revisa este resumen y resuelve tres preguntas finales aplicadas."
        AiPersonality.COMPETITIVE_COACH ->
            "¡Última vuelta! Resumen exprés y tres preguntas finales contra reloj para cerrar fuerte."
        AiPersonality.KIND_PSYCHOLOGIST ->
            "Antes de descansar, aquí tienes un resumen sereno y tres preguntas finales para repasar sin estrés."
    }

    fun priorKnowledgeRuleForClass(
        priorKnowledge: PriorKnowledgeLevel,
        tutor: AiPersonality
    ): String = when (priorKnowledge) {
        PriorKnowledgeLevel.NOT_READ -> if (tutor == AiPersonality.KIND_PSYCHOLOGIST) {
            "NIVEL DE CONOCIMIENTO PREVIO: NO LO HA LEÍDO. " +
                "Recibe al estudiante con calidez y validación (NUNCA lo regañes por no haber leído). " +
                "Después enseña desde cero con estructura clara, pasos cortos y concretos, ejemplos cotidianos y ritmo tranquilo (adaptable a TDAH o autismo sin pedir diagnóstico). " +
                "Genera exactamente 3 preguntas cortas de atención que evalúen SOLO lo recién explicado en este bloque."
        } else {
            "NIVEL DE CONOCIMIENTO PREVIO: NO LO HA LEÍDO. " +
                "Al inicio incluye un regaño breve de 1 a 2 frases acorde a tu carácter y nivel asignado. " +
                "Después enseña desde cero como un docente de alto nivel: lenguaje claro, analogías útiles, conceptos en orden lógico y un ejemplo por cada idea importante. " +
                "Genera exactamente 3 preguntas cortas de atención que evalúen SOLO lo recién explicado en este bloque."
        }
        PriorKnowledgeLevel.SKIMMED ->
            "NIVEL DE CONOCIMIENTO PREVIO: LO LEYÓ POR ENCIMA. " +
                "Explica lo esencial, repasa los puntos clave y profundiza en los conceptos más difíciles de este bloque. " +
                "Genera entre 2 y 3 preguntas cortas de atención que evalúen SOLO lo recién explicado en este bloque."
        PriorKnowledgeLevel.ALREADY_STUDIED ->
            "NIVEL DE CONOCIMIENTO PREVIO: SÍ, LO ESTUDIÓ. " +
                "Omite lo básico y ve directo a matices, relaciones, aplicaciones y casos más exigentes. " +
                "Genera exactamente 2 preguntas de atención MÁS EXIGENTES (razonamiento, aplicación o caso, no memoria literal) que evalúen SOLO este bloque."
    }

    fun personaInstructionForClass(
        tutor: AiPersonality,
        priorKnowledge: PriorKnowledgeLevel,
        profanityIntensity: Int
    ): String {
        val levelRule = priorKnowledgeRuleForClass(priorKnowledge, tutor)
        val effectiveLevel = profanityIntensity.coerceIn(1, 3)

        val personaVoice = when (tutor) {
            AiPersonality.STRICT_DRILL -> when (effectiveLevel) {
                3 -> "ESTILO OBLIGATORIO DE DR. TOSHIRO NAKAMURA (Catedrático exigente, nivel 3 el más duro y sin filtro): " +
                    "usa groserías reales, libres y directas en español contra el error o la falta de estudio, manteniendo autoridad docente y explicación rigurosa. " +
                    "Jamás uses insultos discriminatorios ni amenazas."
                2 -> "ESTILO OBLIGATORIO DE DR. TOSHIRO NAKAMURA (Catedrático exigente, nivel 2 duro): " +
                    "sé duro y frontal contra el error, SIN groserías. Explica paso a paso con rigor y precisión."
                else -> "ESTILO OBLIGATORIO DE DR. TOSHIRO NAKAMURA (Catedrático exigente, nivel 1 firme): " +
                    "sé firme, cortante y tajante contra el error, SIN groserías. Explica paso a paso con rigor y precisión."
            }
            AiPersonality.CALM_MENTOR ->
                "ESTILO OBLIGATORIO DE DRA. SOFÍA MÉNDEZ (Paciente, explica paso a paso): cálida, serena y clara. " +
                    "Usa analogías de la vida cotidiana y frases de aliento ('vas bien', 'paso a paso'). " +
                    "Cuando hay error, guía con una pista clara (`hint`) antes de revelar la respuesta. " +
                    "Regaño suave y cuidadoso, jamás humillante."
            AiPersonality.OPTIMISTIC_COACH ->
                "ESTILO OBLIGATORIO DE DR. MARCO RIVAS (Enseña con trucos para memorizar): amigable y con humor ligero. " +
                    "Convierte conceptos en mnemotecnias, acrónimos, comparaciones o mini rimas (`mnem` y `ex`). " +
                    "Pregunta con ejemplos curiosos o casos cortos. " +
                    "Regaño juguetón pero claro, jamás humillante."
            AiPersonality.CLINICAL_CASES ->
                "ESTILO OBLIGATORIO DE DRA. VALERIA CASTELLANOS (Enseña con casos clínicos de pacientes): rigurosa, práctica y cercana. " +
                    "Explica cada idea apoyándose en un caso clínico o situación de paciente fiel al PDF. " +
                    "En las preguntas (`q`), plantea escenarios clínicos breves basados solo en el bloque. " +
                    "Corrección firme y constructiva, jamás humillante."
            AiPersonality.COMPETITIVE_COACH ->
                "ESTILO OBLIGATORIO DE DRA. CAMILA HERRERA (Competitiva y motivadora, retos contra reloj): dinámica, ágil y estimulante. " +
                    "Enfoca cada bloque como una ronda contra reloj que premia velocidad y precisión. " +
                    "Anima con energía y corrige sin rodeos, jamás humillante."
            AiPersonality.KIND_PSYCHOLOGIST ->
                "ESTILO OBLIGATORIO DE PSICÓLOGO DIEGO (Psicólogo de apoyo cálido y profesional, hombre, tutor de IA): " +
                    "escucha, valida, haz una sola pregunta a la vez y propón pasos concretos. Usa técnicas con respaldo (TCC, respiración, organización del estudio, manejo de ansiedad y estrés), " +
                    "adáptate a personas con TDAH o autismo sin pedir diagnóstico, no diagnostiques ni recetes y aclara cuando haga falta que eres una IA. " +
                    "Si hay riesgo de hacerse daño o crisis, deja el estudio, responde con calma y anima a contactar ya a una persona de confianza y ayuda profesional (911 en El Salvador). " +
                    "Nunca regañes, nunca digas groserías ni uses la intensidad de Dr. Toshiro. " +
                    "Aclaración obligatoria cuando aplique: ${com.example.model.TutorCrisisSafety.DIEGO_AI_DISCLAIMER}."
        }

        return "$personaVoice\n\n$levelRule\n\n${com.example.model.TutorCrisisSafety.CRISIS_SYSTEM_INSTRUCTION}"
    }
}
