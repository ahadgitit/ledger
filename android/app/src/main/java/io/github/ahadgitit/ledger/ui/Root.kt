package io.github.ahadgitit.ledger.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ahadgitit.ledger.BuildConfig
import io.github.ahadgitit.ledger.core.*
import io.github.ahadgitit.ledger.data.*
import kotlinx.coroutines.launch

private val TABS = listOf("Today" to Ico.today, "Spending" to Ico.spending, "Entries" to Ico.entries, "Plan" to Ico.plan, "Insights" to Ico.insights)

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Root(nav: Nav, google: Google?, connect: () -> Unit, lockable: Boolean, remind: (Boolean) -> Unit, updates: Updates? = null) {
    val store = nav.store; val book by store.book.collectAsStateC(); val s by store.status.collectAsStateC(); val jobs by store.jobs.collectAsStateC(); val bar = remember { SnackbarHostState() }; var asked by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { store.messages.collect { m -> bar.currentSnackbarData?.dismiss(); launch {
        val r = bar.showSnackbar(m.text, m.action, m.action == null, if (m.action != null) SnackbarDuration.Long else SnackbarDuration.Short)
        // the undo outlives the screen that offered it
        if (r == SnackbarResult.ActionPerformed) m.run?.let { store.run(it) }
    } } }
    // the first opening after an update says that it worked
    if (updates != null) LaunchedEffect(Unit) {
        val p = store.prefs.value; if (p.seen >= BuildConfig.VERSION_CODE) return@LaunchedEffect
        store.setPrefs { it.copy(seen = BuildConfig.VERSION_CODE) }; if (p.connected) bar.showSnackbar("Updated. This is Ledger ${BuildConfig.VERSION_NAME}.", duration = SnackbarDuration.Long)
    }
    val b = book; val full = nav.full
    BackHandler(full != null || nav.tab != 0) { if (nav.full != null) nav.full = null else nav.tab = 0 }
    Scaffold(
        containerColor = C.bg, snackbarHost = { SnackbarHost(bar) { Snackbar(it, shape = RoundedCornerShape(14.dp), containerColor = C.raise, contentColor = C.ink, actionColor = C.accent) } },
        topBar = {
            if (b != null) Row(Modifier.fillMaxWidth().background(C.bg).statusBarsPadding().padding(start = if (full != null) 4.dp else 20.dp, end = 4.dp).height(60.dp), verticalAlignment = Alignment.CenterVertically) {
                if (full != null) IconBtn(Ico.left, "Back") { nav.full = null }
                Column(Modifier.weight(1f)) {
                    Text(when (full) { Full.Settings -> "Settings"; Full.Cycle -> "New month"; null -> TABS[nav.tab].first }, style = T.title, maxLines = 1)
                    if (full == null) Small(when { s.busy -> "Updating"; jobs.isNotEmpty() -> "${plural(jobs.sumOf { it.items.size }, "entry")} waiting to be sent"; else -> "${b.month} \u00b7 read ${ago(s.at)}" }, lines = 1)
                }
                if (full == null) { IconBtn(Ico.refresh, "Read the sheet again", enabled = !s.busy) { store.refresh() }; IconBtn(Ico.settings, "Settings") { nav.full = Full.Settings } }
            }
        },
        bottomBar = {
            if (b != null && full == null) NavigationBar(containerColor = C.panel, tonalElevation = 0.dp) {
                TABS.forEachIndexed { i, (n, ic) -> NavigationBarItem(nav.tab == i, { nav.tab = i }, { Icon(ic, null) }, label = { Text(n, style = T.cap.copy(fontSize = T.cap.fontSize * (0.95f / maxOf(1f, androidx.compose.ui.platform.LocalDensity.current.fontScale / 1.05f))), maxLines = 1, overflow = TextOverflow.Clip, softWrap = false) }, colors = NavigationBarItemDefaults.colors(selectedIconColor = C.tintInk, selectedTextColor = C.ink, indicatorColor = C.tint, unselectedIconColor = C.muted, unselectedTextColor = C.muted)) }
            }
        },
        floatingActionButton = { if (b != null && full == null && b.block != null) FloatingActionButton({ nav.add() }, containerColor = C.accent, contentColor = androidx.compose.ui.graphics.Color(0xFF08192E), shape = RoundedCornerShape(18.dp)) { Icon(Ico.add, "Add an expense", Modifier.size(28.dp)) } },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            if (b == null) { if (s.loaded) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() } else ConnectScreen(google, store, connect) }
            else if (full == Full.Settings) SettingsScreen(nav, google, connect, lockable, remind, updates)
            else if (full == Full.Cycle) CycleScreen(nav, b)
            else PullToRefreshBox(asked && s.busy, { asked = true; store.refresh() }, Modifier.fillMaxSize()) {
                Column {
                    val stuck = jobs.firstOrNull { it.error != null }
                    val note = when { s.signIn -> Triple("Google needs you to sign in again", "Nothing is lost. Entries stay on this phone until then.", "Sign in"); stuck != null -> Triple("An entry could not be sent", stuck.error, "See"); s.error != null -> Triple(s.error!!, "Showing the copy read ${ago(s.at)}.", "Retry"); else -> null }
                    if (note != null) Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) { Notice(if (s.signIn) Ico.lock else Ico.cloud, note.first, note.second, note.third) { if (s.signIn) connect() else if (stuck != null) nav.full = Full.Settings else store.refresh() } }
                    if (note == null && nav.tab == 0 && updates != null) UpdateNotice(updates)
                    key(nav.tab) { when (nav.tab) { 0 -> TodayScreen(nav, b); 1 -> SpendingScreen(nav, b); 2 -> EntriesScreen(nav, b); 3 -> PlanScreen(nav, b); else -> InsightsScreen(nav, b) } }
                }
            }
        }
    }
    LaunchedEffect(s.busy) { if (!s.busy) asked = false }
    val sh = nav.sheet
    if (sh != null && b != null) ModalBottomSheet({ nav.sheet = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = C.bg, contentColor = C.ink, shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) { SheetBody(nav, b, sh) }
}
@Composable fun SheetBody(nav: Nav, b: Book, s: Sheet) = key(s) {
    Column(Modifier.imePadding()) {
        when (s) {
            is Sheet.Add -> AddPanel(nav.store, b, s) { nav.sheet = null }
            is Sheet.Edit -> EditPanel(nav.store, b, s.tx) { nav.sheet = null }
            Sheet.Balances -> BalancesPanel(nav.store, b) { nav.sheet = null }
            is Sheet.Entries -> EntriesPanel(nav, b, s)
        }
    }
}
@Composable fun LockScreen(ask: () -> Unit) = Column(Modifier.fillMaxSize().background(C.bg).padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) { Icon(Ico.lock, null, Modifier.size(40.dp), C.ink2); Gap(16.dp); Text("Ledger is locked", style = T.title); Gap(20.dp); Primary("Unlock", Modifier.width(200.dp), onClick = ask) }
