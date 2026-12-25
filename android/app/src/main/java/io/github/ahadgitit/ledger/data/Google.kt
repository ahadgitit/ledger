package io.github.ahadgitit.ledger.data

import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.security.MessageDigest

/** Access to Google Sheets through the Google account on the phone. Tokens stay in Google Play services; none is stored here. */
class Google(private val ctx: Context) {
    companion object { const val SCOPE = "https://www.googleapis.com/auth/spreadsheets"; const val PROJECT = "433635498387" }
    private val lock = Mutex()
    private var token: String? = null
    private var until = 0L
    /** The consent screen, when Google wants the person to agree or pick an account. */
    var consent: PendingIntent? = null; private set

    suspend fun token(): String = lock.withLock {
        token?.takeIf { System.currentTimeMillis() < until }?.let { return it }
        val r = try { Identity.getAuthorizationClient(ctx).authorize(AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE))).build()).await() }
        catch (e: ApiException) { throw problem(e) }
        accept(r) ?: throw SheetsError("signin", "Sign in with Google to continue.")
    }
    /** Takes the answer of the consent screen, or keeps the screen to show. */
    fun accept(r: AuthorizationResult): String? {
        if (r.hasResolution()) { consent = r.pendingIntent; return null }
        consent = null; token = r.accessToken; until = System.currentTimeMillis() + 45 * 60_000
        return token
    }
    fun problem(e: ApiException): SheetsError = when (e.statusCode) {
        CommonStatusCodes.NETWORK_ERROR, CommonStatusCodes.TIMEOUT -> SheetsError("network", "No connection to Google.")
        CommonStatusCodes.CANCELED -> SheetsError("signin", "Sign-in was cancelled.")
        CommonStatusCodes.DEVELOPER_ERROR -> SheetsError("setup", "Google does not know this app yet. Finish the one-time setup below, then try again.")
        else -> SheetsError("setup", "Google sign-in failed (code ${e.statusCode}). If the one-time setup below is not done yet, that is the cause.")
    }
    suspend fun drop(t: String) { withContext(Dispatchers.IO) { runCatching { GoogleAuthUtil.clearToken(ctx, t) } }; lock.withLock { if (token == t) token = null } }

    /** The fingerprint of the key this copy was signed with, as Google Cloud asks for it. */
    fun fingerprint(): String = runCatching {
        @Suppress("DEPRECATION") val s = if (android.os.Build.VERSION.SDK_INT >= 28) ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo!!.apkContentsSigners[0]
        else ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNATURES).signatures!![0]
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString(":") { "%02X".format(it) }
    }.getOrDefault("")
}
