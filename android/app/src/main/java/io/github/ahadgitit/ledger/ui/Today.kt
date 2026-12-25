package io.github.ahadgitit.ledger.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ahadgitit.ledger.core.*
import io.github.ahadgitit.ledger.data.*
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@Composable fun Page(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)

@Composable fun Notice(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, sub: String? = null, action: String? = null, tint: androidx.compose.ui.graphics.Color = C.tintInk, onClick: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.raise).padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), tint); Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 4.dp)) { Text(text, style = T.small, color = C.ink); if (sub != null) Small(sub) }
        if (action != null) LinkText(action, onClick = onClick)
    }
}

@Composable fun TodayScreen(nav: Nav, b: Book) {
    val store = nav.store; val prefs by store.prefs.collectAsStateC()
    Page {
        Hero(nav, b); Accounts(nav, b)
        val tw = remember(b, prefs.dow) { if (b.cycles.isEmpty()) null else Brain.weekly(b.all, b.cycles, b.today, prefs.dow, false).list }
        if (!tw.isNullOrEmpty()) ThisWeek(nav, b, tw)
        b.now?.let { Due(nav, b, it) }
        LastDays(nav, b)
        Panel("Latest entries", right = { LinkText("All") { nav.tab = 2 } }) {
            val l = remember(b) { b.all.asReversed().take(6) }
            if (l.isEmpty()) Empty("Nothing logged yet.") else l.forEach { t -> TxLine(t, t.row in b.waiting) { nav.edit(b, t) } }
        }
    }
}

@Composable private fun Hero(nav: Nav, b: Book) {
    val n = b.now
    if (n == null) {
        val m = b.noModel ?: return
        Panel("Left to spend today") { Small(m.msg, color = C.ink2); if (m.payday) { Gap(); Primary("Start the new month", Modifier.fillMaxWidth()) { nav.full = Full.Cycle } } }
        return
    }
    val m = n.m
    Panel {
        Small("Left to spend today", color = C.ink2); Text(fmtS(n.left), style = T.hero, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Small(if (n.spentToday > 0) "${fmt(n.spentToday)} spent of ${fmt(max(0.0, n.day))} for today" else "Nothing spent yet today", color = C.ink2); Gap()
        val f = if (n.day > 0) (n.spentToday / n.day).coerceIn(0.0, 1.0).toFloat() else 1f
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(C.raise)) { if (f > 0) Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(C.accent)) }
        Gap(14.dp)
        Row { Kpi("Until payday", plural(m.days, "day"), Modifier.weight(1f), dm(m.pay)); Kpi("Free money", fmtS(n.free), Modifier.weight(1f), "after ${fmt(max(0.0, m.remaining - n.free))} of bills") }
        if (n.out != null && n.late != null) {
            Gap(); Rule(); Gap(10.dp)
            val short = m.pay - n.out
            Small(if (short <= 0) "At your usual ${fmt(n.late)} a day this money lasts past payday." else "At your usual ${fmt(n.late)} a day this money lasts until ${dm(n.out - 1)}, ${plural(short, "day")} before payday. ${fmt(max(0.0, n.per(m.pay)))} a day gets you there.", color = C.ink2)
        }
    }
}

@Composable private fun Accounts(nav: Nav, b: Book) {
    val bal = b.balance ?: return; val off = bal.offset
    Panel("Accounts", right = { LinkText("Check") { nav.sheet = Sheet.Balances } }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Grid.ACCOUNTS.forEach { a -> Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(C.raise).clickable { nav.sheet = Sheet.Balances }.padding(horizontal = 10.dp, vertical = 12.dp)) { Small(a, lines = 1); Text(bal.acc[a]?.let { fmtS(it).replace("Rs ", "") } ?: "\u2013", style = T.num.copy(fontSize = T.head.fontSize), maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        }
        Gap(10.dp)
        bal.acc["At home"]?.takeIf { it != 0.0 }?.let { Line("At home", fmtS(it)) }
        b.model?.let { Line("Remaining this month", fmtS(bal.remaining)); Line("Savings kept inside", fmt(it.saved)) }
        if (off != null) {
            Rule(6.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (abs(off) < 1) Ico.check else Ico.alert, null, Modifier.size(18.dp), if (abs(off) < 1) C.good else C.warning); Spacer(Modifier.width(8.dp))
                Small(if (abs(off) < 1) "The accounts match your entries" else "The accounts hold ${fmt(off)} ${if (off < 0) "less" else "more"} than your entries add up to", color = C.ink2)
            }
        }
    }
}

