package io.github.yada912.decam.engine.library

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

sealed interface DriveAnswer {
    /** The user has agreed. The key works for about an hour and is never stored. */
    class Ready(val token: String) : DriveAnswer

    /** Google's own page to choose an account and agree. */
    class Ask(val page: IntentSender) : DriveAnswer
    class Problem(val message: String) : DriveAnswer
}

/**
 * Permission to put files into the user's Google Drive, through Google's own sign-in. It covers only files that
 * this app made. Google knows the app by its name and signature, so there is no key in the code.
 */
object DriveAccess {
    private val scope = Scope("https://www.googleapis.com/auth/drive.file")

    /** Asks without disturbing anyone. Blocks, so not for the main thread. */
    internal fun now(context: Context): DriveAnswer = runCatching {
        val request = AuthorizationRequest.builder().setRequestedScopes(listOf(scope)).build()
        answer(Tasks.await(Identity.getAuthorizationClient(context).authorize(request), 30, TimeUnit.SECONDS))
    }.getOrElse(::problem)

    suspend fun ask(context: Context): DriveAnswer = withContext(Dispatchers.IO) { now(context) }

    /** What came back from the page of [DriveAnswer.Ask]. */
    fun finish(context: Context, data: Intent?): DriveAnswer = runCatching { answer(Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)) }.getOrElse(::problem)

    internal fun drop(context: Context, token: String) {
        runCatching { Tasks.await(Identity.getAuthorizationClient(context).clearToken(ClearTokenRequest.builder().setToken(token).build()), 10, TimeUnit.SECONDS) }
    }

    /** Gives the permission back. What is in Drive stays there. */
    suspend fun disconnect(context: Context) = withContext(Dispatchers.IO) {
        val token = (now(context) as? DriveAnswer.Ready)?.token ?: return@withContext
        runCatching {
            val c = URL("https://oauth2.googleapis.com/revoke").openConnection() as HttpURLConnection
            try {
                c.requestMethod = "POST"
                c.connectTimeout = 10_000
                c.readTimeout = 10_000
                c.doOutput = true
                c.outputStream.use { it.write("token=${java.net.URLEncoder.encode(token, "UTF-8")}".toByteArray()) }
                c.responseCode
            } finally {
                c.disconnect()
            }
        }
        drop(context, token)
    }

    private fun answer(r: AuthorizationResult): DriveAnswer {
        val page = r.pendingIntent
        val token = r.accessToken
        return when {
            r.hasResolution() && page != null -> DriveAnswer.Ask(page.intentSender)
            token != null -> DriveAnswer.Ready(token)
            else -> DriveAnswer.Problem("Google gave no permission")
        }
    }

    private fun problem(e: Throwable): DriveAnswer {
        val cause = if (e is ExecutionException) e.cause ?: e else e
        return DriveAnswer.Problem(
            when ((cause as? ApiException)?.statusCode) {
                CommonStatusCodes.CANCELED -> "Google Drive was not connected"
                CommonStatusCodes.NETWORK_ERROR, CommonStatusCodes.TIMEOUT -> "Google cannot be reached. Check the connection"
                CommonStatusCodes.DEVELOPER_ERROR, CommonStatusCodes.INTERNAL_ERROR -> "This copy of de-cam is not registered with Google yet, so it cannot use Drive directly"
                CommonStatusCodes.API_NOT_CONNECTED -> "This phone has no Google services"
                else -> "Google did not answer as expected. ${cause.message.orEmpty()}".trim()
            },
        )
    }
}
