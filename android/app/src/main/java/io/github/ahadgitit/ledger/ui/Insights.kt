package io.github.ahadgitit.ledger.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.ahadgitit.ledger.core.*
import io.github.ahadgitit.ledger.data.*
import kotlin.math.abs

@Composable private fun Key(vararg k: Pair<String, androidx.compose.ui.graphics.Color>) = Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) { k.forEach { (n, c) -> Row(verticalAlignment = Alignment.CenterVertically) { Dot(c); Spacer(Modifier.width(6.dp)); Small(n) } } }

@Composable fun InsightsScreen(nav: Nav, b: Book) = Page {
    val store = nav.store; val prefs by store.prefs.collectAsStateC(); val cyc = b.cycles
    if (cyc.size < 2) { Panel { Empty("These need at least one full month.") }; return@Page }
    val names = cyc.map { it.label }

    val tidy = remember(b, prefs.skipped) { Brain.tidy(b.rows, b.all, cyc).filter { it.id !in prefs.skipped } }
    if (tidy.isNotEmpty()) Panel("Worth tidying", sub = "Slips in the sheet that bend the figures here", right = { val f = tidy.filter { it.fix != null }; if (f.size > 1) LinkText("Fix ${f.size}") { store.run { store.fix(f) } } }) {
        tidy.take(6).forEach { t ->
            Column(Modifier.padding(vertical = 6.dp)) {
                Text(t.title, style = T.body); Small("${t.why} Row ${t.row}.")
                Row { LinkText("Leave it", color = C.ink2) { store.setPrefs { it.copy(skipped = it.skipped + t.id) } }; if (t.fix != null) LinkText("Change to ${t.fix.to}") { store.run { store.fix(listOf(t)) } } else b.all.firstOrNull { it.row == t.row }?.let { x -> LinkText("Open") { nav.edit(b, x) } } }
            }
        }
        if (tidy.size > 6) Small("and ${tidy.size - 6} more")
    }

    val nm = remember(b) { Brain.normal(cyc, b.all) }; val done = nm.filter { !it.open }
    Panel("A normal month", sub = "Without single buys of 10,000 or more and money that only passed through") {
        Text(fmt(median(done.map { it.rest })), style = T.fig); Small("the middle of ${plural(done.size, "month")}", color = C.ink2)
        Stacks(nm.map { listOf(it.rest, it.once) }, listOf(C.accent, C.grey), names, "Spending each month, usual and one-off"); Key("Usual" to C.accent, "One-off buys" to C.grey)
        val un = nm.takeLast(4).filter { it.untracked > 0 }; if (un.isNotEmpty()) { Gap(8.dp); Rule(); Line("Untracked lately", fmt(un.sumOf { it.untracked }), sub = un.joinToString(", ") { "${it.label} ${group(it.untracked)}" }) }
        nm.last().let { if (it.blank > 0) Line("Days with nothing logged", "${it.blank} of ${it.days}", sub = "in ${it.name}") }
    }

    val yr = remember(b) { val from = b.today - 364; val span = minOf(365, b.today - cyc[0].start + 1); b.all.filter { it.day != null && it.day >= from && it.isSpend }.groupBy { it.cat }.mapValues { e -> e.value.sumOf { it.amt } / span * 365 }.entries.filter { it.value > 0 }.sortedByDescending { it.value } }
    Panel("What a year costs", sub = "At the pace of the entries so far") {
        Text(fmt(yr.sumOf { it.value }), style = T.fig); Gap(6.dp); yr.take(8).forEach { (k, v) -> BarLine(Cats.name(k), v, yr[0].value, C.cat(k), sub = "${group(v / 12)} a month") { nav.entries(Cats.name(k), "Every entry", b.all.filter { it.cat == k }) } }
    }

    val pr = remember(b) { Brain.prices(cyc, 12) }
    if (pr.isNotEmpty()) Panel("Things you keep buying", sub = "What one costs now against your first months") { pr.take(10).forEach { p -> Line(p.name.replaceFirstChar { it.uppercase() }, group(p.now), sub = "${group(p.year)} a year" + (p.change?.let { if (abs(it) >= 0.03) ", ${if (it > 0) "up" else "down"} ${jround(abs(it) * 100)}% from ${group(p.was)}" else ", same price" } ?: "")) } }

    val ppl = remember(b, prefs.settled) { Brain.people(b.all, prefs.settled).filter { it.key != "touheed" } }
    if (ppl.isNotEmpty()) Panel("People", sub = "Lent and paid back, from entries marked loaned and money in") {
        ppl.sortedByDescending { it.bal }.forEach { p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Line(p.name, if (p.bal > 0) fmt(p.bal) else "settled", sub = "${group(p.given)} given, ${group(p.back)} back" + (p.last?.let { ", last ${dm(it)}" } ?: ""), color = if (p.bal > 0) C.ink else C.muted) { nav.entries(p.name, "Lent and paid back", p.rows) } }
                if (p.bal > 0) LinkText("Settle") { store.setPrefs { it.copy(settled = it.settled + (p.key to b.today)) }; store.say(Message("${p.name} is settled up to today.", "Undo") { store.setPrefs { it.copy(settled = it.settled - p.key) } }) }
            }
        }
        if (prefs.settled.isNotEmpty()) LinkText("Show settled ones again", color = C.ink2) { store.setPrefs { it.copy(settled = emptyMap()) } }
    }

    val fee = Forecast.fee(b.plan, "touheed"); val dr = remember(b, fee) { Brain.driver(b.all, "touheed", fee, cyc.first().start, b.today) }; val sk = remember(b) { Logic.skips(b.all, b.today) }
    if (dr.paid > 0) Panel("Touheed\u2019s account", sub = "Fee of ${fmt(fee)} from each 15th") {
        Line("Paid so far", fmt(dr.paid)); Line("Fees so far", fmt(dr.fees), sub = plural(dr.per.size, "month")); val own = sk.filter { it.start >= dr.per.first().start }.sumOf { it.count }; val over = dr.over + if (prefs.ridesOff) own * 650.0 else 0.0; Line(if (over >= 0) "Paid ahead" else "Still owed", fmt(over), strong = true)
        Small("An estimate: one full fee for every month from the 15th, and loans counted towards it. Check it with Touheed before relying on it.")
        if (own > 0) Toggle("Take off the office rides", prefs.ridesOff, "Rs 650 for each of the $own you paid yourself") { v -> store.setPrefs { it.copy(ridesOff = v) } }
        if (sk.isNotEmpty()) { Gap(8.dp); Small("Office rides you paid for yourself", color = C.ink2); Bars(sk.map { it.count.toDouble() }, sk.map { it.label }, "Office rides paid by yourself, by month", h = 104.dp) { i -> nav.entries("Office rides, ${sk[i].label}", span(sk[i].start, sk[i].end), b.all.filter { t -> t.day != null && t.day in sk[i].start..sk[i].end && Logic.rideOf(t)?.let { r -> sk[i].rides.any { it.day == r.day && it.amt == r.amt } } == true }) } }
    }

    val hc = remember(b) { Brain.homeCosts(cyc) }
    if (hc.any { it.total > 0 }) Panel("Home and family") {
        val full = hc.filter { !it.open }; Text(fmt(median(full.map { it.groceries + it.small })), style = T.fig); Small("a normal month, big one-offs aside", color = C.ink2)
        Stacks(hc.map { listOf(it.groceries, it.small, it.big) }, listOf(C.cat("family/home"), C.cat("indrive"), C.grey), names, "Home costs each month"); Key("Groceries" to C.cat("family/home"), "Small things" to C.cat("indrive"), "Big one-offs" to C.grey)
    }

    val sp = remember(b) { Brain.splurge(cyc, 4) }
    if (sp.any { it.total > 0 }) Panel("Right after payday", sub = "Shopping, fun and toiletries") {
        val t = sp.sumOf { it.total }; val e = sp.sumOf { it.early }; Text("${jround(e / t * 100)}%", style = T.fig); Small("of it goes in the first 4 days", color = C.ink2)
        Stacks(sp.map { listOf(it.early, it.total - it.early) }, listOf(C.cat("shopping"), C.grey), names, "Shopping in the first four days and later") { i -> nav.entries("First 4 days, ${cyc[i].name}", fmt(sp[i].early), sp[i].rows) }; Key("First 4 days" to C.cat("shopping"), "Later" to C.grey)
    }
    val one = remember(b) { Brain.oneOffs(cyc) }
    if (one.isNotEmpty()) Panel("Big single buys", right = { Text(fmt(one.sumOf { it.first.amt }), style = T.num) }) { one.take(8).forEach { (t, _) -> TxLine(t) { nav.edit(b, t) } } }
}
