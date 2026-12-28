package io.github.ahadgitit.ledger.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.ahadgitit.ledger.core.*
import io.github.ahadgitit.ledger.data.*
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable fun PlanScreen(nav: Nav, b: Book) = Page {
    val m = b.model
    if (m == null) { Panel("Plan") { Small(b.noModel?.msg ?: "", color = C.ink2); if (b.noModel?.payday == true) { Gap(); Primary("Start the new month", Modifier.fillMaxWidth()) { nav.full = Full.Cycle } } }; return@Page }
    val s = b.plan; val set = nav.store::setPlan; val only = s.onlyFood && !s.shopMode
    val c = remember(m, s) { Forecast.compute(m, s, only) }; val full = remember(m, s) { Forecast.compute(m, s, false) }
    Budget(m, s, c, only, set); FoodDays(m)
    Bills(nav, m, s, full, set); Essentials(m, s, full, set); Advances(m, s, set)
    b.outlook?.let { o -> Lab(o, s, set); Outlook(m, o, s, set); Planned(m, o, s, set) }
    Ghost("Start a new month", Modifier.fillMaxWidth()) { nav.full = Full.Cycle }
}
private typealias SetPlan = ((PlanSettings) -> PlanSettings) -> Unit

@Composable private fun Budget(m: Forecast.Model, s: PlanSettings, c: Forecast.Budget, only: Boolean, set: SetPlan) {
    val food = !s.shopMode; val what = if (food) "food" else "shopping"; val cap = if (food) "shopping" else "food"
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) { Small("Left for", Modifier.weight(1f), C.ink2); Seg(listOf("Food", "Shopping"), if (food) 0 else 1, Modifier.width(196.dp)) { i -> set { it.copy(shopMode = i == 1) } } }
        Gap(8.dp)
        if (c.left == null) { Text("Set your $cap cap", style = T.title); Small("Then this shows what is left for $what until ${dm(m.pay)}.", color = C.ink2) }
        else { Text(fmtS(c.left), style = T.hero, maxLines = 1); val usual = "You usually spend about ${fmt(r100((if (food) m.usualFood else m.usualShop) * m.days))} on $what in that time."
            Small(if (c.left < 0) "What is set aside below already comes to ${fmt(c.left)} more than you have until ${dm(m.pay)}. $usual" else "until ${dm(m.pay)}. $usual", color = C.ink2) }
        Gap()
        if (!only) { MoneyField(if (food) s.shopCap else s.foodCap, "Your $cap cap until payday", hint = if (food) "0" else "not set") { v -> set { if (food) it.copy(shopCap = v) else it.copy(foodCap = v) } }; Gap(8.dp) }
        Rule(6.dp)
        Line("Remaining", fmtS(m.remaining), sub = "column G of the sheet")
        Line("Left for $what", c.left?.let { fmtS(it) } ?: "\u2013", strong = true)
        if (food && c.left != null) Line("Food per day", fmt(floor(max(0.0, c.left) / m.days)), sub = "for the ${plural(m.days, "day")} until ${dm(m.pay)}, today included", strong = true)
        c.money.minus(m.remaining).takeIf { it != 0.0 }?.let { Line("Advances already logged", "+" + group(it), sub = "paid out of Pay myself") }
        Line("Bills to pay", "\u2212" + group(c.bills))
        if (!only) { Line("Essentials", "\u2212" + group(c.ess)); Line("InDrive, expected", "\u2212" + group(c.ride), sub = "${plural(m.ride.days, "day")} at your recent pace"); Line("Your $cap cap", c.cap?.let { if (it == 0.0) "0" else "\u2212" + group(it) } ?: "not set") }
        Rule(6.dp); Line("Pay myself", fmt(c.kept), sub = if (c.adv > 0) "The ${fmt(c.adv)} advance comes back next payday" else null)
        if (c.rec != c.kept) Line("Recommended Pay myself", fmt(c.rec), sub = "This month runs ${fmt(c.short)} short at your usual pace")
        if (food) Toggle("Only food", s.onlyFood, "Leaves out essentials, InDrive and shopping") { v -> set { it.copy(onlyFood = v) } }
    }
}
@Composable private fun FoodDays(m: Forecast.Model) {
    val from = max(m.cur.start, m.today - 29); val d = (from..m.today).toList(); val v = d.map { m.foodByDay[it] ?: 0.0 }
    Panel("Food a day", sub = "This month so far, ${fmt(v.sum() / max(1, d.size))} a day") {
        if (d.size > 9) DayGrid(d, v, m.today, C.cat("food"), "Food spent each day this month")
        else Bars(v, d.map { "${ymd(it).d}" }, "Food spent each day this month", color = { if (d[it] == m.today) C.accent else C.cat("food") })
        Gap(6.dp); Line("Spent on food today", fmt(m.foodToday))
    }
}
@Composable private fun Check(on: Boolean, what: String, f: (Boolean) -> Unit) = Switch(on, f, Modifier.semantics { contentDescription = what }, colors = SwitchDefaults.colors(checkedTrackColor = C.accent2, checkedThumbColor = C.ink, uncheckedTrackColor = C.raise, uncheckedBorderColor = C.axis, uncheckedThumbColor = C.muted))

