package com.example.data.auth

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.example.data.util.AppDiagnosticLogger
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private const val TAG = "AuthRepository"

class AuthRepository(context: Context) {

    private val appContext = context.applicationContext

    private val firebaseAuth: FirebaseAuth?
        get() = runCatching {
            if (FirebaseApp.getApps(appContext).isEmpty()) {
                FirebaseApp.initializeApp(appContext)
            }
            FirebaseAuth.getInstance()
        }.getOrNull()

    val currentUser: FirebaseUser?
        get() = firebaseAuth?.currentUser

    fun observeAuthUser(): Flow<FirebaseUser?> = callbackFlow {
        val auth = firebaseAuth
        if (auth == null) {
            trySend(null)
            awaitClose { }
            return@callbackFlow
        }
        val listener = FirebaseAuth.AuthStateListener { firebaseAuthInstance ->
            trySend(firebaseAuthInstance.currentUser)
        }
        auth.addAuthStateListener(listener)
        trySend(auth.currentUser)
        awaitClose {
            auth.removeAuthStateListener(listener)
        }
    }

    suspend fun signInWithGoogle(activity: Activity): Result<FirebaseUser> {
        return try {
            val auth = firebaseAuth
                ?: return Result.failure(IllegalStateException("Firebase Auth no está inicializado en este dispositivo."))

            val serverClientId = runCatching {
                appContext.getString(R.string.default_web_client_id)
            }.getOrNull().orEmpty()

            if (serverClientId.isBlank()) {
                return Result.failure(
                    IllegalStateException("Falta default_web_client_id en google-services.json para iniciar sesión con Google.")
                )
            }

            val credentialManager = CredentialManager.create(activity)
            val googleOption = GetSignInWithGoogleOption.Builder(serverClientId).build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleOption)
                .build()

            val result = credentialManager.getCredential(
                request = request,
                context = activity
            )
            val credential = result.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
                val firebaseCredential = GoogleAuthProvider.getCredential(googleIdTokenCredential.idToken, null)
                val authResult = auth.signInWithCredential(firebaseCredential).await()
                val user = authResult.user
                    ?: return Result.failure(IllegalStateException("No se recibió el usuario autenticado de Firebase."))
                AppDiagnosticLogger.info(TAG, "Sesión iniciada con Google: ${user.email ?: user.uid}")
                Result.success(user)
            } else {
                Result.failure(IllegalStateException("Tipo de credencial inesperado al iniciar sesión."))
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Inicio de sesión con Google cancelado por el usuario", e)
            Result.failure(IllegalStateException("Inicio de sesión cancelado. Puedes continuar como Invitado cuando quieras."))
        } catch (e: NoCredentialException) {
            Log.w(TAG, "Sin cuenta de Google disponible en el dispositivo", e)
            Result.failure(
                IllegalStateException("No hay una cuenta de Google configurada en este dispositivo. Agrega una cuenta o usa el Modo Invitado.")
            )
        } catch (e: GetCredentialException) {
            AppDiagnosticLogger.error(TAG, "Error Credential Manager en Google Sign-In", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "No se pudo completar Google Sign-In."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppDiagnosticLogger.error(TAG, "Error Firebase Auth con Google Sign-In", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Error al autenticar con Firebase."))
        }
    }

    suspend fun signOut(context: Context) {
        withContext(NonCancellable) {
            runCatching {
                firebaseAuth?.signOut()
            }.onFailure {
                Log.w(TAG, "Error al cerrar sesión en FirebaseAuth", it)
            }
            runCatching {
                CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
            }.onFailure {
                Log.w(TAG, "Error al limpiar estado de CredentialManager", it)
            }
        }
    }
}
