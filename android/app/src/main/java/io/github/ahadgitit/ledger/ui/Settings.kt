package io.github.ahadgitit.ledger.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.ahadgitit.ledger.BuildConfig
import io.github.ahadgitit.ledger.core.*
import io.github.ahadgitit.ledger.data.*

fun ago(at: Long): String = if (at == 0L) "never" else if (System.currentTimeMillis() - at < 60_000) "just now" else DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString().lowercase()
fun open(c: Context, url: String) { runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
private fun copy(c: Context, what: String, s: String) = c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(what, s))

/** What Google Cloud needs to know about this app, once. */
@Composable fun SetupPanel(google: Google?, store: Store) {
    val c = LocalContext.current; val sha = remember { google?.fingerprint().orEmpty() }
    Panel("One-time setup", sub = "Google only lets apps it knows ask for your sheet. This is done once, in the Google Cloud project the web app uses.") {
        listOf("Open the page below, signed in as the owner of the project.", "Choose \u201cAndroid\u201d as the application type.", "Paste the package name and the SHA-1 fingerprint from here, then Create.", "Come back and tap Connect. A new entry can take a few minutes to work.").forEachIndexed { i, t -> Row(Modifier.padding(vertical = 4.dp)) { Text("${i + 1}", Modifier.width(24.dp), style = T.num, color = C.muted); Text(t, style = T.small, color = C.ink2) } }; Gap(8.dp)
        listOf("Package name" to c.packageName, "SHA-1" to sha).forEach { (k, v) -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) { Column(Modifier.weight(1f)) { Small(k); SelectionContainer { Text(v, style = T.numS) } }; LinkText("Copy") { copy(c, k, v); store.say(Message("$k copied.")) } } }; Gap(8.dp)
        Ghost("Open Google Cloud", Modifier.fillMaxWidth()) { open(c, "https://console.cloud.google.com/auth/clients/create?project=${Google.PROJECT}") }
    }
}

@Composable fun ConnectScreen(google: Google?, store: Store, connect: () -> Unit) {
    val s by store.status.collectAsStateC()
    Page {
        Gap(24.dp); Text("Ledger", style = T.hero); Text("Your Monthly Expense Tracking sheet, as an app. Entries you add here go straight into the same sheet the web app uses.", style = T.body, color = C.ink2)
        Gap(8.dp); Primary(if (s.busy) "Connecting" else "Connect Google Sheets", Modifier.fillMaxWidth(), !s.busy, connect)
        s.error?.let { Notice(Ico.alert, it, tint = C.warning) }
        Gap(4.dp); SetupPanel(google, store)
    }
}