@Composable private fun Bills(nav: Nav, m: Forecast.Model, s: PlanSettings, c: Forecast.Budget, set: SetPlan) {
    var adding by rememberSaveable { mutableStateOf(false) }
    fun put(k: String, f: (BillEdit) -> BillEdit) = set { p -> val mine = p.bills[m.id].orEmpty(); p.copy(bills = p.bills + (m.id to (mine + (k to f(mine[k] ?: BillEdit()))))) }
    fun extra(f: (List<Named>) -> List<Named>) = set { p -> p.copy(extraBills = p.extraBills + (m.id to f(p.extraBills[m.id].orEmpty()))) }
    Panel("Bills to pay", right = { Text(fmt(c.bills), style = T.num) }) {
        m.bills.forEach { x ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) { Text(x.label, style = T.body, maxLines = 1); Small(if (x.extra) "added by you" else if (x.paid) "paid" + (x.day?.let { " ${dm(it)}" } ?: "") else x.day?.let { "around the ${ordinal(ymd(it).d)}" } ?: "not paid yet", lines = 1) }
                if (x.extra) IconBtn(Ico.close, "Remove ${x.label}") { extra { l -> l.filterIndexed { i, _ -> "x$i" != x.key } } }
                else { MoneyField(x.amt, "", Modifier.width(112.dp), "amount") { v -> put(x.key) { it.copy(amt = v ?: 0.0) } }; Spacer(Modifier.width(10.dp)); Check(x.on, "Count ${x.label}") { v -> put(x.key) { it.copy(on = v) } } }
                if (x.extra) Text(group(x.amt), style = T.num)
            }
        }
        if (adding) NamedForm("Bill", { adding = false }) { n -> extra { it + n }; adding = false } else LinkText("Add another bill") { adding = true }
    }
}
@Composable private fun NamedForm(what: String, cancel: () -> Unit, add: (Named) -> Unit) {
    var n by remember { mutableStateOf("") }; var a by remember { mutableStateOf<Double?>(null) }
    Gap(6.dp); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Field(n, { n = it }, what, Modifier.weight(1.3f)); MoneyField(a, "Amount", Modifier.weight(1f)) { a = it } }; Gap(8.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Ghost("Cancel", Modifier.weight(1f)) { cancel() }; Ghost("Add", Modifier.weight(1f), n.isNotBlank() && (a ?: 0.0) > 0, C.accent) { add(Named(n.trim(), a!!)) } }
}
@Composable private fun Essentials(m: Forecast.Model, s: PlanSettings, c: Forecast.Budget, set: SetPlan) {
    var adding by rememberSaveable { mutableStateOf(false) }
    Panel("Essentials", sub = "What is still to come before payday", right = { Text(fmt(c.ess), style = T.num) }) {
        m.ess.forEach { e ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) { Text(e.label, style = T.body, maxLines = 1); Small(if (e.extra) "added by you" else if (e.spent > 0) "${group(e.spent)} spent already" else "nothing spent yet", lines = 1) }
                if (e.extra) { IconBtn(Ico.close, "Remove ${e.label}") { set { p -> p.copy(essExtra = p.essExtra.filterIndexed { i, _ -> "x$i" != e.key }) } }; Text(group(e.amt), style = T.num) }
                else MoneyField(e.amt, "", Modifier.width(124.dp), group(e.def)) { v -> set { p -> p.copy(ess = if (v == null) p.ess - e.key else p.ess + (e.key to v)) } }
            }
        }
        if (adding) NamedForm("Essential", { adding = false }) { n -> set { it.copy(essExtra = it.essExtra + n) }; adding = false } else LinkText("Add another") { adding = true }
    }
}
@Composable private fun Advances(m: Forecast.Model, s: PlanSettings, set: SetPlan) {
    var open by rememberSaveable { mutableStateOf(false) }; val mine = s.adv[m.id].orEmpty()
    Panel("Paid ahead", sub = "Money given early to Touheed or Mama, out of Pay myself", right = { LinkText(if (open) "Close" else "Change") { open = !open } }) {
        Forecast.PEOPLE.forEach { p ->
            val a = mine[p.key]; val fee = Forecast.fee(s, p.key)
            if (!open) Line("${p.label}, ${p.what}", if ((a?.amt ?: 0.0) > 0) group(a!!.amt) else "none", sub = if ((a?.amt ?: 0.0) > 0) "Next payday ${fmt(max(0.0, fee - a!!.amt))} instead of ${fmt(fee)}" else "${fmt(fee)} each payday")
            else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MoneyField(a?.amt?.takeIf { it > 0 }, "${p.label}, paid ahead", Modifier.weight(1f)) { v -> set { q -> val x = q.adv[m.id].orEmpty(); q.copy(adv = q.adv + (m.id to if (v == null || v <= 0) x - p.key else x + (p.key to Advance(v, x[p.key]?.logged ?: false)))) } }
                    MoneyField(fee, "Each payday", Modifier.weight(1f)) { v -> set { q -> q.copy(fees = if (v == null) q.fees - p.key else q.fees + (p.key to v)) } }
                }
                if (a != null) Toggle("Already logged in the sheet", a.logged) { v -> set { q -> val x = q.adv[m.id].orEmpty(); q.copy(adv = q.adv + (m.id to (x + (p.key to a.copy(logged = v))))) } }
                Gap()
            }
        }
    }
}

