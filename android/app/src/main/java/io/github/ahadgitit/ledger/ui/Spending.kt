package io.github.ahadgitit.ledger.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahadgitit.ledger.core.*
import io.github.ahadgitit.ledger.data.*
import kotlin.math.max
import kotlin.math.min

@Composable fun SpendingScreen(nav: Nav, b: Book) = Page {
    Seg(listOf("Weeks", "Months"), nav.spending, Modifier.fillMaxWidth()) { nav.spending = it }
    if (b.cycles.isEmpty()) Panel { Empty("No months in the sheet yet.") } else if (nav.spending == 0) Weeks(nav, b) else Months(nav, b)
}

@Composable private fun Pager(title: String, sub: String, back: Boolean, on: Boolean, onBack: () -> Unit, onNext: () -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    IconBtn(Ico.left, "Earlier", enabled = back, onClick = onBack)
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Text(title, style = T.head, maxLines = 1); Small(sub, lines = 1) }
    IconBtn(Ico.right, "Later", enabled = on, onClick = onNext)
}

@Composable private fun ColumnScope.Weeks(nav: Nav, b: Book) {
    val p by nav.store.prefs.collectAsStateC(); val w = remember(b, p.dow, p.everyday) { Brain.weekly(b.all, b.cycles, b.today, p.dow, p.everyday) }; val l = w.list; if (l.isEmpty()) return
    var back by rememberSaveable { mutableIntStateOf(0) }; val i = (l.size - 1 - back).coerceIn(0, l.size - 1); val k = l[i]; val days = if (k.open) min(7, b.today - k.start + 1) else 7
    val u = remember(l, i) { Brain.usualWeek(l, i, 8, days) }; var byItem by rememberSaveable { mutableStateOf(false) }; val has = u.n > 0
    Panel {
        Pager(if (back == 0) "This week" else if (back == 1) "Last week" else span(k.start, k.end), if (back < 2) span(k.start, k.end) else "$back weeks ago", i > 0, back > 0, { back++ }, { back-- }); Gap(8.dp)
        Text(fmt(k.total), style = T.hero, modifier = Modifier.align(Alignment.CenterHorizontally))
        Small(if (!has) "The first full week, so nothing to compare with yet." else versus(k.total, u.total, if (k.open && days < 7) "usual by ${wd(b.today)}" else "a usual week").replaceFirstChar { it.uppercase() }, Modifier.align(Alignment.CenterHorizontally), C.ink2); Gap(8.dp)
        Bars(k.day.toList(), (0..6).map { wd(k.start + it) }, "Spent each day, with a tick at the usual for that weekday", usual = if (has) u.day else null, color = { if (k.start + it == b.today) C.accent else C.accent2 }) { d -> val day = k.start + d; val t = k.tx.filter { it.day == day }; if (t.isNotEmpty()) nav.entries("${wdf(day)} ${dm(day)}", fmt(t.sumOf { it.amt }), t) else if (day <= b.today) nav.add(day = day) }
        if (has) Small("The tick is what that weekday usually costs. Tap a day to see it.", Modifier.padding(top = 6.dp))
        if (k.open && has && days < 7) { Gap(8.dp); Line("Where it usually ends up", fmt(k.total + u.rest), sub = "with ${fmt(u.rest)} more in the days left") }
        Gap(4.dp); Toggle("Everyday spending only", p.everyday, "Leaves out bills, family, transport, loans and buys of 10,000 or more") { v -> nav.store.setPrefs { it.copy(everyday = v) } }
    }
    Panel("Where it went", right = { Seg(listOf("Category", "Item"), if (byItem) 1 else 0, Modifier.width(184.dp)) { byItem = it == 1 } }) {
        val rows = if (byItem) k.item.values.sortedByDescending { it.v }.take(12).map { Triple(it.key, it.v, it.cat) } else k.cat.entries.sortedByDescending { it.value }.map { Triple(it.key, it.value, it.key) }
        val mx = max(rows.maxOfOrNull { it.second } ?: 0.0, if (has) rows.maxOfOrNull { if (byItem) u.item(it.first) else u.cat(it.first) } ?: 0.0 else 0.0)
        if (rows.isEmpty()) Empty("Nothing spent.")
        rows.forEach { (key, v, c) ->
            val us = if (!has) null else if (byItem) u.item(key) else u.cat(key)
            BarLine(if (byItem) key.replaceFirstChar { it.uppercase() } else Cats.name(key), v, mx, C.cat(c), us, listOfNotNull(if (k.total > 0) "${jround(v / k.total * 100)}%" else null, if (us != null && us > 0) versus(v, us) else if (has) "not in a usual week" else null).joinToString(" \u00b7 ")) {
                nav.entries(if (byItem) key.replaceFirstChar { it.uppercase() } else Cats.name(key), "${span(k.start, k.end)}, ${fmt(v)}", k.tx.filter { if (byItem) Brain.itemName(it) == key else it.cat == key }) }
        }
        if (has) { val gone = u.run { l.subList(max(0, i - 8), i).flatMap { if (byItem) it.item.keys else it.cat.keys }.distinct().filter { x -> (if (byItem) item(x) else cat(x)) > 0 && x !in (if (byItem) k.item.keys else k.cat.keys) } }
            if (gone.isNotEmpty()) Small("Usual but not this week: " + gone.take(5).joinToString(", ") { (if (byItem) it else Cats.name(it)) + " (" + group(if (byItem) u.item(it) else u.cat(it)) + ")" } + ".", Modifier.padding(top = 8.dp)) }
    }
    val from = max(0, l.size - 12); val shown = l.subList(from, l.size)
    val paid = remember(l) { b.cycles.mapNotNull { c -> shown.indexOfFirst { c.start in it.start..it.end }.takeIf { it > 0 }?.let { it to c } }.toMap() }
    Panel("Week by week", sub = "Tap a week to open it. Weeks under a green line came before that payday.") {
        val full = shown.filter { !it.open && !it.part }; val med = median(full.map { it.total })
        val big = shown.maxOf { it.total }; val cap = if (full.size > 5 && med > 0 && big > med * 3) med * 3 else null
        RowBars(shown.map { listOf(it.total) }, listOf(C.accent2), shown.map { dm(it.start) }, "Spending in the last ${shown.size} weeks", line = med, cap = cap, sel = (i - from).takeIf { it >= 0 }, marks = paid.mapValues { (_, c) -> "${c.name} pay, ${dm(c.start)}" }) { back = l.size - 1 - (from + it) }
        Small("The dashed line is the middle week, ${fmt(med)}." + if (cap != null) " A pointed end is a week too big to draw to scale." else "", Modifier.padding(top = 6.dp))
    }
    WeekGrid(shown, paid.keys, (i - from).takeIf { it >= 0 }, { back = l.size - 1 - (from + it) }) { k, c -> nav.entries(Cats.name(c), "${span(k.start, k.end)}, ${fmt(k.cat[c] ?: 0.0)}", k.tx.filter { it.cat == c }) }
    if (w.lost > 0) Small("${plural(w.lost, "entry")} ${if (w.lost == 1) "has" else "have"} no usable date and ${if (w.lost == 1) "is" else "are"} left out here.")
}

