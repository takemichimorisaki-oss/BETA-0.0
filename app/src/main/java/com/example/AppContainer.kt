package com.example

import android.content.Context
import com.example.data.ai.GeminiRateLimiterQueue
import com.example.data.ai.LiveOralExamManager
import com.example.data.ai.SenseiAiService
import com.example.data.audio.PenguinSoundManager
import com.example.data.backup.BackupManager
import com.example.data.local.PreferencesRepository
import com.example.data.local.SenseiDao
import com.example.data.local.SenseiDatabase
import com.example.data.pdf.ConceptMapGenerator
import com.example.data.pdf.PdfContextRetriever
import com.example.data.pdf.PdfPageOcrProcessor
import com.example.data.pdf.PdfPageOcrStore
import com.example.data.pdf.PdfVaultManager
import com.example.data.util.NetworkMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext

    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        cleanupScope.launch {
            runCatching {
                val legacyVoicesDir = File(appContext.filesDir, "tts_voices")
                if (legacyVoicesDir.exists()) {
                    legacyVoicesDir.deleteRecursively()
                }
            }
        }
    }

    val database: SenseiDatabase by lazy { SenseiDatabase.getInstance(appContext) }
    val dao: SenseiDao by lazy { database.senseiDao() }
    val preferences: PreferencesRepository by lazy { PreferencesRepository(appContext) }
    val networkMonitor: NetworkMonitor by lazy { NetworkMonitor(appContext) }
    val rateLimiterQueue: GeminiRateLimiterQueue by lazy { GeminiRateLimiterQueue() }
    val aiService: SenseiAiService by lazy { SenseiAiService(appContext, rateLimiterQueue, dao) }
    val liveOralExamManager: LiveOralExamManager by lazy { LiveOralExamManager(appContext, aiService) }
    val pageOcrStore: PdfPageOcrStore by lazy { PdfPageOcrStore(appContext) }
    val pdfVault: PdfVaultManager by lazy { PdfVaultManager(appContext, dao, aiService, pageOcrStore) }
    val conceptMapGenerator: ConceptMapGenerator by lazy { ConceptMapGenerator(appContext, dao, aiService, pageOcrStore) }
    val pageOcrProcessor: PdfPageOcrProcessor by lazy { PdfPageOcrProcessor(appContext, dao, aiService, pdfVault, pageOcrStore) }
    val contextRetriever: PdfContextRetriever by lazy { PdfContextRetriever(dao) }
    val penguinSoundManager: PenguinSoundManager by lazy { PenguinSoundManager(appContext) }
    val backupManager: BackupManager by lazy { BackupManager(appContext, dao, preferences, database) }

    companion object {
        @Volatile
        private var INSTANCE: AppContainer? = null

        fun getInstance(context: Context): AppContainer {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AppContainer(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
