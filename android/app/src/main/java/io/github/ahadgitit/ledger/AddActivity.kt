package io.github.ahadgitit.ledger

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.ahadgitit.ledger.data.*
import io.github.ahadgitit.ledger.ui.*

/** Adding without opening the app: from the widget, the tile, a shortcut, the reminder or text shared from another app. */
class AddActivity : ComponentActivity() {
    private var start by mutableStateOf(Sheet.Add())
    override fun onCreate(state: Bundle?) {
        super.onCreate(state); enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0)); start = read(intent); app.store.newDay()
        setContent { LedgerTheme { Over(app.store, start, app.store.prefs.value.lock, ::finish, ::openApp) { Toast.makeText(this, it, Toast.LENGTH_LONG).show(); finish() } } }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); start = read(intent) }
    private fun read(i: Intent): Sheet.Add {
        val s = i.getStringExtra("line") ?: (i.getCharSequenceExtra(Intent.EXTRA_TEXT) ?: i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT))?.toString()?.replace(Regex("\\s+"), " ")?.trim()?.take(300) ?: ""
        return Sheet.Add(s)
    }
    private fun openApp() { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish() }
    companion object {
        /** The data URI only keeps one pending intent apart from another. */
        fun intent(c: Context, line: String = ""): Intent = Intent(c, AddActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse("ledger:add/" + Uri.encode(line))).putExtra("line", line).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}

@Composable fun Over(store: Store, start: Sheet.Add, hide: Boolean, close: () -> Unit, openApp: () -> Unit, said: (String) -> Unit) {
    val book by store.book.collectAsStateC(); val s by store.status.collectAsStateC(); val b = book; var done by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { store.messages.collect { if (done) said(it.text) } }
    Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(remember { MutableInteractionSource() }, null, onClick = close), Alignment.BottomCenter) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().statusBarsPadding().padding(top = 24.dp).clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(C.bg).clickable(remember { MutableInteractionSource() }, null) {}.navigationBarsPadding().imePadding().padding(top = 18.dp)) {
            if (b?.block != null) key(start) { AddPanel(store, b, start, hide, focusNow = start.text.isEmpty()) { done = true } }
            else Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) { if (s.loaded) CircularProgressIndicator() else { Small("Open Ledger once and connect your sheet, then you can add from here.", color = C.ink2); Gap(); Primary("Open Ledger", Modifier.fillMaxWidth(), onClick = openApp) } }
        }
    }
}