/** Every category in every week, newest week first. The names stay put while the weeks scroll. */
@Composable private fun WeekGrid(l: List<Brain.Week>, paid: Set<Int>, sel: Int?, open: (Int) -> Unit, show: (Brain.Week, String) -> Unit) {
    val cats = remember(l) { l.flatMap { it.cat.keys }.distinct().map { c -> c to l.sumOf { max(0.0, it.cat[c] ?: 0.0) } }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first } }
    if (cats.isEmpty() || l.size < 2) return
    var all by rememberSaveable { mutableStateOf(false) }; val rows = if (all) cats else cats.take(8); val em = with(LocalDensity.current) { 12.sp.toDp() }; val high = em * 3; val cell = em * 3.9f
    Panel("What each week went on", sub = "Newest first, swipe for older weeks. Tap an amount to see its entries.") {
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.width(em * 7.1f)) {
                Spacer(Modifier.height(high)); rows.forEach { c -> Box(Modifier.height(high).padding(end = 6.dp), contentAlignment = Alignment.CenterStart) { Text(Cats.name(c), style = T.cap, color = C.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis) } }
                Box(Modifier.height(high), contentAlignment = Alignment.CenterStart) { Text("Total", style = T.cap, color = C.ink, maxLines = 1) }
            }
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                for (k in l.indices.reversed()) { val w = l[k]
                    Column(Modifier.width(cell)) {
                        Column(Modifier.fillMaxWidth().height(high).padding(1.dp).clip(RoundedCornerShape(5.dp)).background(if (sel == k) C.raise else Color.Transparent).clickable { open(k) }, Arrangement.Center, Alignment.CenterHorizontally) { dm(w.start).split(" ").forEach { Text(it, style = T.cap.copy(lineHeight = 14.sp), color = if (sel == k) C.ink else C.muted, maxLines = 1) } }
                        rows.forEach { c -> val v = w.cat[c] ?: 0.0; val top = l.maxOf { it.cat[c] ?: 0.0 }
                            Box(Modifier.fillMaxWidth().height(high).padding(1.dp).clip(RoundedCornerShape(5.dp)).background(C.raise).background(if (v > 0) C.cat(c).copy(alpha = (0.18 + 0.52 * v / top).toFloat()) else Color.Transparent).then(if (v > 0) Modifier.clickable(onClickLabel = "${Cats.name(c)}, week of ${dm(w.start)}") { show(w, c) } else Modifier), contentAlignment = Alignment.Center) { if (v > 0) Text(short(v), style = T.numS, color = C.ink, maxLines = 1, softWrap = false) }
                        }
                        Box(Modifier.fillMaxWidth().height(high), contentAlignment = Alignment.Center) { Text(if (w.total > 0) short(w.total) else "\u2013", style = T.numS, color = C.ink, maxLines = 1, softWrap = false) }
                    }
                    if (k in paid) Box(Modifier.padding(horizontal = 3.dp).width(1.5.dp).height(high * (rows.size + 2)).background(C.good.copy(alpha = 0.55f)))
                }
            }
        }
        if (cats.size > 8) LinkText(if (all) "Show the 8 biggest" else "Show all ${cats.size} categories") { all = !all }
        Small("A stronger colour is a bigger week for that category. The green line is a payday.", Modifier.padding(top = 4.dp))
    }
}