@Composable private fun ThisWeek(nav: Nav, b: Book, w: List<Brain.Week>) {
    val k = w.last(); val days = min(7, b.today - k.start + 1); val u = remember(w) { Brain.usualWeek(w, w.size - 1, 8, days) }
    Panel("This week", onClick = { nav.spending = 0; nav.tab = 1 }, right = { Small("since ${wd(k.start)} ${dm(k.start)}") }) {
        Row(verticalAlignment = Alignment.Bottom) { Text(fmt(k.total), style = T.fig); Spacer(Modifier.width(10.dp)); Small(if (u.n > 0) versus(k.total, u.total, "usual by ${wd(b.today)}") else "", Modifier.padding(bottom = 4.dp), C.ink2) }
        Bars(k.day.toList(), (0..6).map { wd(k.start + it).take(1) }, "Spent each day this week", h = 104.dp, color = { if (k.start + it == b.today) C.accent else C.accent2 })
        val top = k.cat.entries.sortedByDescending { it.value }.take(3).filter { it.value > 0 }
        if (top.isNotEmpty()) { Gap(6.dp); top.forEach { (c, v) -> Line(Cats.name(c), group(v), dot = C.cat(c)) } }
    }
}

@Composable private fun Due(nav: Nav, b: Book, n: Forecast.Today) {
    if (n.due.isEmpty()) return
    Panel("Still to pay", sub = "${fmt(n.due.sumOf { it.amt })} before ${dm(n.m.pay)}, already taken out of the figures above") {
        n.due.forEach { d ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(d.label, style = T.body, maxLines = 1, overflow = TextOverflow.Ellipsis); Small(listOfNotNull(group(d.amt), d.day?.let { "usually around the ${ordinal(ymd(it).d)}" }).joinToString(" \u00b7 ")) }
                Ghost("Log paid") { nav.add(billLine(b, d)) }
            }
        }
    }
}
/** The line to log a bill, worded like the last time it was paid. */
fun billLine(b: Book, d: Forecast.Due): String {
    val last = b.all.lastOrNull { it.amt > 0 && Logic.subKey(it) == d.key }
    return (last?.name ?: d.label) + " " + group(d.amt) + (last?.desc?.takeIf { it.isNotEmpty() && Brain.amount(it.split(" ")[0]) == null }?.let { " $it" } ?: "") + (last?.mode?.takeIf { it in Cats.modes && it != "Sadapay" }?.let { " " + it.lowercase() } ?: "") + if (last == null) " #bills" else ""
}

@Composable private fun LastDays(nav: Nav, b: Book) {
    val l = remember(b) { Brain.lastDays(b.all, b.today, 14) }; val blank = l.dropLast(1).filter { it.n == 0 }
    Panel("Last 14 days", sub = if (blank.isEmpty()) "Every day has an entry." else "${plural(blank.size, "day")} with nothing logged. Tap one to fill it in.") {
        listOf(l.take(7), l.drop(7)).forEach { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                r.forEach { d ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (d.n == 0) C.bg else C.raise).clickable { if (d.n == 0) nav.add(day = d.day) else nav.entries("${wdf(d.day)} ${dm(d.day)}", "${plural(d.n, "entry")}, ${fmt(d.v)} spent", b.all.filter { it.day == d.day }) }
                        .semantics { contentDescription = "${wd(d.day)} ${dm(d.day)}, " + if (d.n == 0) "nothing logged" else fmt(d.v) }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${ymd(d.day).d}", style = T.cap, color = if (d.day == b.today) C.accent else C.muted); Text(if (d.n == 0) "add" else short(d.v), style = T.numS, color = if (d.n == 0) C.muted else C.ink, maxLines = 1)
                    }
                }
            }
        }
    }
}
