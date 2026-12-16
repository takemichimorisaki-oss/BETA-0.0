package com.example.data.util

import org.json.JSONObject

data class JsonRepairOutcome(
    val jsonObject: JSONObject,
    val wasRepaired: Boolean
)

/**
 * Repairs truncated or markdown-fenced JSON objects produced by streaming LLM responses
 * before failing JSON parsing.
 */
object TruncatedJsonRepair {

    fun repairAndParseObject(
        rawJson: String,
        requiredArrayKey: String? = null,
        itemValidator: (JSONObject) -> Boolean = { true },
        requireAllArrayItemsValid: Boolean = true
    ): JSONObject? = repairAndParseObjectWithDetails(
        rawJson = rawJson,
        requiredArrayKey = requiredArrayKey,
        itemValidator = itemValidator,
        requireAllArrayItemsValid = requireAllArrayItemsValid
    )?.jsonObject

    fun repairAndParseObjectWithDetails(
        rawJson: String,
        requiredArrayKey: String? = null,
        itemValidator: (JSONObject) -> Boolean = { true },
        requireAllArrayItemsValid: Boolean = true
    ): JsonRepairOutcome? {
        var cleaned = rawJson.trim()
        if (cleaned.startsWith("```")) {
            cleaned = cleaned
                .removePrefix("```json")
                .removePrefix("```JSON")
                .removePrefix("```")
                .trim()
            if (cleaned.endsWith("```")) {
                cleaned = cleaned.removeSuffix("```").trim()
            }
        }
        val firstBrace = cleaned.indexOf('{')
        if (firstBrace < 0) return null
        cleaned = cleaned.substring(firstBrace).trim()

        fun isAcceptable(obj: JSONObject): Boolean {
            if (requiredArrayKey == null) return obj.length() > 0
            val arr = obj.optJSONArray(requiredArrayKey) ?: return false
            if (arr.length() == 0) return false
            var validCount = 0
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i)
                if (item == null) {
                    if (requireAllArrayItemsValid) return false else continue
                }
                if (itemValidator(item)) {
                    validCount++
                } else if (requireAllArrayItemsValid) {
                    return false
                }
            }
            return validCount > 0
        }

        runCatching {
            val direct = JSONObject(cleaned)
            if (isAcceptable(direct)) return JsonRepairOutcome(direct, wasRepaired = false)
        }

        // Strategy 1: close open string/escapes and pending brackets/braces at EOF
        closeJsonFragment(cleaned)?.let { closed ->
            runCatching {
                val obj = JSONObject(closed)
                if (isAcceptable(obj)) return JsonRepairOutcome(obj, wasRepaired = true)
            }
        }

        // Strategy 2: trim back to earlier '}' boundaries (discarding truncated trailing item) and close
        var searchEnd = cleaned.length
        repeat(24) {
            val idx = cleaned.lastIndexOf('}', startIndex = (searchEnd - 1).coerceAtLeast(0))
            if (idx <= 0) return null
            val slice = cleaned.substring(0, idx + 1)
            closeJsonFragment(slice)?.let { closed ->
                runCatching {
                    val obj = JSONObject(closed)
                    if (isAcceptable(obj)) return JsonRepairOutcome(obj, wasRepaired = true)
                }
            }
            searchEnd = idx
        }
        return null
    }

    internal fun closeJsonFragment(fragment: String): String? {
        val s = fragment.trimEnd()
        if (s.isEmpty()) return null

        var inString = false
        var escaped = false
        for (ch in s) {
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                if (ch == '"') inString = true
            }
        }

        val sb = StringBuilder(s)
        if (inString) {
            if (escaped && sb.isNotEmpty() && sb[sb.length - 1] == '\\') {
                sb.deleteCharAt(sb.length - 1)
            }
            sb.append('"')
        }

        var trimmed = sb.toString().trimEnd()
        while (trimmed.endsWith(",") || trimmed.endsWith(":")) {
            if (trimmed.endsWith(":")) {
                val lastComma = trimmed.lastIndexOf(',')
                val lastBrace = trimmed.lastIndexOf('{')
                val cutIdx = maxOf(lastComma, lastBrace)
                trimmed = if (cutIdx >= 0) {
                    if (trimmed[cutIdx] == ',') trimmed.substring(0, cutIdx) else trimmed.substring(0, cutIdx + 1)
                } else break
            } else {
                trimmed = trimmed.dropLast(1).trimEnd()
            }
        }

        val finalStack = ArrayDeque<Char>()
        var str = false
        var esc = false
        for (ch in trimmed) {
            if (str) {
                if (esc) esc = false
                else if (ch == '\\') esc = true
                else if (ch == '"') str = false
            } else {
                when (ch) {
                    '"' -> str = true
                    '{' -> finalStack.addLast('{')
                    '[' -> finalStack.addLast('[')
                    '}' -> if (finalStack.lastOrNull() == '{') finalStack.removeLast()
                    ']' -> if (finalStack.lastOrNull() == '[') finalStack.removeLast()
                }
            }
        }
        val out = StringBuilder(trimmed)
        while (finalStack.isNotEmpty()) {
            when (finalStack.removeLast()) {
                '{' -> out.append('}')
                '[' -> out.append(']')
            }
        }
        return out.toString()
    }
}
