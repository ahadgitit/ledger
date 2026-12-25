package io.github.ahadgitit.ledger.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.ahadgitit.ledger.core.*
import io.github.ahadgitit.ledger.data.*

/** Starts the next month: real balances on payday, salary and the new Pay myself total. */
@Composable fun CycleScreen(nav: Nav, b: Book) {
    val store = nav.store; val lm = remember(b) { store.lastMonth(b) }
    if (lm == null) { Page { Panel { Empty("No month heading found in the Tracking tab.") } }; return }
    val next = remember(lm.name) { MONTHS[(MONTHS.indexOfFirst { it.take(3).equals(lm.name.take(3), true) } + 1) % 12] }
    var month by remember { mutableStateOf(next) }; var day by remember { mutableIntStateOf(b.today) }; var salary by remember { mutableStateOf<Double?>(null) }; var saved by remember { mutableStateOf<Double?>(lm.savings.takeIf { it > 0 }) }
    val acc = remember { mutableStateMapOf<String, Double?>() }; val by = remember { mutableStateMapOf<String, Boolean>() }
    var mama by remember { mutableStateOf<Double?>(Forecast.fee(b.plan, "mama") - (b.plan.adv[b.model?.id ?: ""]?.get("mama")?.amt ?: 0.0)) }; var mamaMode by remember { mutableStateOf("Sadapay") }; var close by remember { mutableStateOf(true) }; var sure by remember { mutableStateOf(false) }
    val order = listOf("ABL", "Sadapay", "Cash", "At home")
    fun value(k: String): Double? = if (by[k] == true) acc[k] else (lm.block.acc[k]?.value ?: 0.0) + if (k == "ABL") salary ?: 0.0 else 0.0
    val vals = order.map { it to value(it) }; val start = vals.sumOf { it.second ?: 0.0 }; val left = start - (saved ?: 0.0) - (mama ?: 0.0)
    val bad = when { salary == null || salary!! <= 0 -> "Enter the salary you received."; saved == null -> "Enter your Pay myself total."; vals.any { it.second == null } -> "Enter every balance, 0 if it is empty."; month.equals(lm.name, true) -> "$month is already the current month."; else -> null }
    Page {
        Panel("The new month") {
            Small("Month", Modifier.padding(bottom = 6.dp), C.ink2); ChipRow { listOf(next, MONTHS[(MONTHS.indexOf(next) + 1) % 12]).forEach { m -> Chip(m, month == m) { month = m } } }; Gap()
            Small("Payday was", Modifier.padding(bottom = 6.dp), C.ink2); DayPick(day, b.today) { day = it }; Gap()
            MoneyField(salary, "Salary received", hint = "150,000") { salary = it }
        }
        Panel("Accounts now", sub = "With the salary in ABL. Correct any that differ from the real thing.") { order.forEach { k -> MoneyField(value(k), k) { acc[k] = it; by[k] = true }; Gap(10.dp) }; Line("Month start", fmt(start), strong = true) }
        Panel("Set aside") {
            MoneyField(saved, "Pay myself, your total savings now") { saved = it }
            saved?.let { v -> val d = v - lm.savings; Small(if (d == 0.0) "Same as ${lm.name}: nothing new saved yet." else "${if (d > 0) "Up" else "Down"} ${fmt(d)} from ${lm.name}\u2019s ${fmt(lm.savings)}.", Modifier.padding(top = 4.dp)) }; Gap()
            MoneyField(mama, "Groceries to Mama", hint = "0 to leave it out") { mama = it }; Gap(8.dp); if ((mama ?: 0.0) > 0) Seg(Cats.modes, Cats.modes.indexOf(mamaMode), Modifier.fillMaxWidth()) { mamaMode = Cats.modes[it] }
            Gap(8.dp); Toggle("Close ${lm.name}\u2019s Spent sum", close, "So rows of the new month never count in it") { close = it }
        }
        Panel("Left to spend in $month") {
            Text(fmtS(left), style = T.hero, maxLines = 1); Small("after Pay myself and groceries. Bills come out of this.", color = C.ink2); Gap()
            if (bad != null) Small(bad, color = C.warning, modifier = Modifier.padding(bottom = 8.dp))
            if (!sure) Primary("Review", Modifier.fillMaxWidth(), bad == null) { sure = true }
            else {
                Small("This writes a new block under row ${lm.end} of the Tracking tab: the $month heading, Pay myself ${fmt(saved ?: 0.0)}${if ((mama ?: 0.0) > 0) ", groceries ${fmt(mama!!)} from $mamaMode" else ""}, the balances and the sums. The salary goes in the Income tab.", color = C.ink2); Gap()
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Ghost("Back", Modifier.weight(1f).height(50.dp)) { sure = false }
                    Primary("Start $month", Modifier.weight(1.4f), bad == null) { val c = Writer.NewCycle(month, day, salary!!, saved!!, vals.associate { it.first to it.second!! }, mama ?: 0.0, mamaMode, close); store.run { store.newCycle(c) }; nav.full = null; nav.tab = 0 } }
            }
        }
    }
}
