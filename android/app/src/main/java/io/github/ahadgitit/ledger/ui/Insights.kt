package io.github.ahadgitit.ledger.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.ahadgitit.ledger.core.*
import io.github.ahadgitit.ledger.data.*
import kotlin.math.abs

@Composable private fun Key(vararg k: Pair<String, androidx.compose.ui.graphics.Color>) = FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) { k.forEach { (n, c) -> Row(verticalAlignment = Alignment.CenterVertically) { Dot(c); Spacer(Modifier.width(6.dp)); Small(n) } } }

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

    val nm = remember(b) { Brain.normal(cyc, b.all) }; Money(b, nm)
    Monthly(nav, b, "Groceries, renovation and home", listOf(Part("Groceries", C.cat("family/home"), Brain.GROCERIES_BEFORE) { Brain.isGroceries(it) }, Part("Renovation", C.cat("shopping")) { it.cat == "renovation" }, Part("Home", C.cat("bills & subscriptions")) { it.cat == "family/home" && !Brain.isGroceries(it) }))
    Monthly(nav, b, "Food", listOf(Part("Food", C.cat("food")) { it.cat == "food" }))
    Monthly(nav, b, "InDrive", listOf(Part("InDrive", C.cat("indrive")) { Logic.rideOf(it) != null }))
    val fee = Forecast.fee(b.plan, "touheed"); val dr = remember(b, fee) { Brain.driver(b.all, "touheed", fee, Brain.firstPeriod(cyc, b.all, b.today), b.today) }; val sk = remember(b) { Logic.skips(b.all, b.today) }
    if (dr.paid > 0) Panel("Touheed: loans against transport", sub = "Since ${dm(dr.per.first().start)}, fee of ${fmt(fee)} from each 15th") {
        val own = sk.filter { it.start >= dr.per.first().start }.sumOf { it.count }; val over = dr.over + if (prefs.ridesOff) own * 650.0 else 0.0
        Text(fmt(abs(over)), style = T.fig); Small(if (over >= 0) "paid beyond the fee, so owed to you" else "still to pay", color = C.ink2)
        Months(dr.per.map { listOf(it.fares, it.loans) }, listOf(C.cat("food"), C.cat("loaned")), dr.per.map { it.label }, "Paid to Touheed each month: " + dr.per.joinToString { "${it.label} transport ${group(it.fares)}, loans ${group(it.loans)}" }) { i -> val p = dr.per[i]; nav.entries("Touheed, ${span(p.start, p.end)}", "Transport ${fmt(p.fares)}, loans ${fmt(p.loans)}" + (if (p.back > 0) ", ${fmt(p.back)} back" else "") + ". ${fmt(abs(p.run))} ${if (p.run >= 0) "ahead" else "behind"} by then.", p.rows) }
        Key("Transport paid" to C.cat("food"), "Loans" to C.cat("loaned")); Rule(8.dp)
        Line("Transport paid", fmt(dr.fares)); Line("Loans given", fmt(dr.loans)); if (dr.back > 0) Line("Paid back", fmtS(-dr.back)); Line("Fee", fmtS(-dr.fees), sub = "${plural(dr.per.size, "month")} of ${fmt(fee)}")
        Small("An estimate: one full fee for every month from the 15th, and loans counted towards it. Check it with Touheed before relying on it.")
        if (own > 0) Toggle("Take off the office rides", prefs.ridesOff, "Rs 650 for each of the $own you paid yourself") { v -> store.setPrefs { it.copy(ridesOff = v) } }
        if (sk.isNotEmpty()) { Gap(8.dp); Small("Office rides you paid for yourself", color = C.ink2); Bars(sk.map { it.count.toDouble() }, sk.map { it.label }, "Office rides paid by yourself, by month", h = 104.dp) { i -> nav.entries("Office rides, ${sk[i].label}", span(sk[i].start, sk[i].end), b.all.filter { t -> t.day != null && t.day in sk[i].start..sk[i].end && Logic.rideOf(t)?.let { r -> sk[i].rides.any { it.day == r.day && it.amt == r.amt } } == true }) } }
    }
    if (nm.any { it.untracked > 0 }) Panel("Money you lost track of", sub = "Entries logged as untracked") {
        Text(fmt(nm.sumOf { it.untracked }), style = T.fig); Small("since ${cyc[0].name}, with nothing logged on ${plural(nm.sumOf { it.blank }, "day")}", color = C.ink2)
        Months(nm.map { listOf(it.untracked) }, listOf(C.accent), names, "Untracked money each month") { i -> nav.entries("Untracked in ${cyc[i].name}", "Nothing logged on ${nm[i].blank} of ${nm[i].days} days", cyc[i].tx.filter { it.cat == "untracked" }) }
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

    val one = remember(b) { Brain.oneOffs(cyc) }
    if (one.isNotEmpty()) Panel("Big single buys", right = { Text(fmt(one.sumOf { it.first.amt }), style = T.num) }) { one.take(8).forEach { (t, _) -> TxLine(t) { nav.edit(b, t) } } }
}