@Composable private fun Lab(o: Forecast.Outlook, s: PlanSettings, set: SetPlan) {
    var lab by remember(s.lab) { mutableStateOf(s.lab) }; var from by remember(s.salFrom) { mutableIntStateOf(s.salFrom) }; var more by rememberSaveable { mutableStateOf(false) }
    val r = remember(o, lab, from) { Forecast.lab(o, s.copy(lab = lab, salFrom = from)) }; val n = o.rows.size; val gain = r.path.last() - o.rows.last().bal; val touched = lab.values.any { it != 0 }
    Panel("Future lab", sub = "Slide a cost and see where savings end up", right = { if (touched) LinkText("Reset") { set { it.copy(lab = emptyMap(), salFrom = 0) } } }) {
        Text(fmtS(r.path.last()), style = T.hero.copy(fontSize = T.title.fontSize * 1.4f), maxLines = 1)
        Small(if (!touched) "saved by ${o.rows.last().m.name} ${o.rows.last().m.year} as things are" else "by ${o.rows.last().m.name} ${o.rows.last().m.year}, ${fmt(gain)} ${if (gain >= 0) "more" else "less"} than now", color = C.ink2); Gap(10.dp)
        Lines(listOfNotNull(Curve(o.rows.map { it.bal }, if (touched) C.grey else C.accent, dash = touched), if (touched) Curve(r.path, C.accent, width = 2.5f) else null), n, o.rows.mapIndexed { i, x -> i to x.m.name }.filterIndexed { i, _ -> n <= 6 || i % 2 == 0 }, "Savings in the coming months, as now and with your changes", h = 150.dp)
        if (touched) Small("Dashed is as things are, solid is with your changes.", Modifier.padding(top = 4.dp)); Gap(8.dp)
        val ls = Forecast.LEVERS.filter { (r.month[it.key] ?: 0.0) > 0 || (lab[it.key] ?: 0) != 0 }
        (if (more) ls else ls.take(4)).forEach { l -> Lever(l.label, lab[l.key] ?: 0, -100, 100, "${group(r.month[l.key]!!)} a month", { v -> lab = lab + (l.key to v) }) { set { it.copy(lab = lab.filterValues { x -> x != 0 }) } } }
        if (more) { Lever("Salary", lab["sal"] ?: 0, -50, 100, "${group(r.pay)} a month", { v -> lab = lab + ("sal" to v) }) { set { it.copy(lab = lab.filterValues { x -> x != 0 }) } }
            if ((lab["sal"] ?: 0) != 0) { Small("New salary from", Modifier.padding(bottom = 6.dp)); ChipRow { o.rows.forEachIndexed { i, x -> Chip(x.m.name, from == i) { set { it.copy(salFrom = i) } } } } } }
        LinkText(if (more) "Fewer" else "More, fixed costs and salary") { more = !more }
    }
}
@Composable private fun Lever(label: String, v: Int, lo: Int, hi: Int, sub: String, on: (Int) -> Unit, done: () -> Unit) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.Bottom) { Text(label, Modifier.weight(1f), style = T.body); Small(sub); Spacer(Modifier.width(12.dp)); Text(if (v == 0) "as now" else (if (v > 0) "+" else "\u2212") + "${abs(v)}%", Modifier.widthIn(min = 52.dp), style = T.num, color = if (v == 0) C.muted else C.tintInk, textAlign = androidx.compose.ui.text.style.TextAlign.End) }
        // drops onto a step of 5, and sticks to "as now" near the middle
        Slider(v.toFloat(), { x -> on(((x / 5).roundToInt() * 5).let { if (abs(it) < 5) 0 else it }) }, Modifier.semantics { contentDescription = "$label, percent change" }, valueRange = lo.toFloat()..hi.toFloat(), onValueChangeFinished = done, colors = SliderDefaults.colors(thumbColor = C.accent, activeTrackColor = C.accent2, inactiveTrackColor = C.raise))
    }
}

