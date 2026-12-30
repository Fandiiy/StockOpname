package com.example.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.R
import com.example.data.AccountAccessCheck
import com.example.data.AppConfig
import com.example.data.NetworkMonitor
import com.example.data.StockRepository
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

private val credentialFlowActive = AtomicBoolean(false)

internal fun isCredentialFlowInProgress(): Boolean = credentialFlowActive.get()

internal fun tryAcquireCredentialFlow(): Boolean = credentialFlowActive.compareAndSet(false, true)

internal fun releaseCredentialFlow() {
    credentialFlowActive.set(false)
}

tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private suspend fun forceSignOutImmediate(credentialManager: CredentialManager) {
    withContext(NonCancellable) {
        try {
            credentialManager.clearCredentialState(ClearCredentialStateRequest())
        } catch (e: Exception) {
            Log.w("Auth", "Failed to clear credential state: ${e.message}")
        } finally {
            Firebase.auth.signOut()
        }
    }
}

private suspend fun verifyRegisteredOrSignOut(
    context: Context,
    credentialManager: CredentialManager,
    email: String
): String? {
    val repo = StockRepository(context)
    val isOnline = NetworkMonitor(context).isCurrentlyOnline()
    return when (val check = repo.verifyAccountAccess(email, isOnline)) {
        AccountAccessCheck.Allowed -> null
        is AccountAccessCheck.Denied -> {
            forceSignOutImmediate(credentialManager)
            "Akun ${check.email.ifBlank { email }} belum didaftarkan oleh Admin. Hubungi Admin Utama (${AppConfig.DEFAULT_ADMIN_EMAIL}) untuk mendaftarkan email Anda sebelum masuk."
        }
        is AccountAccessCheck.OfflineError -> {
            forceSignOutImmediate(credentialManager)
            check.message
        }
    }
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    onAuthRejected: (String) -> Unit = {},
    onVerifyingChanged: (Boolean) -> Unit = {},
    onCredentialFlowChanged: (Boolean) -> Unit = {},
    scope: CoroutineScope
) {
    val existingUser = Firebase.auth.currentUser
    if (existingUser != null) {
        scope.launch {
            onVerifyingChanged(true)
            val rejection = verifyRegisteredOrSignOut(
                context = context,
                credentialManager = credentialManager,
                email = existingUser.email.orEmpty()
            )
            if (rejection == null) {
                onAuthSuccess()
            } else {
                onVerifyingChanged(false)
                onAuthRejected(rejection)
            }
        }
        return
    }
    val activity = context.findActivity() ?: run {
        onUnauthenticated()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onUnauthenticated()
        return
    }
    if (!tryAcquireCredentialFlow()) {
        onUnauthenticated()
        return
    }
    onCredentialFlowChanged(true)

    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()

    scope.launch {
        var succeeded = false
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                onVerifyingChanged(true)
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                val authResult = Firebase.auth
                    .signInWithCredential(GoogleAuthProvider.getCredential(token, null))
                    .await()
                runCatching { authResult.user?.getIdToken(true)?.await() }
                val email = authResult.user?.email.orEmpty()
                val rejection = verifyRegisteredOrSignOut(context, credentialManager, email)
                if (rejection == null) {
                    succeeded = true
                    onAuthSuccess()
                } else {
                    onVerifyingChanged(false)
                    onAuthRejected(rejection)
                }
            } else {
                onUnauthenticated()
            }
        } catch (e: CancellationException) {
            if (!succeeded) onVerifyingChanged(false)
            throw e
        } catch (_: Exception) {
            if (!succeeded) {
                onVerifyingChanged(false)
                onUnauthenticated()
            }
        } finally {
            releaseCredentialFlow()
            onCredentialFlowChanged(false)
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {},
    onVerifyingChanged: (Boolean) -> Unit = {},
    onCredentialFlowChanged: (Boolean) -> Unit = {}
) {
    val activity = context.findActivity() ?: run {
        onAuthError("Konteks Activity tidak ditemukan untuk membuka Google Sign-In.")
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onAuthError("Konfigurasi Google Sign-In belum lengkap.")
        return
    }
    if (!tryAcquireCredentialFlow()) {
        onAuthCancelled()
        return
    }
    onCredentialFlowChanged(true)

    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    scope.launch {
        var succeeded = false
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                onVerifyingChanged(true)
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                val authResult = Firebase.auth
                    .signInWithCredential(GoogleAuthProvider.getCredential(token, null))
                    .await()
                runCatching { authResult.user?.getIdToken(true)?.await() }
                val email = authResult.user?.email.orEmpty()
                val rejection = verifyRegisteredOrSignOut(context, credentialManager, email)
                if (rejection == null) {
                    succeeded = true
                    onAuthSuccess()
                } else {
                    onVerifyingChanged(false)
                    onAuthError(rejection)
                }
            } else {
                onAuthError("Tipe kredensial tidak didukung.")
            }
        } catch (e: GetCredentialCancellationException) {
            if (!succeeded) {
                onVerifyingChanged(false)
                Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
                onAuthCancelled()
            }
        } catch (e: CancellationException) {
            if (!succeeded) onVerifyingChanged(false)
            throw e
        } catch (e: Exception) {
            if (!succeeded) {
                onVerifyingChanged(false)
                Log.e("Auth", "Google Sign-In failed", e)
                onAuthError(e.localizedMessage ?: "Gagal masuk dengan Google.")
            }
        } finally {
            releaseCredentialFlow()
            onCredentialFlowChanged(false)
        }
    }
}

fun signOut(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        forceSignOutImmediate(credentialManager)
        onSignOutComplete()
    }
}
