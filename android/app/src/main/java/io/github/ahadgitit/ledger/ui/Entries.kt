package io.github.ahadgitit.ledger.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.ahadgitit.ledger.core.*
import io.github.ahadgitit.ledger.data.Book

@Composable fun EntriesScreen(nav: Nav, b: Book) {
    var q by rememberSaveable { mutableStateOf("") }; var month by rememberSaveable { mutableStateOf<String?>(null) }; var cat by rememberSaveable { mutableStateOf<String?>(null) }; var mode by rememberSaveable { mutableStateOf<String?>(null) }
    val months = remember(b) { b.cycles.asReversed().map { it.name to it.start } }
    val list = remember(b, q, month, cat, mode) {
        val words = q.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val src = if (month == null) b.all else b.cycles.firstOrNull { "${it.start}" == month }?.tx.orEmpty()
        src.filter { t -> (cat == null || t.cat == cat) && (mode == null || t.mode == mode) && words.all { w -> w in t.text || w in Cats.name(t.cat).lowercase() || (w.replace(",", "").toDoubleOrNull()?.let { it == kotlin.math.abs(t.amt) } ?: false) } }.asReversed()
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Field(q, { q = it }, "", hint = "Search a name, note, category or amount", onDone = {}); Gap(10.dp)
        ChipRow { Chip("All months", month == null) { month = null }; months.forEach { (n, s) -> Chip(n, month == "$s") { month = if (month == "$s") null else "$s" } } }; Gap(8.dp)
        ChipRow { Cats.modes.forEach { m -> Chip(m, mode == m) { mode = if (mode == m) null else m } }; val used = remember(b) { b.all.groupingBy { it.cat }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.filter { it.isNotEmpty() } }; used.forEach { c -> Chip(Cats.name(c), cat == c, C.cat(c)) { cat = if (cat == c) null else c } } }
        Row(Modifier.padding(vertical = 10.dp)) { Small(plural(list.size, "entry"), Modifier.weight(1f)); Small("${fmt(list.filter { it.isSpend && it.amt > 0 }.sumOf { it.amt })} spent") }
        // in the order of the sheet, with a heading each time the day changes
        val rows = remember(list) { val o = ArrayList<Any>(); var d: Int? = -1; val sum = list.filter { it.isSpend && it.amt > 0 }.groupBy { it.day }.mapValues { e -> e.value.sumOf { it.amt } }; list.forEach { t -> if (t.day != d) { d = t.day; o += Head(t.day, t.row, if (t.day == null) null else sum[t.day] ?: 0.0) }; o += t }; o }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 104.dp)) {
            items(rows.size, key = { k -> when (val r = rows[k]) { is Head -> "h${r.row}"; is Tx -> r.row; else -> k } }, contentType = { rows[it] is Head }) { k ->
                when (val r = rows[k]) {
                    is Head -> Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) { Text(r.day?.let { dayName(it, b.today) } ?: "No date", Modifier.weight(1f), style = T.small.copy(fontWeight = T.strong.fontWeight), color = C.ink2); r.sum?.let { Text(group(it), style = T.numS, color = C.muted) } }
                    is Tx -> TxLine(r, r.row in b.waiting, showDay = false) { nav.edit(b, r) }
                }
            }
            if (rows.isEmpty()) item { Empty("Nothing matches.") }
        }
    }
}
private class Head(val day: Int?, val row: Int, val sum: Double?)
