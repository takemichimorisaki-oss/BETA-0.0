package com.example.data.pdf

import com.example.data.ai.ConceptDraft
import com.example.data.local.ConceptEntity
import com.example.data.util.AppDiagnosticLogger
import java.text.Normalizer

data class NoiseDiscardRecord(
    val conceptName: String,
    val pages: List<Int>,
    val reason: String
)

data class NoiseFilterOutcome(
    val keptDrafts: List<ConceptDraft>,
    val discarded: List<NoiseDiscardRecord>
)

data class StoredNoiseFilterOutcome(
    val keptEntities: List<ConceptEntity>,
    val removedEntities: List<ConceptEntity>,
    val discardedRecords: List<NoiseDiscardRecord>
)

/**
 * Filtro 100% determinista (sin llamadas a IA) para descartar metadatos de portada o páginas
 * muy escasas (docentes, títulos profesionales, universidades, fechas, índices, agradecimientos,
 * bibliografía) sin afectar jamás páginas de contenido sustantivo.
 */
object ConceptMapNoiseFilter {

    private const val TAG = "ConceptMapNoiseFilter"
    const val SPARSE_PAGE_MAX_CHARS = 250

    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    private val SUBSTANTIVE_CLINICAL_TERMS = listOf(
        "protesis", "prostodoncia", "edentul", "implante", "reemplazo", "corona", "puente",
        "pontico", "pilar", "oclusion", "periodontal", "alveolar", "gingival", "mucosa",
        "endodoncia", "conducto", "caries", "esmalte", "dentina", "pulpa", "cemento",
        "reabsorcion", "osteo", "biofilm", "placa", "diagnostico", "tratamiento", "pronostico",
        "clasificacion", "indicacion", "contraindicacion", "biomecanica", "retencion",
        "estabilidad", "soporte", "impresion", "tallado", "preparacion", "ferulizacion",
        "definicion", "fisiologia", "anatomia", "histologia", "patologia"
    )

    private val HONORIFIC_PREFIX_REGEX = Regex(
        "^(dr|dra|prof|lic|cd|c\\.?d\\.?|mg|msc|esp|od|odont)\\.?\\s+"
    )
    private val AUTHOR_INTRO_REGEX = Regex(
        "\\b(presentado por|elaborado por|realizado por|expuesto por|expositor|expositores|ponente|docente|catedratic[oa]|asesor[ae]?|tutor[ae]?|autor[ae]?s?)\\b"
    )
    private val PROFESSIONAL_TITLE_REGEX = Regex(
        "\\b(cirujan[oa] dental|cirujan[oa] dentista|doctor[ae]? en odontologia|especialista en)\\b"
    )
    private val INSTITUTION_REGEX = Regex(
        "\\b(universidad|facultad de odontologia|escuela de odontologia|departamento de|posgrado de|maestria en|campus universitario)\\b"
    )
    private val TOC_REGEX = Regex(
        "^(indice|indice general|tabla de contenido|tabla de contenidos|contenido|sumario|temario|agenda)(\\b|:|$)"
    )
    private val ACKNOWLEDGMENT_REGEX = Regex(
        "\\b(agradecimiento|agradecimientos|dedicatoria|a dios|a mis padres)\\b"
    )
    private val BIBLIOGRAPHY_REGEX = Regex(
        "\\b(bibliografia|referencias bibliograficas|referencias consultadas|fuentes consultadas|webgrafia|isbn|issn|editorial)\\b"
    )
    private val ADMIN_HEADER_REGEX = Regex(
        "^(portada|caratula|asignatura|curso|modulo|semestre|ciclo academico|trabajo de investigacion|monografia|seminario)(\\b|:|$)"
    )
    private val DATE_ONLY_REGEX = Regex(
        "^(fecha\\s*:?\\s*)?(lunes|martes|miercoles|jueves|viernes|sabado|domingo)?\\s*,?\\s*(\\d{1,2}\\s+de\\s+)?(enero|febrero|marzo|abril|mayo|junio|julio|agosto|septiembre|setiembre|octubre|noviembre|diciembre)?(\\s+de|\\sdel)?\\s*(19|20)\\d{2}$"
    )
    private val MONTH_YEAR_CONTAINS_REGEX = Regex(
        "\\b(enero|febrero|marzo|abril|mayo|junio|julio|agosto|septiembre|setiembre|octubre|noviembre|diciembre)\\s+(de\\s+)?(19|20)\\d{2}\\b"
    )
    private val YEAR_ONLY_REGEX = Regex("^(ano\\s*)?(19|20)\\d{2}$")

    fun normalizeForMatch(raw: String): String {
        val decomposed = Normalizer.normalize(raw.trim().lowercase(), Normalizer.Form.NFD)
        return DIACRITICS_REGEX.replace(decomposed, "")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
    }

    /**
     * Solo filtra en página 1 o en páginas cuyo texto extraído sea muy escaso (< 250 caracteres).
     * Nunca se aplica al cuerpo sustantivo del documento (páginas >= 2 con >= 250 caracteres).
     */
    fun isCoverOrSparseScope(
        pages: List<Int>,
        pageTextLengths: Map<Int, Int>
    ): Boolean {
        if (pages.isEmpty()) return false
        if (1 in pages) return true
        if (pageTextLengths.isEmpty()) return false
        return pages.all { p ->
            val len = pageTextLengths[p]
            len != null && len < SPARSE_PAGE_MAX_CHARS
        }
    }