/** What a chart splits into. before is what each month cost ahead of the first entry, where that is known. */
private class Part(val name: String, val color: Color, val before: Double = 0.0, val of: (Tx) -> Boolean)
/** What went to one thing, or a few, each month. Tap a month for its entries. */
@Composable private fun Monthly(nav: Nav, b: Book, title: String, parts: List<Part>) {
    val cyc = b.cycles; val tx = remember(b) { cyc.map { c -> parts.map { p -> c.tx.filter(p.of) } } }; if (tx.all { m -> m.all { it.isEmpty() } }) return
    var tab by rememberSaveable(title) { mutableIntStateOf(0) }; val on = if (tab == 0) parts.indices.toList() else listOf(tab - 1)
    val pre = if (on.any { parts[it].before > 0 }) remember(b) { Brain.earlier(cyc, b.income) } else emptyList(); val n0 = pre.size; val names = pre.map { MONTHS[it.drop(5).toInt() - 1] } + cyc.map { it.name }; val labels = names.map { it.take(3) }
    val v = pre.map { on.map { k -> parts[k].before } } + tx.map { m -> on.map { k -> m[k].sumOf { it.amt } } }; val sums = v.map { it.sum() }; val now = cyc.last(); val full = if (now.open) sums.dropLast(1) else sums; val mid = median(full); val had = sums.count { it > 0 }
    Panel(title) {
        if (parts.size > 1) { Chips { (listOf("All") + parts.map { it.name }).forEachIndexed { k, n -> Chip(n, tab == k) { tab = k } } }; Gap() }
        Text(fmt(sums.last()), style = T.fig); Small("${if (now.open) "so far in" else "in"} ${now.name}", color = C.ink2)
        Small((if (full.size > 1 && mid > 0) "A usual month is about ${fmt(r100(mid))}. " else "") + "${fmt(sums.sum())} in all since ${names[0]}" + (if (had < names.size) ", in $had of ${plural(names.size, "month")}." else "."), Modifier.padding(top = 4.dp))
        Months(v, on.map { parts[it].color }, labels, "$title each month: " + labels.indices.joinToString { "${labels[it]} ${group(sums[it])}" }) { i ->
            val what = "${if (tab == 0) title else parts[tab - 1].name}, ${names[i]}"
            if (i < n0) nav.entries(what, "${fmt(sums[i])}, the usual amount given to Mama. There are no entries from that month.", emptyList()) else nav.entries(what, fmt(sums[i]), on.flatMap { tx[i - n0][it] })
        }
        if (on.size > 1) Key(*parts.map { it.name to it.color }.toTypedArray())
        if (n0 > 0) Small("${names[0]}${if (n0 > 1) " to ${names[n0 - 1]} are" else " is"} from before your entries began, so each counts the usual ${fmt(Brain.GROCERIES_BEFORE)} given to Mama.", Modifier.padding(top = 6.dp))
    }
}
@Composable private fun Money(b: Book, nm: List<Brain.Normal>) {
    val f = remember(b) { Brain.flows(b.cycles, b.income) }; if (f.size < 2) return
    var all by rememberSaveable { mutableStateOf(false) }; var sel by rememberSaveable { mutableIntStateOf(-1) }; val i = if (sel in f.indices) sel else f.lastIndex; val x = f[i]
    val rec = f.sumOf { it.received ?: 0.0 }; val pm = f.lastOrNull { it.pm != null }?.pm; val spent = f.filter { it.known == Brain.Track.TRACKED || it.known == Brain.Track.OPEN }.sumOf { it.spent ?: 0.0 }; val saved = C.cat("bills & subscriptions")
    Panel("Money in, out and saved", sub = "Each month since ${f[0].name}") {
        Row { Kpi("Received", group(rec), Modifier.weight(1f)); Kpi("Spent", group(spent), Modifier.weight(1f)) }; Gap(10.dp)
        Row { Kpi("Saved", pm?.let { group(it) } ?: "\u2013", Modifier.weight(1f)); Kpi("Kept", if (pm != null && rec > 0) "${jround(pm / rec * 100)}%" else "\u2013", Modifier.weight(1f)) }
        FlowRows(f, i, "Pay received each month, split into saved, spent and left over", saved, C.cat("indrive"), if (all) f.size else 6) { sel = it }
        if (f.size > 6) LinkText(if (all) "Show the last 6 months" else "Show all ${f.size} months") { all = !all }
        Key("Saved" to saved, "Spent" to C.cat("indrive"), "Left over" to C.grey)
        Small("Pale orange is spending beyond that month\u2019s pay." + if ((if (all) f else f.takeLast(6)).any { it.known == Brain.Track.PARTIAL }) " ~ is an estimate: the pay less what was saved." else "", Modifier.padding(top = 6.dp)); Rule(8.dp)
        Text(x.name + if (x.known == Brain.Track.OPEN) ", so far" else "", style = T.body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold))
        Line("Received", x.received?.let { fmt(it) } ?: "not entered"); if (x.carry != null) Line("Left from the month before", fmtS(x.carry))
        if (x.known == Brain.Track.NONE) Small("Spending and saving were not tracked that month.")
        else { Line("Spent", fmt(x.spent ?: 0.0), sub = if (x.known == Brain.Track.PARTIAL) "an estimate: the pay less what was saved" else null); Line(if ((x.saved ?: 0.0) < 0) "Taken from Pay myself" else "Saved", fmt(x.saved ?: 0.0)); x.left?.let { Line(if (it >= 0) "Left over" else "From earlier money", fmt(it)) }; x.pm?.let { Line("Pay myself by then", fmt(it), strong = true) } }
        val done = nm.filter { !it.open }; if (done.isNotEmpty()) { Rule(8.dp); Line("A normal month", fmt(median(done.map { it.rest })), sub = "without single buys of 10,000 or more") }
    }
}
