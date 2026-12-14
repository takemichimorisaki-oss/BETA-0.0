package com.example.data.util

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DiagnosticLogEntry(
    val timestamp: Long,
    val level: String,
    val tag: String,
    val message: String
) {
    fun formattedLine(): String {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(timestamp))
        return "[$time] [$level/$tag] $message"
    }
}

object AppDiagnosticLogger {
    private const val MAX_ENTRIES = 120
    private val lock = Any()
    private val buffer = ArrayDeque<DiagnosticLogEntry>(MAX_ENTRIES)

    private val _logs = MutableStateFlow<List<DiagnosticLogEntry>>(emptyList())
    val logs: StateFlow<List<DiagnosticLogEntry>> = _logs.asStateFlow()

    fun info(tag: String, message: String) {
        Log.i(tag, message)
        append("INFO", tag, message)
    }

    fun warn(tag: String, message: String, throwable: Throwable? = null) {
        if (throwable != null) Log.w(tag, message, throwable) else Log.w(tag, message)
        val full = if (throwable != null) "$message | ${describeThrowable(throwable)}" else message
        append("WARN", tag, full)
    }

    fun error(tag: String, message: String, throwable: Throwable? = null) {
        if (throwable != null) Log.e(tag, message, throwable) else Log.e(tag, message)
        val full = if (throwable != null) "$message | ${describeThrowable(throwable)}" else message
        append("ERROR", tag, full)
    }

    fun describeThrowable(throwable: Throwable): String {
        val chain = generateSequence(throwable) { it.cause }
            .take(4)
            .map { t ->
                val name = t::class.java.simpleName.ifBlank { "Exception" }
                val msg = t.message?.trim().orEmpty()
                if (msg.isNotEmpty()) "$name: $msg" else name
            }
            .toList()
        return chain.joinToString(" -> ")
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _logs.value = emptyList()
        }
    }

    fun exportText(): String {
        return _logs.value.joinToString("\n") { it.formattedLine() }
    }

    private fun append(level: String, tag: String, message: String) {
        val entry = DiagnosticLogEntry(
            timestamp = System.currentTimeMillis(),
            level = level,
            tag = tag,
            message = message
        )
        synchronized(lock) {
            if (buffer.size >= MAX_ENTRIES) {
                buffer.removeFirst()
            }
            buffer.addLast(entry)
            _logs.value = buffer.toList()
        }
    }
}