@Composable fun SettingsScreen(nav: Nav, google: Google?, connect: () -> Unit, lockable: Boolean, remind: (Boolean) -> Unit, updates: Updates? = null) {
    val store = nav.store; val p by store.prefs.collectAsStateC(); val s by store.status.collectAsStateC(); val jobs by store.jobs.collectAsStateC(); val c = LocalContext.current; var setup by remember { mutableStateOf(false) }; var out by remember { mutableStateOf(false) }
    Page {
        Panel("Google Sheet") {
            Line("Last read", ago(s.at)); if (s.signIn) { Gap(4.dp); Primary("Sign in again", Modifier.fillMaxWidth(), onClick = connect); Gap(4.dp) }; s.error?.let { Small(it, color = C.warning) }
            Row { LinkText("Read again") { store.refresh() }; LinkText("Open the sheet") { open(c, "https://docs.google.com/spreadsheets/d/$SHEET_ID/edit") } }
        }
        if (jobs.isNotEmpty()) Panel("Waiting to be sent", sub = "Kept on this phone until the sheet has them") {
            jobs.forEach { j -> Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Line(j.items.joinToString(", ") { it.name }, fmtS(j.items.sumOf { it.amt }), sub = j.error ?: ago(j.at)) }; IconBtn(Ico.trash, "Drop ${j.items[0].name}") { store.discard(j.id); store.say(Message("Dropped. It was not added to the sheet.")) } } }
            LinkText("Send now") { store.refresh() }
        }
        Panel("Adding") {
            Toggle("Evening reminder", p.remind, "Only on days with nothing logged") { remind(it) }
            if (p.remind) ChipRow { (18..23).forEach { h -> Chip("${h - 12} pm", p.remindAt == h) { store.setPrefs { it.copy(remindAt = h) }; Work.remind(c, true, h) } } }
        }
        Panel("Privacy") {
            Toggle("Lock the app", p.lock, if (lockable) "Asks for your fingerprint, face or screen lock" else "Set a screen lock on the phone first", enabled = lockable) { v -> store.setPrefs { it.copy(lock = v) } }
            Toggle("Hide balances on the widget", p.hideWidget) { v -> store.setPrefs { it.copy(hideWidget = v) } }
        }
        Panel("Weeks start on") { ChipRow { listOf(1, 5, 6, 0).forEach { d -> Chip(WDF[d], p.dow == d) { store.setPrefs { it.copy(dow = d) } } } } }
        if (updates != null) UpdatePanel(updates)
        Panel("Google setup", right = { LinkText(if (setup) "Close" else "Show") { setup = !setup } }) { Small("Only needed if signing in fails.") }
        if (setup) SetupPanel(google, store)
        if (!out) Ghost("Disconnect this phone", Modifier.fillMaxWidth()) { out = true }
        else Panel("Disconnect?") { Small("The copy of the sheet on this phone is removed. The sheet itself is not touched.${if (jobs.isNotEmpty()) " ${plural(jobs.size, "entry")} still waiting stay here until you connect again." else ""}", color = C.ink2); Gap(); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Ghost("Stay", Modifier.weight(1f)) { out = false }; Ghost("Disconnect", Modifier.weight(1f)) { store.forget(); nav.full = null } } }
        if (updates == null) Small("Ledger ${BuildConfig.VERSION_NAME}", Modifier.padding(horizontal = 4.dp))
    }
}

private fun start(c: android.content.Context, u: Updates) { if (Installer.allowed(c)) u.update() else Installer.ask(c) }
private fun doing(s: UpdateState) = if (s.step == Step.LOADING) "Downloading, ${(s.done * 100).toInt()}%" else "Installing. Ledger closes for a moment, then open it again."

/** On Today, only when there is a newer version. */
@Composable fun UpdateNotice(u: Updates) {
    val s by u.state.collectAsStateC(); val r = s.next ?: return; val c = LocalContext.current; val busy = s.step == Step.LOADING || s.step == Step.INSTALLING
    Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) { Notice(Ico.download, "Ledger ${r.name} is ready", if (busy) doing(s) else s.error ?: r.notes.ifEmpty { null }, if (busy) null else "Update") { start(c, u) } }
}
@Composable fun UpdatePanel(u: Updates) {
    val s by u.state.collectAsStateC(); val r = s.next; val c = LocalContext.current; val busy = s.step == Step.LOADING || s.step == Step.INSTALLING; val ok = remember(s) { Installer.allowed(c) }
    Panel("App updates", right = { if (r == null && s.step == Step.IDLE) LinkText("Check") { u.check(true) } }) {
        Line("Installed", "Ledger ${BuildConfig.VERSION_NAME}")
        s.error?.let { Small(it, color = C.warning) }
        if (r == null) { if (s.step == Step.CHECKING) Small("Looking for a newer version") else if (s.asked && s.error == null) Small("This is the newest version.") }
        else {
            Line("Available", "Ledger ${r.name}", sub = r.notes.ifEmpty { null }); Gap(4.dp)
            if (busy) Small(doing(s), color = C.ink2) else { if (!ok) { Small("Android asks once: allow Ledger to install apps, come back here and tap Update.", color = C.ink2); Gap(8.dp) }; Primary("Update", Modifier.fillMaxWidth()) { start(c, u) } }
        }
    }
}
