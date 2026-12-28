package io.github.ahadgitit.ledger.data

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.work.*
import io.github.ahadgitit.ledger.BuildConfig
import io.github.ahadgitit.ledger.widget.Notify
import io.github.ahadgitit.ledger.widget.BalanceWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.io.File
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** The spreadsheet. Its ID gives no access on its own: only an account that can open the sheet can read it. */
const val SHEET_ID = "19R0-R02U14iZ5IHFzimpAAieMflv9CV6JprRyjie3KI"

open class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val google by lazy { Google(this) }
    val store by lazy { makeStore().also { s -> s.onWaiting = { Work.send(this) } } }
    val updates by lazy { makeUpdates() }
    protected open fun makeUpdates() = Updates(File(cacheDir, "update"), BuildConfig.VERSION_CODE, scope) { Installer.install(this, it) }
    protected open fun makeStore() = Store(filesDir, GoogleSheets(SHEET_ID, { google.token() }, { google.drop(it) }), scope)
    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(Notify.CHANNEL, "Reminders", NotificationManager.IMPORTANCE_DEFAULT))
        Work.hourly(this)
        // the home screen widget follows every change
        scope.launch { combine(store.book, store.prefs, store.status) { b, p, s -> Triple(b, p, s.signIn) }.distinctUntilChanged().collect { runCatching { BalanceWidget.update(this@App) } } }
    }
}
val Context.app get() = applicationContext as App

object Work {
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    private fun manager(c: Context): WorkManager? = runCatching { WorkManager.getInstance(c) }.getOrNull()
    /** A safety net for entries the app could not send itself: runs once there is a connection, and tries again until it works. */
    fun send(c: Context) { manager(c)?.enqueueUniqueWork("send", ExistingWorkPolicy.APPEND_OR_REPLACE, OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(online).setInitialDelay(20, TimeUnit.SECONDS).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()) }
    fun hourly(c: Context) { manager(c)?.enqueueUniquePeriodicWork("read", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS).setConstraints(online).setInputData(workDataOf("read" to true)).build()) }
    fun remind(c: Context, on: Boolean, hour: Int) {
        if (!on) { manager(c)?.cancelUniqueWork("remind"); return }
        val now = ZonedDateTime.now(); var at = now.withHour(hour).withMinute(0).withSecond(0); if (!at.isAfter(now)) at = at.plusDays(1)
        manager(c)?.enqueueUniqueWork("remind", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<RemindWorker>().setInitialDelay(Duration.between(now, at).toMillis(), TimeUnit.MILLISECONDS).build())
    }
}

class SyncWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        val s = applicationContext.app.store
        if (!s.prefs.value.connected) return Result.success()
        if (inputData.getBoolean("read", false)) { s.sync(); return Result.success() }
        if (s.jobs.value.isEmpty()) return Result.success()
        // an entry the sheet refused for good waits for the person, not for another try
        return if (s.sync() || s.jobs.value.firstOrNull()?.error != null) Result.success() else Result.retry()
    }
}
/** In the evening, only when nothing was logged that day. */
class RemindWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        val a = applicationContext.app; val s = a.store; val p = s.prefs.value
        if (!p.remind) return Result.success()
        s.sync(); Notify.evening(a, s)
        Work.remind(a, true, p.remindAt)
        return Result.success()
    }
}
