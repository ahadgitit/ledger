package io.github.ahadgitit.ledger.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** latest.json next to the web app: the newest version and the file it is in. */
@Serializable data class Release(val code: Int, val name: String, val file: String, val size: Long, val sha256: String, val notes: String = "")
enum class Step { IDLE, CHECKING, LOADING, INSTALLING }
/** next: a newer version than the one installed. asked: the person looked for updates themselves. */
data class UpdateState(val next: Release? = null, val step: Step = Step.IDLE, val done: Float = 0f, val error: String? = null, val asked: Boolean = false, val at: Long = 0)

/** Finds a newer version on the web app's own page, downloads it and hands it to Android, which refuses any file not signed with the same key. */
class Updates(private val dir: File, private val installed: Int, private val scope: CoroutineScope, private val base: String = "https://ahadgitit.github.io/ledger/app/", private val clock: () -> Long = System::currentTimeMillis, private val install: (File) -> Unit) {
    private val json = Json { ignoreUnknownKeys = true }
    private val now = MutableStateFlow(UpdateState()); val state: StateFlow<UpdateState> = now
    private var job: Job? = null

    /** Quietly on opening the app, at most every few hours; at once when asked. */
    fun check(asked: Boolean = false) {
        if (job?.isActive == true || !asked && clock() - now.value.at < 6 * 3_600_000L) return
        now.update { it.copy(step = Step.CHECKING, error = null, asked = asked) }
        job = scope.launch(Dispatchers.IO) {
            try {
                val r = latest(); val n = r.takeIf { it.code > installed }
                dir.listFiles()?.forEach { if (it.name != n?.file) it.delete() }
                now.value = UpdateState(n, asked = asked, at = clock())
            } catch (e: Exception) { now.update { it.copy(step = Step.IDLE, error = if (asked) "Could not look for updates. Check the connection and try again." else null) } }
        }
    }
    fun update() {
        val r = now.value.next ?: return; if (job?.isActive == true) return
        now.update { it.copy(step = Step.LOADING, done = 0f, error = null) }
        job = scope.launch(Dispatchers.IO) {
            try {
                val f = File(dir, r.file); if (!f.exists() || hash(f) != r.sha256) load(r, f)
                now.update { it.copy(step = Step.INSTALLING) }; install(f)
            } catch (e: Exception) { failed(if (e is Damaged) "The download was damaged. Try again." else if (e is IOException) "The download stopped. Check the connection and try again." else "Android could not start the update.") }
        }
    }
    fun failed(why: String?) = now.update { it.copy(step = Step.IDLE, error = why) }

    private class Damaged : IOException()
    private fun latest(): Release {
        // the time in the address keeps a stored copy from hiding a new version
        val r = json.decodeFromString(Release.serializer(), open("latest.json?t=${clock() / 60_000}") { c -> c.inputStream.use { it.readBytes().decodeToString() } })
        if (!NAME.matches(r.file) || r.size !in 1..MAX) throw IOException("bad release")
        return r
    }
    private fun load(r: Release, f: File) {
        dir.mkdirs(); val part = File(dir, "part")
        open(r.file) { c ->
            var n = 0L
            c.inputStream.use { i -> part.outputStream().use { o ->
                val b = ByteArray(64 * 1024)
                while (true) { val k = i.read(b); if (k < 0) break; n += k; if (n > r.size) throw Damaged(); o.write(b, 0, k); now.update { it.copy(done = n.toFloat() / r.size) } }
            } }
        }
        if (part.length() != r.size || hash(part) != r.sha256) { part.delete(); throw Damaged() }
        if (!part.renameTo(f)) throw IOException("rename")
    }
    private fun <T> open(path: String, f: (HttpURLConnection) -> T): T {
        val c = URL(base + path).openConnection() as HttpURLConnection
        try { c.connectTimeout = 15_000; c.readTimeout = 30_000; if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}"); return f(c) } finally { c.disconnect() }
    }
    private fun hash(f: File): String { val d = MessageDigest.getInstance("SHA-256"); f.inputStream().use { i -> val b = ByteArray(64 * 1024); while (true) { val k = i.read(b); if (k < 0) break; d.update(b, 0, k) } }; return d.digest().joinToString("") { "%02x".format(it) } }
    private companion object { val NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]*\\.apk"); const val MAX = 60_000_000L }
}

object Installer {
    fun allowed(c: Context) = c.packageManager.canRequestPackageInstalls()
    /** Android asks once whether this app may install updates. */
    fun ask(c: Context) = c.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    fun install(c: Context, f: File) {
        val pi = c.packageManager.packageInstaller
        val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(c.packageName); setSize(f.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(p)
        try {
            pi.openSession(id).use { s ->
                s.openWrite("ledger.apk", 0, f.length()).use { o -> f.inputStream().use { it.copyTo(o) }; s.fsync(o) }
                // the installer adds the result to this intent, so it has to be changeable
                s.commit(PendingIntent.getBroadcast(c, id, Intent(c, InstallReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0).intentSender)
            }
        } catch (e: Exception) { runCatching { pi.abandonSession(id) }; throw e }
    }
}
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val u = c.app.updates
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val ask = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (ask == null || runCatching { c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure) u.failed("Android could not show the update question. Try again.")
            }
            PackageInstaller.STATUS_SUCCESS -> u.failed(null)
            PackageInstaller.STATUS_FAILURE_ABORTED -> u.failed("The update was not installed.")
            PackageInstaller.STATUS_FAILURE_STORAGE -> u.failed("There is not enough free space for the update.")
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE, PackageInstaller.STATUS_FAILURE_INVALID -> u.failed("Android refused this update. The installed version keeps working.")
            else -> u.failed("Android could not install the update. Try again.")
        }
    }
}
