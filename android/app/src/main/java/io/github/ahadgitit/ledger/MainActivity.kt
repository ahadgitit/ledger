package io.github.ahadgitit.ledger

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import io.github.ahadgitit.ledger.data.*
import io.github.ahadgitit.ledger.ui.*
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val nav by lazy { Nav(app.store) }
    private var locked by mutableStateOf(false)
    private var leftAt = 0L
    private var asking = false

    private val consent = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        try {
            app.google.accept(Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(r.data)); app.store.refresh()
        } catch (e: ApiException) { app.store.fail(app.google.problem(e)) }
    }
    private val unlock = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> asking = false; if (r.resultCode == Activity.RESULT_OK) locked = false }
    private val notify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) remind(true) else app.store.say(Message("Allow notifications for Ledger in the phone\u2019s settings to get the reminder.")) }

    override fun onCreate(state: Bundle?) {
        installSplashScreen(); super.onCreate(state)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        locked = app.store.prefs.value.lock && canLock()
        if (state == null) take(intent)
        setContent { LedgerTheme { if (locked) LockScreen { askUnlock() } else Root(nav, app.google, ::connect, canLock(), ::remind, app.updates) } }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); take(intent) }
    private fun take(i: Intent) { if (i.getBooleanExtra("balances", false)) nav.sheet = Sheet.Balances; i.getIntExtra("tab", -1).let { if (it >= 0) nav.tab = it } }

    override fun onStart() {
        super.onStart()
        if (app.store.prefs.value.lock && canLock() && leftAt != 0L && SystemClock.elapsedRealtime() - leftAt > 60_000) locked = true
        if (locked) askUnlock()
        app.store.refreshIfOld(60_000); app.updates.check()
    }
    override fun onStop() { super.onStop(); leftAt = SystemClock.elapsedRealtime() }

    private fun keyguard() = getSystemService(KeyguardManager::class.java)
    private fun canLock() = keyguard().isDeviceSecure
    @Suppress("DEPRECATION") private fun askUnlock() { if (asking) return; val i = keyguard().createConfirmDeviceCredentialIntent("Ledger", null); if (i == null) locked = false else { asking = true; unlock.launch(i) } }

    /** Reads the sheet; shows Google's consent screen first when it is needed. */
    private fun connect() { lifecycleScope.launch {
        app.store.sync(); if (app.store.status.value.signIn) app.google.consent?.let { consent.launch(IntentSenderRequest.Builder(it.intentSender).build()) }
    } }
    private fun remind(on: Boolean) {
        if (on && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) { notify.launch(Manifest.permission.POST_NOTIFICATIONS); return }
        app.store.setPrefs { it.copy(remind = on) }; Work.remind(this, on, app.store.prefs.value.remindAt)
    }
}
