package app.muninn.capture

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.edit
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.suspendCancellableCoroutine
import net.openid.appauth.AppAuthConfiguration
import net.openid.appauth.AuthState
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.CodeVerifierUtil
import net.openid.appauth.ResponseTypeValues
import net.openid.appauth.connectivity.ConnectionBuilder
import net.openid.appauth.connectivity.DefaultConnectionBuilder
import kotlin.coroutines.resume

private object LocalConnectionBuilder : ConnectionBuilder {
    override fun openConnection(uri: Uri): HttpURLConnection =
        (URL(uri.toString()).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
        }
}

class OidcAuthManager(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val connectionBuilder = if (BuildConfig.DEBUG) LocalConnectionBuilder else DefaultConnectionBuilder.INSTANCE
    private val service = AuthorizationService(
        context,
        AppAuthConfiguration.Builder()
            .setConnectionBuilder(connectionBuilder)
            .setSkipIssuerHttpsCheck(BuildConfig.DEBUG)
            .build(),
    )
    private var state: AuthState? = loadState()

    suspend fun accessToken(): String? = suspendCancellableCoroutine { continuation ->
        val current = state
        if (current == null) {
            continuation.resume(null)
            return@suspendCancellableCoroutine
        }
        current.performActionWithFreshTokens(service) { token, _, exception ->
            if (exception != null || token == null) {
                continuation.resume(null)
            } else {
                state = current
                saveState(current)
                continuation.resume(token)
            }
        }
    }

    fun accessTokenBlocking(): String? {
        val current = state ?: return null
        val result = arrayOfNulls<String>(1)
        val latch = CountDownLatch(1)
        current.performActionWithFreshTokens(service) { token, _, exception ->
            if (exception == null) result[0] = token
            state = current
            saveState(current)
            latch.countDown()
        }
        latch.await(20, TimeUnit.SECONDS)
        return result[0]
    }

    fun startLogin(activity: Activity, onError: (String) -> Unit) {
        AuthorizationServiceConfiguration.fetchFromIssuer(Uri.parse(BuildConfig.MUNINN_OIDC_ISSUER_URL), { configuration, exception ->
            if (configuration == null) {
                onError(exception?.errorDescription ?: "Unable to discover the sign-in provider.")
                return@fetchFromIssuer
            }
            val request = AuthorizationRequest.Builder(
                configuration,
                BuildConfig.MUNINN_OIDC_CLIENT_ID,
                ResponseTypeValues.CODE,
                Uri.parse(BuildConfig.MUNINN_OIDC_REDIRECT_URI),
            )
                .setScope("openid profile email")
                .setCodeVerifier(CodeVerifierUtil.generateRandomCodeVerifier())
                .build()
            val completionIntent = Intent(activity, activity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val completion = PendingIntent.getActivity(
                activity,
                REQUEST_CODE,
                completionIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            service.performAuthorizationRequest(request, completion)
        }, connectionBuilder)
    }

    fun handleAuthorizationResponse(intent: Intent, onComplete: () -> Unit, onError: (String) -> Unit) {
        val response = AuthorizationResponse.fromIntent(intent)
        val exception = AuthorizationException.fromIntent(intent)
        if (response == null) {
            onError(exception?.errorDescription ?: "Sign-in was cancelled.")
            return
        }
        val current = AuthState()
        current.update(response, exception)
        service.performTokenRequest(response.createTokenExchangeRequest()) { tokenResponse, tokenException ->
            current.update(tokenResponse, tokenException)
            if (tokenResponse == null) {
                onError(tokenException?.errorDescription ?: "The sign-in token could not be obtained.")
            } else {
                state = current
                saveState(current)
                onComplete()
            }
        }
    }

    fun hasSession(): Boolean = state != null

    fun signOut() {
        state = null
        preferences.edit { remove(STATE_KEY) }
    }

    fun close() {
        service.dispose()
    }

    private fun loadState(): AuthState? = preferences.getString(STATE_KEY, null)?.let { serialized ->
        runCatching { AuthState.jsonDeserialize(serialized) }.getOrNull()
    }

    private fun saveState(value: AuthState) {
        preferences.edit { putString(STATE_KEY, value.jsonSerializeString()) }
    }

    companion object {
        private const val REQUEST_CODE = 1001
        private const val PREFERENCES_NAME = "muninn.oidc"
        private const val STATE_KEY = "auth_state"
    }
}