    fun evaluateNoiseReason(
        conceptName: String,
        sourceExcerpt: String,
        pages: List<Int>,
        pageTextLengths: Map<Int, Int>
    ): String? {
        if (!isCoverOrSparseScope(pages, pageTextLengths)) return null

        val normName = normalizeForMatch(conceptName)
        val normExcerpt = normalizeForMatch(sourceExcerpt)
        val combined = "$normName $normExcerpt".trim()
        if (normName.isBlank()) return "Nombre vacío"

        // Salvaguarda: si claramente describe un concepto clínico/anatómico sustantivo, NO descartar
        // salvo que el propio título sea inequívocamente índice, bibliografía o un nombre con Dr./Dra.
        val hasClinicalSubstance = SUBSTANTIVE_CLINICAL_TERMS.any { normName.contains(it) } ||
            (SUBSTANTIVE_CLINICAL_TERMS.any { normExcerpt.contains(it) } && normExcerpt.length >= 90)

        if (TOC_REGEX.containsMatchIn(normName)) {
            return "Índice o tabla de contenidos en portada/página escasa"
        }
        if (BIBLIOGRAPHY_REGEX.containsMatchIn(normName) ||
            (BIBLIOGRAPHY_REGEX.containsMatchIn(combined) && !hasClinicalSubstance)
        ) {
            return "Bibliografía o referencia editorial"
        }
        if (ACKNOWLEDGMENT_REGEX.containsMatchIn(normName) ||
            (ACKNOWLEDGMENT_REGEX.containsMatchIn(combined) && !hasClinicalSubstance)
        ) {
            return "Agradecimientos o dedicatoria"
        }
        if (HONORIFIC_PREFIX_REGEX.containsMatchIn(normName) || AUTHOR_INTRO_REGEX.containsMatchIn(normName)) {
            return "Nombre de docente, autor o expositor"
        }
        if (PROFESSIONAL_TITLE_REGEX.containsMatchIn(normName) && !hasClinicalSubstance) {
            return "Título profesional de portada"
        }
        if ((PROFESSIONAL_TITLE_REGEX.containsMatchIn(combined) || HONORIFIC_PREFIX_REGEX.containsMatchIn(normExcerpt) ||
                AUTHOR_INTRO_REGEX.containsMatchIn(combined)) && !hasClinicalSubstance
        ) {
            return "Metadato de docente o título profesional en portada"
        }
        if (INSTITUTION_REGEX.containsMatchIn(normName) ||
            (INSTITUTION_REGEX.containsMatchIn(combined) && !hasClinicalSubstance)
        ) {
            return "Institución o universidad en portada"
        }
        if (DATE_ONLY_REGEX.matches(normName) || YEAR_ONLY_REGEX.matches(normName) ||
            (MONTH_YEAR_CONTAINS_REGEX.containsMatchIn(combined) && !hasClinicalSubstance)
        ) {
            return "Fecha o año de portada"
        }
        if (ADMIN_HEADER_REGEX.containsMatchIn(normName) && !hasClinicalSubstance) {
            return "Encabezado administrativo o portada"
        }
        return null
    }

    fun filterDrafts(
        pdfTitle: String,
        drafts: List<ConceptDraft>,
        pageTextLengths: Map<Int, Int>
    ): NoiseFilterOutcome {
        if (drafts.isEmpty()) return NoiseFilterOutcome(emptyList(), emptyList())
        val kept = mutableListOf<ConceptDraft>()
        val discarded = mutableListOf<NoiseDiscardRecord>()

        drafts.forEach { draft ->
            val reason = evaluateNoiseReason(
                conceptName = draft.conceptName,
                sourceExcerpt = draft.sourceExcerpt,
                pages = draft.pages,
                pageTextLengths = pageTextLengths
            )
            if (reason != null) {
                discarded.add(
                    NoiseDiscardRecord(
                        conceptName = draft.conceptName,
                        pages = draft.pages,
                        reason = reason
                    )
                )
                AppDiagnosticLogger.info(
                    TAG,
                    "Descartado ruido en '$pdfTitle' (pág. ${draft.pages.joinToString(",")}): \"${draft.conceptName}\" — Motivo: $reason"
                )
            } else {
                kept.add(draft)
            }
        }
        return NoiseFilterOutcome(keptDrafts = kept, discarded = discarded)
    }

    fun filterStoredEntities(
        pdfTitle: String,
        entities: List<ConceptEntity>,
        pageTextLengths: Map<Int, Int>
    ): StoredNoiseFilterOutcome {
        if (entities.isEmpty()) return StoredNoiseFilterOutcome(emptyList(), emptyList(), emptyList())
        val kept = mutableListOf<ConceptEntity>()
        val removed = mutableListOf<ConceptEntity>()
        val records = mutableListOf<NoiseDiscardRecord>()

        entities.forEach { entity ->
            val pages = entity.pagesCsv
                .split(',')
                .mapNotNull { it.trim().toIntOrNull() }
                .ifEmpty { (entity.startPage..entity.endPage).toList() }
            val reason = evaluateNoiseReason(
                conceptName = entity.conceptName,
                sourceExcerpt = entity.sourceExcerpt,
                pages = pages,
                pageTextLengths = pageTextLengths
            )
            if (reason != null) {
                removed.add(entity)
                records.add(NoiseDiscardRecord(entity.conceptName, pages, reason))
                AppDiagnosticLogger.info(
                    TAG,
                    "Limpieza determinista en '$pdfTitle' (pág. ${pages.joinToString(",")}): eliminado \"${entity.conceptName}\" — Motivo: $reason"
                )
            } else {
                kept.add(entity)
            }
        }
        return StoredNoiseFilterOutcome(
            keptEntities = kept,
            removedEntities = removed,
            discardedRecords = records
        )
    }
}
