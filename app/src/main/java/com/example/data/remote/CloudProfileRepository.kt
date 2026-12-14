package com.example.data.remote

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.example.data.local.UserStudyPreferences
import com.example.data.util.AppDiagnosticLogger
import com.example.model.PenguinMascotState
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

private const val TAG = "CloudProfileRepo"

@Keep
@IgnoreExtraProperties
data class CloudUserProfile(
    val userId: String = "",
    val displayName: String = "Estudiante",
    val email: String? = null,
    val colorPaletteId: String = "CYBER_DOJO",
    val personalityId: String = "STRICT_DRILL",
    val voiceProfileId: String = "STRICT_TUTOR",
    val fishCount: Int = 5,
    val totalFishEarned: Int = 5,
    val mascotOutfitId: String = "CLASSIC_DOJO",
    val mascotAccessoryId: String = "NONE",
    val mascotHunger: Int = 75,
    val mascotHappiness: Int = 80,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

class CloudProfileRepository(context: Context) {

    private val appContext = context.applicationContext

    private val firestore: FirebaseFirestore by lazy {
        val dbId = appContext.getString(R.string.firestore_database_id)
        FirebaseFirestore.getInstance(dbId)
    }

    private val auth: FirebaseAuth by lazy {
        FirebaseAuth.getInstance()
    }

    fun observeProfile(uid: String): Flow<CloudUserProfile?> = callbackFlow {
        val path = "users/$uid"
        var registration: ListenerRegistration? = null
        try {
            registration = firestore.collection("users").document(uid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleFirestoreError(error, OperationType.GET, path)
                        AppDiagnosticLogger.warn(TAG, "No se pudo observar perfil en la nube: ${error.message}")
                        trySend(null)
                        return@addSnapshotListener
                    }
                    if (snapshot != null && snapshot.exists()) {
                        val profile = snapshotToProfile(snapshot, uid)
                        trySend(profile)
                    } else {
                        trySend(null)
                    }
                }
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            trySend(null)
        }
        awaitClose {
            registration?.remove()
        }
    }

    suspend fun ensureOrSyncProfile(
        uid: String,
        displayName: String,
        email: String?,
        localPrefs: UserStudyPreferences,
        localMascot: PenguinMascotState
    ): Result<CloudUserProfile?> {
        val path = "users/$uid"
        return try {
            val currentAuthUid = auth.currentUser?.uid
            if (currentAuthUid != uid) {
                return Result.failure(IllegalStateException("Usuario no autenticado para sincronizar."))
            }
            val docRef = firestore.collection("users").document(uid)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                val safeName = displayName.trim().ifBlank { "Estudiante Sensei" }.take(80)
                val payload = buildMap<String, Any> {
                    put("userId", uid)
                    put("displayName", safeName)
                    if (!email.isNullOrBlank()) {
                        put("email", email.take(140))
                    }
                    put("colorPaletteId", localPrefs.colorPalette.id)
                    put("personalityId", localPrefs.personality.id)
                    put("voiceProfileId", localPrefs.voiceProfile.id)
                    put("fishCount", localMascot.fishCount.coerceIn(0, 1_000_000))
                    put("totalFishEarned", localMascot.totalFishEarned.coerceIn(0, 1_000_000))
                    put("mascotOutfitId", localMascot.equippedOutfit.id)
                    put("mascotAccessoryId", localMascot.equippedAccessory.id)
                    put("mascotHunger", localMascot.hungerLevel.coerceIn(0, 100))
                    put("mascotHappiness", localMascot.happinessLevel.coerceIn(0, 100))
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.set(payload).await()
                val createdSnap = docRef.get().await()
                Result.success(snapshotToProfile(createdSnap, uid))
            } else {
                Result.success(snapshotToProfile(snap, uid))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            AppDiagnosticLogger.warn(TAG, "Error sincronizando perfil en Firestore", e)
            Result.failure(e)
        }
    }

    suspend fun pushPreferencesUpdate(
        uid: String,
        prefs: UserStudyPreferences,
        mascot: PenguinMascotState
    ): Result<Unit> {
        val path = "users/$uid"
        return try {
            if (auth.currentUser?.uid != uid) {
                return Result.failure(IllegalStateException("Sesión no iniciada."))
            }
            val docRef = firestore.collection("users").document(uid)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                val user = auth.currentUser
                return ensureOrSyncProfile(
                    uid = uid,
                    displayName = user?.displayName ?: "Estudiante Sensei",
                    email = user?.email,
                    localPrefs = prefs,
                    localMascot = mascot
                ).map { Unit }
            }
            val updates = mapOf(
                "colorPaletteId" to prefs.colorPalette.id,
                "personalityId" to prefs.personality.id,
                "voiceProfileId" to prefs.voiceProfile.id,
                "fishCount" to mascot.fishCount.coerceIn(0, 1_000_000),
                "totalFishEarned" to mascot.totalFishEarned.coerceIn(0, 1_000_000),
                "mascotOutfitId" to mascot.equippedOutfit.id,
                "mascotAccessoryId" to mascot.equippedAccessory.id,
                "mascotHunger" to mascot.hungerLevel.coerceIn(0, 100),
                "mascotHappiness" to mascot.happinessLevel.coerceIn(0, 100),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    private fun snapshotToProfile(snapshot: DocumentSnapshot, fallbackUid: String): CloudUserProfile {
        val data = snapshot.data ?: return CloudUserProfile(userId = fallbackUid)
        return CloudUserProfile(
            userId = (data["userId"] as? String) ?: fallbackUid,
            displayName = (data["displayName"] as? String) ?: "Estudiante Sensei",
            email = data["email"] as? String,
            colorPaletteId = (data["colorPaletteId"] as? String) ?: "CYBER_DOJO",
            personalityId = (data["personalityId"] as? String) ?: "STRICT_DRILL",
            voiceProfileId = (data["voiceProfileId"] as? String) ?: "STRICT_TUTOR",
            fishCount = (data["fishCount"] as? Number)?.toInt() ?: 5,
            totalFishEarned = (data["totalFishEarned"] as? Number)?.toInt() ?: 5,
            mascotOutfitId = (data["mascotOutfitId"] as? String) ?: "CLASSIC_DOJO",
            mascotAccessoryId = (data["mascotAccessoryId"] as? String) ?: "NONE",
            mascotHunger = (data["mascotHunger"] as? Number)?.toInt() ?: 75,
            mascotHappiness = (data["mascotHappiness"] as? Number)?.toInt() ?: 80,
            createdAt = snapshot.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
            updatedAt = snapshot.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        )
    }
}
