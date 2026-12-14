package com.example.data.ai

import android.content.Context
import android.content.Intent
import com.example.BuildConfig
import com.example.data.util.AppDiagnosticLogger
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val DEBUG_TOKEN_RES = "firebase_app_check_debug_token"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        val app = FirebaseApp.getApps(context).firstOrNull()
            ?: FirebaseApp.initializeApp(context)
        if (app == null) {
            AppDiagnosticLogger.error(
                TAG,
                "FirebaseApp.initializeApp() devolvió null: falta app/google-services.json al compilar el APK (no existen google_app_id / google_api_key en recursos)."
            )
            return
        }

        AppDiagnosticLogger.info(
            TAG,
            "Firebase inicializado: projectId=${app.options.projectId}, appId=${app.options.applicationId}, package=${context.packageName}, debug=${BuildConfig.DEBUG}"
        )

        if (BuildConfig.DEBUG) {
            val persistenceKey = app.persistenceKey
            val prefs = context.getSharedPreferences(
                "$DEBUG_STORE_PREFIX$persistenceKey",
                Context.MODE_PRIVATE
            )
            val intentDebugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)?.takeIf { it.isNotBlank() }
            val resDebugToken = run {
                val resId = context.resources.getIdentifier(DEBUG_TOKEN_RES, "string", context.packageName)
                if (resId != 0) context.getString(resId).takeIf { it.isNotBlank() } else null
            }
            val debugToken = intentDebugToken ?: resDebugToken

            if (!debugToken.isNullOrEmpty()) {
                // Synchronous commit() is required before installing DebugAppCheckProviderFactory.
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                val sourceLabel = if (intentDebugToken != null) "Intent ($DEBUG_TOKEN_EXTRA)" else "recurso debug ($DEBUG_TOKEN_RES)"
                AppDiagnosticLogger.info(TAG, "App Check debug token aplicado desde $sourceLabel y guardado con commit().")
            } else {
                val existingSecret = prefs.getString(DEBUG_SECRET_KEY, null)
                val secretInfo = if (!existingSecret.isNullOrBlank()) {
                    " DebugSecret actual del dispositivo: $existingSecret"
                } else {
                    ""
                }
                AppDiagnosticLogger.warn(
                    TAG,
                    "APK Debug sin token configurado (requiere token de depuración registrado en Firebase Console o APK Release con reCAPTCHA).$secretInfo"
                )
            }

            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            AppDiagnosticLogger.info(TAG, "DebugAppCheckProviderFactory instalado.")

            // Non-blocking diagnostic check to surface real App Check errors and device DebugSecret in logs
            FirebaseAppCheck.getInstance().getAppCheckToken(false)
                .addOnSuccessListener { result ->
                    val tokenPreview = result.token.take(12)
                    AppDiagnosticLogger.info(TAG, "App Check token obtenido correctamente (prefijo=$tokenPreview...).")
                }
                .addOnFailureListener { err ->
                    val storedSecret = prefs.getString(DEBUG_SECRET_KEY, null)
                    val secretHint = if (!storedSecret.isNullOrBlank()) {
                        " Registra este DebugSecret en Firebase Console -> App Check -> Tokens de depuración: $storedSecret"
                    } else ""
                    AppDiagnosticLogger.error(
                        TAG,
                        "Fallo al obtener token de App Check en modo Debug.$secretHint",
                        err
                    )
                }
        } else {
            val resId = context.resources.getIdentifier(RECAPTCHA_SITE_KEY_RES, "string", context.packageName)
            if (resId != 0) {
                val siteKey = context.getString(resId)
                if (siteKey.isNotBlank()) {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                    )
                    AppDiagnosticLogger.info(TAG, "RecaptchaAppCheckProviderFactory instalado.")
                } else {
                    AppDiagnosticLogger.error(TAG, "El recurso recaptcha_site_key está vacío.")
                }
            } else {
                AppDiagnosticLogger.error(TAG, "No se encontró el recurso recaptcha_site_key en el paquete.")
            }
        }
    } catch (e: Exception) {
        AppDiagnosticLogger.error(TAG, "Error crítico inicializando Firebase App Check", e)
    }
}
