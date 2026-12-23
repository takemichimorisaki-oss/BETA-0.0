package com.example.voice.supertonic

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Captura y guarda de forma síncrona cierres inesperados (incluyendo OOM y errores de voz)
 * para mostrarlos y permitir copiarlos al volver a abrir la app.
 */
object SupertonicCrashReporter {
    private const val PREFS_NAME = "supertonic_crash_reporter_prefs"
    private const val KEY_PENDING_CRASH = "pending_crash_report"
    private const val CRASH_FILE_NAME = "last_crash_report.txt"
    private const val MAX_REPORT_CHARS = 16_000

    @Volatile
    private var installed = false

    @Volatile
    private var lastStage: String = "idle"

    fun updateStage(stage: String) {
        lastStage = stage
    }

    fun install(context: Context) {
        if (installed) return
        synchronized(this) {
            if (installed) return
            val appContext = context.applicationContext
            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching {
                    val report = buildReport(
                        context = appContext,
                        header = "CIERRE INESPERADO (${thread.name})",
                        throwable = throwable
                    )
                    saveReportSync(appContext, report)
                }
                previousHandler?.uncaughtException(thread, throwable)
            }
            installed = true
        }
    }

    fun recordNonFatal(context: Context, stage: String, throwable: Throwable) {
        lastStage = stage
        runCatching {
            val report = buildReport(
                context = context.applicationContext,
                header = "ERROR DE VOZ CAPTURADO ($stage)",
                throwable = throwable
            )
            File(context.applicationContext.filesDir, CRASH_FILE_NAME).writeText(report, Charsets.UTF_8)
        }
    }

    fun getPendingCrashReport(context: Context): String? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_PENDING_CRASH, null)?.takeIf { it.isNotBlank() }
        return saved
    }

    fun clearPendingCrashReport(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_PENDING_CRASH)
            .apply()
    }

    private fun saveReportSync(context: Context, report: String) {
        val trimmed = if (report.length > MAX_REPORT_CHARS) {
            report.take(MAX_REPORT_CHARS) + "\n... (truncado)"
        } else {
            report
        }
        runCatching {
            File(context.filesDir, CRASH_FILE_NAME).writeText(trimmed, Charsets.UTF_8)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PENDING_CRASH, trimmed)
            .commit()
    }

    private fun buildReport(context: Context, header: String, throwable: Throwable): String {
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val rt = Runtime.getRuntime()
        val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)
        val totalMb = rt.totalMemory() / (1024L * 1024L)
        val maxMb = rt.maxMemory() / (1024L * 1024L)
        val versionName = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
        }.getOrDefault("?")

        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))

        return buildString {
            appendLine("=== $header ===")
            appendLine("Fecha: $ts")
            appendLine("App: $versionName | Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Memoria JVM: ${usedMb} MB usados / ${totalMb} MB asignados / ${maxMb} MB máx")
            appendLine("Último paso de voz: $lastStage")
            appendLine("Error: ${throwable.javaClass.name}: ${throwable.message ?: "(sin mensaje)"}")
            appendLine()
            appendLine(sw.toString())
        }
    }
}

/**
 * Muestra automáticamente el último error de cierre guardado para que el usuario pueda verlo y copiarlo.
 */
@Composable
fun SupertonicCrashDialog() {
    val context = LocalContext.current
    var report by remember { mutableStateOf(SupertonicCrashReporter.getPendingCrashReport(context)) }
    var copied by remember { mutableStateOf(false) }

    val text = report ?: return

    AlertDialog(
        onDismissRequest = {
            SupertonicCrashReporter.clearPendingCrashReport(context)
            report = null
        },
        title = {
            Text(
                text = "Se detectó un cierre anterior",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (copied) {
                        "Error copiado al portapapeles."
                    } else {
                        "Guardamos el detalle técnico del último cierre para que puedas copiarlo y revisarlo."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (copied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 300.dp)
                ) {
                    SelectionContainer {
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .fillMaxWidth()
                                .testTag("crash_report_text")
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Error SenseiPingui", text))
                    copied = true
                },
                modifier = Modifier.testTag("copy_crash_report_btn")
            ) {
                Text(if (copied) "Copiado" else "Copiar error")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = {
                    SupertonicCrashReporter.clearPendingCrashReport(context)
                    report = null
                },
                modifier = Modifier.testTag("dismiss_crash_report_btn")
            ) {
                Text("Cerrar")
            }
        }
    )
}