@Composable private fun Outlook(m: Forecast.Model, o: Forecast.Outlook, s: PlanSettings, set: SetPlan) {
    var table by rememberSaveable { mutableStateOf(false) }; var set2 by rememberSaveable { mutableStateOf(false) }; val l = o.rows.last()
    Panel("Savings outlook", right = { Seg(listOf("6 mo", "12 mo"), if (s.hz == 12) 1 else 0, Modifier.width(150.dp)) { i -> set { it.copy(hz = if (i == 1) 12 else 6) } } }) {
        Text(fmtS(l.bal), style = T.fig); Small("likely by ${l.m.name} ${l.m.year}. Eight times in ten between ${short(l.p10)} and ${short(l.p90)}. About ${fmtS(o.gain)} a month.", color = C.ink2); Gap()
        Lines(listOf(Curve(o.rows.map { it.bal }, C.accent, width = 2.5f)), o.rows.size, o.rows.mapIndexed { i, x -> i to x.m.name }.filterIndexed { i, _ -> o.rows.size <= 6 || i % 2 == 0 }, "Likely savings month by month, with the range around them", band = o.rows.map { it.p90 } to o.rows.map { it.p10 })
        Gap(8.dp); Small("Everyday spending", Modifier.padding(bottom = 6.dp), C.ink2); Seg(listOf("10% lower", "As now", "10% higher"), s.level + 1, Modifier.fillMaxWidth()) { i -> set { it.copy(level = i - 1) } }
        Row { LinkText(if (table) "Hide the months" else "Month by month") { table = !table }; LinkText(if (set2) "Hide assumptions" else "Assumptions") { set2 = !set2 } }
        if (table) o.rows.forEach { r -> Line("${r.m.name} ${r.m.year}", fmtS(r.bal), sub = "pay ${short(r.salary + r.inflow)}, everyday ${short(r.spend)}, shopping ${short(r.shop)}, fixed ${short(r.mama + r.touheed + r.bills)}" + (if (r.planned > 0) ", planned ${short(r.planned)}" else "") + (if (abs(r.surprise) > 0) ", surprises ${short(r.surprise)}" else "")) }
        if (set2) {
            Gap(4.dp); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { MoneyField(s.base ?: Forecast.BASE_PAY, "Salary", Modifier.weight(1f)) { v -> set { it.copy(base = v) } }; MoneyField(s.next?.takeIf { it.first == m.id }?.second, "Next pay only", Modifier.weight(1f), "same") { v -> set { it.copy(next = v?.let { x -> m.id to x }) } } }; Gap()
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { MoneyField(o.shopLimit, "Shopping limit a month", Modifier.weight(1f)) { v -> set { it.copy(shopLimit = v) } }; MoneyField(s.lumpLimit, "Most for a surprise", Modifier.weight(1f), "from history") { v -> set { it.copy(lumpLimit = v) } } }; Gap(4.dp)
            Toggle("Surprise buys", s.lumps, "Single buys of 10,000 or more, as often as you make them") { v -> set { it.copy(lumps = v) } }
            Toggle("Toiletries every other month", s.groomAlt) { v -> set { it.copy(groomAlt = v) } }
        }
    }
}
@Composable private fun Planned(m: Forecast.Model, o: Forecast.Outlook, s: PlanSettings, set: SetPlan) {
    var kind by rememberSaveable { mutableIntStateOf(-1) }
    Panel("One-off money", sub = "Buys you plan and extra money you expect. The outlook counts both.") {
        fun name(ym: String) = MON[ym.substring(5).toInt() - 1] + " " + ym.take(4)
        s.planned.sortedBy { it.ym }.forEach { p -> Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Line(p.label.ifEmpty { "Planned buy" }, "\u2212" + group(p.amt), sub = name(p.ym)) }; IconBtn(Ico.close, "Remove ${p.label}") { set { it.copy(planned = it.planned - p) } } } }
        s.inflows.sortedBy { it.ym }.forEach { p -> Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Line(p.label.ifEmpty { "Money in" }, "+" + group(p.amt), sub = name(p.ym), color = C.good) }; IconBtn(Ico.close, "Remove ${p.label}") { set { it.copy(inflows = it.inflows - p) } } } }
        if (kind < 0) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Ghost("Add a buy", Modifier.weight(1f)) { kind = 0 }; Ghost("Add money in", Modifier.weight(1f)) { kind = 1 } }
        else { var ym by remember { mutableStateOf(o.rows[0].m.ym) }; ChipRow { o.rows.forEach { r -> Chip(r.m.name, ym == r.m.ym) { ym = r.m.ym } } }; NamedForm(if (kind == 0) "Buy" else "From", { kind = -1 }) { n -> val p = Planned(ym, n.label, n.amt); set { if (kind == 0) it.copy(planned = it.planned + p) else it.copy(inflows = it.inflows + p) }; kind = -1 } }
    }
}
