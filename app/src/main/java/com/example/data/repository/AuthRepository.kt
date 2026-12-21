package com.example.data.repository

import com.example.data.local.AppPreferences
import com.example.di.FirebaseClients
import com.example.domain.attendance.CoexistenceLogic
import com.example.domain.crypto.HmacSigner
import com.example.domain.model.GlobalSettings
import com.example.domain.model.MessageTemplatesDoc
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.Date
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepository @Inject constructor(
    private val firebase: FirebaseClients,
    private val prefs: AppPreferences
) {
    val isFirebaseConfigured: Boolean get() = firebase.isConfigured

    fun currentUid(): String? = firebase.auth?.currentUser?.uid

    fun observeCurrentUid(): Flow<String?> {
        val auth = firebase.auth ?: return flowOf(null)
        return callbackFlow {
            val listener = FirebaseAuth.AuthStateListener { fa ->
                trySend(fa.currentUser?.uid)
            }
            auth.addAuthStateListener(listener)
            trySend(auth.currentUser?.uid)
            awaitClose { auth.removeAuthStateListener(listener) }
        }
    }

    private fun requireAuth() = firebase.auth
        ?: throw IllegalStateException("ملف google-services.json غير مضاف بعد. أضفه في مجلد app/ لتفعيل Firebase.")

    private fun requireDb() = firebase.firestore
        ?: throw IllegalStateException("ملف google-services.json غير مضاف بعد. أضفه في مجلد app/ لتفعيل Firestore.")

    /**
     * Observes whether att_devices/{uid} still exists. Emits false when deleted by manager.
     */
    fun observeDeviceDocExists(uid: String): Flow<Boolean> {
        val db = firebase.firestore ?: return flowOf(true)
        if (uid.isBlank()) return flowOf(false)
        return db.collection(FirestoreCollections.DEVICES).document(uid)
            .observeSnapshot()
            .map { snap -> snap != null && snap.exists() }
            .catch { if (it is CancellationException) throw it; emit(true) }
    }

    suspend fun signInManager(email: String, password: String): Result<String> {
        return try {
            val auth = requireAuth()
            val firestore = requireDb()
            val cleanEmail = email.trim()
            require(cleanEmail.isNotEmpty() && password.isNotEmpty()) {
                "يرجى إدخال البريد الإلكتروني وكلمة المرور"
            }
            val result = auth.signInWithEmailAndPassword(cleanEmail, password).await()
            val uid = result.user?.uid ?: error("تعذر الحصول على معرّف المستخدم")

            // Verify att_admins/{uid} exists
            val adminDoc = firestore.collection(FirestoreCollections.ADMINS).document(uid).get().await()
            if (!adminDoc.exists()) {
                auth.signOut()
                prefs.clearSessionOnSignOut()
                return Result.failure(
                    IllegalAccessException("هذا الحساب غير مخوّل كإدارة (غير موجود في ${FirestoreCollections.ADMINS}).")
                )
            }

            ensureDefaultSettingsExist()

            val deviceDoc = firestore.collection(FirestoreCollections.DEVICES).document(uid).get().await()
            val linkedPersonId = deviceDoc.getString("personId").orEmpty()

            prefs.setSessionIdentity(role = "manager", personId = linkedPersonId)
            Result.success(uid)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(Exception(mapArabicAuthError(e), e))
        }
    }

    private suspend fun ensureDefaultSettingsExist() {
        val firestore = requireDb()
        val globalRef = firestore.collection(FirestoreCollections.SETTINGS).document("global")
        val globalSnap = globalRef.get().await()
        if (!globalSnap.exists()) {
            val defaults = GlobalSettings(
                nearbySecret = HmacSigner.generateRandomHex(32),
                preferredApp = CoexistenceLogic.APP_DAWAM
            )
            globalRef.set(defaults).await()
        }

        val templatesRef = firestore.collection(FirestoreCollections.SETTINGS).document("messageTemplates")
        val templatesSnap = templatesRef.get().await()
        if (!templatesSnap.exists()) {
            templatesRef.set(MessageTemplatesDoc()).await()
        }
    }

    /**
     * Multi-device pairing:
     * - Does NOT read or update att_people auth/device fields.
     * - Does NOT reject if the employee is already linked to another device.
     * - Does NOT delete att_pairing/{code}.
     * - Writes ONLY att_devices/{uid} = { personId, app: "dawam", deviceId, claimCode, claimedAt: serverTimestamp() }.
     */
    suspend fun claimEmployeeDevice(claimCodeInput: String): Result<String> {
        return try {
            val auth = requireAuth()
            val firestore = requireDb()
            val code = claimCodeInput.trim().uppercase()
            require(code.length == 8) { "كود الربط يجب أن يكون من 8 أحرف" }

            val authResult = if (auth.currentUser == null || !auth.currentUser!!.isAnonymous) {
                if (auth.currentUser != null) auth.signOut()
                auth.signInAnonymously().await()
            } else {
                null
            }
            val uid = authResult?.user?.uid ?: auth.currentUser?.uid
                ?: error("تعذر تسجيل الدخول المجهول")

            val pairingRef = firestore.collection(FirestoreCollections.PAIRING).document(code)
            val pairingSnap = pairingRef.get().await()
            if (!pairingSnap.exists()) {
                auth.signOut()
                return Result.failure(IllegalArgumentException("كود الربط غير صحيح أو منتهي الصلاحية."))
            }

            val expiresAt = pairingSnap.getTimestamp("expiresAt")
            if (expiresAt != null && expiresAt.toDate().before(Date())) {
                auth.signOut()
                return Result.failure(IllegalStateException("انتهت صلاحية كود الربط."))
            }

            val personId = pairingSnap.getString("personId").orEmpty()
            if (personId.isBlank()) {
                auth.signOut()
                return Result.failure(IllegalStateException("بيانات الربط غير مكتملة."))
            }

            val personRef = firestore.collection(FirestoreCollections.PEOPLE).document(personId)
            val personSnap = personRef.get().await()
            if (!personSnap.exists()) {
                auth.signOut()
                return Result.failure(IllegalStateException("سجل الموظف غير موجود."))
            }
            val active = personSnap.getBoolean("active") ?: true
            if (!active) {
                auth.signOut()
                return Result.failure(IllegalStateException("هذا الحساب معطّل من الإدارة."))
            }

            val deviceId = prefs.getOrCreateDeviceId()
            val devicePayload = CoexistenceLogic.buildDeviceClaimPayload(
                personId = personId,
                app = CoexistenceLogic.APP_DAWAM,
                deviceId = deviceId,
                claimCode = code,
                claimedAt = FieldValue.serverTimestamp()
            )

            // Single write ONLY to att_devices/{uid}; never touch att_people or delete att_pairing.
            firestore.collection(FirestoreCollections.DEVICES).document(uid)
                .set(devicePayload)
                .await()

            ensurePresenceDoc(personId)

            prefs.setSessionIdentity(role = "employee", personId = personId)
            Result.success(personId)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(Exception(mapArabicAuthError(e), e))
        }
    }

    /**
     * If att_devices/{uid} already exists (e.g., activated from PalHub with the same manager account),
     * reuse its personId without creating a new person record.
     */
    suspend fun activateAttendanceOnManagerPhone(displayName: String): Result<String> {
        return try {
            val auth = requireAuth()
            val firestore = requireDb()
            val uid = auth.currentUser?.uid ?: error("المستخدم غير مسجل الدخول")

            val existingDevice = firestore.collection(FirestoreCollections.DEVICES).document(uid).get().await()
            val existingPid = existingDevice.getString("personId")
            if (!existingPid.isNullOrBlank()) {
                prefs.setPersonId(existingPid)
                ensurePresenceDoc(existingPid)
                return Result.success(existingPid)
            }

            val personId = "mgr_" + UUID.randomUUID().toString().replace("-", "").take(10)
            val code = HmacSigner.generateClaimCode8()
            val deviceId = prefs.getOrCreateDeviceId()

            val personRef = firestore.collection(FirestoreCollections.PEOPLE).document(personId)
            val initialPerson = mapOf(
                "name" to displayName.ifBlank { "المدير" },
                "role" to "manager",
                "active" to true,
                "payConfig" to null
            )
            val devicePayload = CoexistenceLogic.buildDeviceClaimPayload(
                personId = personId,
                app = CoexistenceLogic.APP_DAWAM,
                deviceId = deviceId,
                claimCode = code,
                claimedAt = FieldValue.serverTimestamp()
            )

            val batch = firestore.batch()
            batch.set(personRef, initialPerson)
            batch.set(firestore.collection(FirestoreCollections.DEVICES).document(uid), devicePayload)
            batch.commit().await()

            ensurePresenceDoc(personId)
            prefs.setPersonId(personId)
            Result.success(personId)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(Exception(mapArabicAuthError(e), e))
        }
    }

    private suspend fun ensurePresenceDoc(personId: String) {
        val firestore = firebase.firestore ?: return
        val ref = firestore.collection(FirestoreCollections.PRESENCE).document(personId)
        val snap = ref.get().await()
        if (!snap.exists()) {
            ref.set(
                mapOf(
                    "state" to "OUT",
                    "openSessionId" to null,
                    "lastSignalAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    suspend fun verifyActiveSession(): Pair<String, String>? {
        val auth = firebase.auth ?: return null
        val firestore = firebase.firestore ?: return null
        val user = auth.currentUser ?: return null
        val uid = user.uid
        return try {
            val adminDoc = firestore.collection(FirestoreCollections.ADMINS).document(uid).get().await()
            if (adminDoc.exists()) {
                val deviceDoc = firestore.collection(FirestoreCollections.DEVICES).document(uid).get().await()
                val pid = deviceDoc.getString("personId").orEmpty()
                prefs.setSessionIdentity("manager", pid)
                "manager" to pid
            } else {
                val deviceDoc = firestore.collection(FirestoreCollections.DEVICES).document(uid).get().await()
                val pid = deviceDoc.getString("personId").orEmpty()
                if (deviceDoc.exists() && pid.isNotBlank()) {
                    prefs.setSessionIdentity("employee", pid)
                    "employee" to pid
                } else {
                    prefs.clearSessionOnSignOut()
                    auth.signOut()
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun signOut() {
        prefs.clearSessionOnSignOut()
        firebase.auth?.signOut()
    }
}