@Composable private fun ColumnScope.Months(nav: Nav, b: Book) {
    var back by rememberSaveable { mutableIntStateOf(0) }; val i = (b.cycles.size - 1 - back).coerceIn(0, b.cycles.size - 1); val c = b.cycles[i]; val a = remember(b, i) { Logic.aggregate(c) }; val prev = b.cycles.getOrNull(i - 1); val pa = remember(b, i) { prev?.let { Logic.aggregate(it) } }
    val len = (if (i < b.cycles.size - 1) b.cycles[i + 1].start else c.end + 1) - c.start; val upto = if (c.open) b.today - c.start else Int.MAX_VALUE
    Panel {
        Pager(c.name, "${dm(c.start)} \u2013 ${dm(c.end)}", i > 0, back > 0, { back++ }, { back-- }); Gap(8.dp)
        Text(fmt(a.spent), style = T.hero, modifier = Modifier.align(Alignment.CenterHorizontally)); val same = if (pa == null || prev == null) null else prev.tx.filter { it.isSpend && it.day != null && it.day - prev.start <= upto }.sumOf { it.amt }
        Small(if (same == null) "spent" else versus(a.spent, same, if (c.open) "${prev!!.name} by this day" else prev!!.name).replaceFirstChar { it.uppercase() }, Modifier.align(Alignment.CenterHorizontally), C.ink2); Gap(14.dp)
        Row { Kpi("A day", group(a.spent / max(1, min(len, upto.let { if (it == Int.MAX_VALUE) len else it + 1 }))), Modifier.weight(1f)); Kpi("Pay myself", group(a.saved), Modifier.weight(1f)); Kpi(if (c.open) "Remaining" else "Left over", c.bal?.let { fmtS(it.remaining).replace("Rs ", "") } ?: "\u2013", Modifier.weight(1f)) }
    }
    Panel("How it built up", sub = if (prev != null) "Blue is ${c.name}, grey is ${prev.name}, by days since payday" else "By days since payday") {
        fun path(x: Cycle, n: Int): List<Double> { val d = DoubleArray(n); x.tx.forEach { t -> if (t.isSpend && t.day != null) { val k = t.day - x.start; if (k in 0 until n) d[k] += t.amt } }; var s = 0.0; return d.map { s += it; s } }
        val pl = prev?.let { c.start - it.start } ?: 0; val n = max(31, max(len, pl)); val mine = path(c, if (c.open) min(len, upto + 1) else len)
        Lines(listOfNotNull(prev?.let { Curve(path(it, pl), C.grey) }, Curve(mine, C.accent, width = 2.5f)), n, listOf(0 to "Payday", 10 to "10", 20 to "20", 30 to "30"), "Total spent since payday")
        val big = c.tx.filter { it.isSpend && it.amt >= 10000 }; if (big.isNotEmpty()) Small("Jumps: " + big.sortedByDescending { it.amt }.take(4).joinToString(", ") { "${it.name} ${short(it.amt)}" } + ".", Modifier.padding(top = 6.dp))
    }
    Panel("Categories", sub = if (prev != null) "The tick is ${prev.name}, whole month" else null) {
        val r = a.by.entries.filter { it.value > 0 }.sortedByDescending { it.value }; val mx = max(r.maxOfOrNull { it.value } ?: 0.0, r.maxOfOrNull { pa?.by?.get(it.key) ?: 0.0 } ?: 0.0)
        r.forEach { (k, v) -> BarLine(Cats.name(k), v, mx, C.cat(k), pa?.by?.get(k), listOfNotNull("${jround(v / max(1.0, a.spent) * 100)}%", pa?.by?.get(k)?.let { "${group(it)} in ${prev!!.name}" }).joinToString(" \u00b7 ")) { nav.entries(Cats.name(k), "${c.name}, ${fmt(v)}", c.tx.filter { it.cat == k }) } }
    }
    val bills = remember(b, i) { Logic.bills(b.cycles, i) }
    if (bills.isNotEmpty()) Panel("Bills") { bills.forEach { x -> Line(x.label, group(x.amount), sub = if (x.status == "paid") x.day?.let { "Paid ${dm(it)}" } ?: "Paid" else if (c.open) "Not paid yet" + (x.day?.let { ", usually around the ${ordinal(ymd(it).d)}" } ?: "") else "Not logged in ${c.name}", color = if (x.status == "paid") C.ink else C.muted) } }
    Panel("Largest") { c.tx.filter { it.isSpend && it.amt > 0 }.sortedByDescending { it.amt }.take(8).forEach { t -> TxLine(t, t.row in b.waiting) { nav.edit(b, t) } } }
    val rides = remember(b, i) { Logic.rides(c.tx) }
    if (rides.isNotEmpty()) Panel("InDrive", sub = "${plural(rides.size, "ride")}, ${fmt(rides.sumOf { it.amt })}, ${fmt(rides.sumOf { it.amt } / rides.size)} each", right = { LinkText("Show all") { nav.entries("InDrive in ${c.name}", "${plural(rides.size, "ride")}, ${fmt(rides.sumOf { it.amt })}", c.tx.filter { Logic.rideOf(it) != null }) } }) {
        rides.groupBy { it.route }.entries.sortedByDescending { e -> e.value.sumOf { it.amt } }.take(6).forEach { (k, v) -> Line(k, group(v.sumOf { it.amt }), sub = plural(v.size, "ride")) }
        val off = rides.count { it.office }; if (off > 0) { Rule(6.dp); Line("To or from the office", plural(off, "ride")) }
    }
}
