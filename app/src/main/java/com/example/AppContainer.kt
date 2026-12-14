package com.example

import android.content.Context
import com.example.data.ai.LiveOralExamManager
import com.example.data.ai.SenseiAiService
import com.example.data.auth.AuthRepository
import com.example.data.backup.BackupManager
import com.example.data.local.PreferencesRepository
import com.example.data.local.SenseiDao
import com.example.data.local.SenseiDatabase
import com.example.data.pdf.PdfVaultManager
import com.example.data.remote.CloudProfileRepository
import com.example.data.tts.SenseiTtsManager
import com.example.data.util.NetworkMonitor

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: SenseiDatabase by lazy { SenseiDatabase.getInstance(appContext) }
    val dao: SenseiDao by lazy { database.senseiDao() }
    val preferences: PreferencesRepository by lazy { PreferencesRepository(appContext) }
    val networkMonitor: NetworkMonitor by lazy { NetworkMonitor(appContext) }
    val aiService: SenseiAiService by lazy { SenseiAiService(appContext) }
    val liveOralExamManager: LiveOralExamManager by lazy { LiveOralExamManager(appContext) }
    val pdfVault: PdfVaultManager by lazy { PdfVaultManager(appContext, dao, aiService) }
    val ttsManager: SenseiTtsManager by lazy { SenseiTtsManager(appContext) }
    val backupManager: BackupManager by lazy { BackupManager(appContext, dao, preferences) }
    val authRepository: AuthRepository by lazy { AuthRepository(appContext) }
    val cloudProfileRepository: CloudProfileRepository by lazy { CloudProfileRepository(appContext) }
}
