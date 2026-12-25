package io.github.ahadgitit.ledger.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ahadgitit.ledger.core.*
import io.github.ahadgitit.ledger.data.*
import kotlin.math.abs

/** What the balances are and will be. Shown while adding, so a slip is seen before it is saved. */
@Composable fun BalanceStrip(b: Book, items: List<Item>, hide: Boolean = false) {
    val block = b.block ?: return; val ch = Grid.changes(block, Grid.effect(items)).associateBy { it.acct }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Grid.ACCOUNTS.forEach { a ->
            val c = block.acc[a]; val x = ch[a]
            Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (x != null) C.tint else C.raise).padding(horizontal = 12.dp, vertical = 9.dp)) {
                Small(a, color = if (x != null) C.tintInk else C.muted, lines = 1)
                Text(if (hide) "\u2022\u2022\u2022\u2022" else if (c == null) "\u2013" else fmtS(x?.next ?: c.value).replace("Rs ", ""), style = T.num, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Small(if (x == null) " " else (if (x.next < x.old) "\u2212" else "+") + group(x.next - x.old), color = C.tintInk, lines = 1)
            }
        }
    }
}

private class Over(val mode: String? = null, val cat: String? = null, val day: Int? = null)

/** The add screen, in the app and over the home screen. */
@Composable fun AddPanel(store: Store, b: Book, start: Sheet.Add, hide: Boolean = false, focusNow: Boolean = true, onDone: () -> Unit) {
    var form by rememberSaveable { mutableStateOf(start.form) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Add", Modifier.weight(1f), style = T.title); Seg(listOf("Type", "Form"), if (form) 1 else 0, Modifier.width(168.dp)) { form = it == 1 }
        }
        Gap(14.dp)
        if (form) FormAdd(store, b, start, hide, onDone) else TypeAdd(store, b, start, hide, focusNow, onDone)
        Gap(16.dp)
    }
}

@Composable private fun ColumnScope.TypeAdd(store: Store, b: Book, start: Sheet.Add, hide: Boolean, focusNow: Boolean, onDone: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(start.text) }; val over = remember { mutableStateMapOf<Int, Over>() }; var pick by remember { mutableStateOf<Pair<Int, String>?>(null) }
    val day0 = start.day ?: b.today; val focus = remember { FocusRequester() }; val buzz = LocalHapticFeedback.current; val hour = remember { hourNow() }
    val real = remember(text) { Brain.realBalance(text) }
    val parsed = remember(text, b) { if (text.isBlank() || real != null) emptyList() else Brain.parseText(text, b.today, b.look) }
    val named = remember(text) { parsed.map { it.day != b.today || Regex("\\btoday\\b", RegexOption.IGNORE_CASE).containsMatchIn(it.line) } }
    val drafts = parsed.mapIndexed { i, d -> val o = over[i]; d.copy(mode = o?.mode ?: d.mode, cat = o?.cat ?: d.cat, err = d.err?.takeIf { o?.cat == null || !it.contains("category") }, day = o?.day ?: if (named.getOrElse(i) { false }) d.day else day0) }
    val bad = drafts.any { (it.err != null && it.cat != null) || it.err?.startsWith("No") == true || it.amt == 0.0 || it.name.isBlank() }; val items = if (bad) emptyList() else drafts.map { Store.item(it) }
    fun save(l: List<Item>, adjust: Boolean = true) { buzz.performHapticFeedback(HapticFeedbackType.LongPress); store.add(l, adjust); onDone() }

    LaunchedEffect(Unit) { if (focusNow) runCatching { focus.requestFocus() } }
    Field(text, { if (it.length < text.length / 2) over.clear(); text = it }, "", Modifier.focusRequester(focus), hint = if (start.day != null && start.day != b.today) "What did you spend on ${wd(start.day)} ${dm(start.day)}?" else "lunch 670 chaat", lines = 2, style = T.body.copy(fontSize = T.head.fontSize), tag = "line")
    Gap(10.dp)
    val freq = remember(b.all, b.today) { Brain.frequents(b.all, b.today, hour, 12) }
    if (freq.isNotEmpty()) ChipRow {
        freq.forEach { f -> val l = Brain.asLine(f); Chip(listOf(f.name, f.desc).filter { it.isNotEmpty() }.joinToString(" ") + " " + group(f.amt), dot = C.cat(f.cat)) { text = if (text.isBlank()) l else text.trimEnd() + "\n" + l } }
    }
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).animateContentSize()) {
        if (real != null) RealBalance(store, b, real, ::save, onDone)
        drafts.forEachIndexed { i, d ->
            Gap(10.dp)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.panel).border(1.dp, C.line, RoundedCornerShape(14.dp)).padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 10.dp)) { Text(d.name.ifBlank { "What was it?" }, style = T.strong, maxLines = 2, color = if (d.name.isBlank()) C.muted else C.ink); if (d.desc.isNotEmpty()) Small(d.desc, color = C.ink2) }
                    Text(if (d.amt == 0.0) "How much?" else (if (d.amt < 0) "+" else "") + group(d.amt), style = if (d.amt == 0.0) T.small else T.fig, color = if (d.amt == 0.0) C.muted else if (d.amt < 0) C.good else C.ink)
                }
                if (d.err != null && d.amt != 0.0) Small(d.err, color = C.warning)
                if (d.move != 0.0) Small("${fmt(d.move)} moves from ${d.mode} to Cash. ${fmt(d.amt)} is the fee.", color = C.ink2, modifier = Modifier.padding(top = 4.dp))
                val twin = remember(d, b.all) { b.all.asReversed().take(80).firstOrNull { it.day == d.day && it.name.trim().equals(d.name.trim(), true) && abs(it.amt - d.amt) < 0.5 } }
                if (twin != null && d.amt != 0.0) Small("The same ${twin.name}, ${group(twin.amt)}, is already logged for that day.", color = C.warning, modifier = Modifier.padding(top = 4.dp))
                Gap(10.dp)
                Chips {
                    Chip(d.mode, pick == i to "mode") { pick = if (pick == i to "mode") null else i to "mode" }
                    Chip(d.cat?.let { Cats.name(it.lowercase()) } ?: "Choose a category", pick == i to "cat", dot = d.cat?.let { C.cat(it.lowercase()) } ?: C.warning) { pick = if (pick == i to "cat") null else i to "cat" }
                    Chip(dayName(d.day, b.today), pick == i to "day") { pick = if (pick == i to "day") null else i to "day" }
                }
                val o = over[i] ?: Over()
                when (pick) {
                    i to "mode" -> { Gap(10.dp); Chips { Cats.modes.forEach { m -> Chip(m, m == d.mode) { over[i] = Over(m, o.cat, o.day); pick = null } } } }
                    i to "cat" -> { Gap(10.dp); CatChips(d.cat) { over[i] = Over(o.mode, it, o.day); pick = null } }
                    i to "day" -> { Gap(10.dp); DayPick(d.day, b.today) { over[i] = Over(o.mode, o.cat, it); pick = null } }
                    else -> {}
                }
            }
        }
        if (text.isBlank()) Small("Name, amount, then a note if you want one. Add \u201ccash\u201d or \u201cabl\u201d, \u201cyesterday\u201d, or #food to steer it. \u201ccash 500\u201d alone checks your real cash.", Modifier.padding(top = 12.dp))
    }
    Gap()
    BalanceStrip(b, items, hide); Gap()
    if (real == null) Primary(if (items.isEmpty()) "Add" else if (items.size == 1) "Add ${if (items[0].amt < 0) "+" else ""}${fmt(items[0].amt)}" else "Add ${items.size} entries, ${fmtS(items.sumOf { it.amt })}", Modifier.fillMaxWidth(), items.isNotEmpty() && items.all { it.cat.isNotEmpty() }) { save(items) }
}

/** "cash 500": the account really holds 500. The gap is logged, so the sheet keeps adding up. */
@Composable private fun RealBalance(store: Store, b: Book, r: Pair<String, Double>, save: (List<Item>, Boolean) -> Unit, onDone: () -> Unit) {
    val c = b.block?.acc?.get(r.first) ?: return; val gap = c.value - r.second
    Gap(10.dp)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.panel).border(1.dp, C.line, RoundedCornerShape(14.dp)).padding(14.dp)) {
        Text(if (abs(gap) < 1) "${r.first} matches: ${fmt(r.second)}." else "${r.first} is really ${fmt(r.second)}", style = T.strong)
        if (abs(gap) >= 1) {
            Small("Your entries say ${fmtS(c.value)}, so ${fmt(gap)} ${if (gap > 0) "was spent and not logged" else "came in and was not logged"}.", color = C.ink2, modifier = Modifier.padding(top = 4.dp)); Gap()
            Primary("Log ${fmt(gap)} as ${if (gap > 0) "untracked" else "money in"}", Modifier.fillMaxWidth()) { save(listOf(Item(if (gap > 0) "untracked" else "balance check", gap, "", sheetDate(b.today), r.first, if (gap > 0) "untracked" else "influx")), true) }
            Gap(8.dp); Ghost("Only change the balance", Modifier.fillMaxWidth()) { store.run { store.balances(b.block.head, mapOf(r.first to r.second)) }; onDone() }
        }
    }
}

fun dayName(d: Int, today: Int) = when (today - d) { 0 -> "Today"; 1 -> "Yesterday"; else -> "${wd(d)} ${dm(d)}" }
@Composable fun CatChips(sel: String?, onSel: (String) -> Unit) = Chips { Cats.all.forEach { c -> Chip(c.label, c.v.equals(sel, true), C.cat(c.v.lowercase())) { onSel(c.v) } } }
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun DayPick(sel: Int, today: Int, onSel: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ChipRow { (0..6).forEach { k -> Chip(dayName(today - k, today), sel == today - k) { onSel(today - k) } }; Chip(if (sel < today - 6 || sel > today) "${dm(sel)}, change" else "Other date", sel < today - 6 || sel > today) { open = true } }
    if (open) {
        val s = rememberDatePickerState(sel * 86_400_000L)
        DatePickerDialog({ open = false }, { LinkText("Choose") { s.selectedDateMillis?.let { onSel(Math.floorDiv(it, 86_400_000L).toInt()) }; open = false } }, dismissButton = { LinkText("Cancel", color = C.ink2) { open = false } }) { DatePicker(s, showModeToggle = false) }
    }
}

/** One entry field by field; used for adding and for editing. */
class FormState(i: Item?, day: Int, mode: String) {
    var name by mutableStateOf(i?.name ?: ""); var amt by mutableStateOf(i?.let { group(it.amt) } ?: ""); var desc by mutableStateOf(i?.desc ?: ""); var day by mutableIntStateOf(Logic.parseDate(i?.date) ?: day)
    var mode by mutableStateOf(i?.mode?.let { Logic.normMode(it) } ?: mode); var cat by mutableStateOf(i?.cat?.let { Cats.value(it) ?: it }); var inn by mutableStateOf((i?.amt ?: 0.0) < 0); var move = i?.move ?: 0.0; var catByHand = i != null
    fun item(): Item? { val a = money(amt) ?: return null; if (name.isBlank() || a <= 0 || cat.isNullOrEmpty()) return null; return Item(name.trim(), if (inn) -a else a, desc.trim(), sheetDate(day), mode, cat!!, if (cat.equals("transfer", true)) move else 0.0) }
}
@Composable fun FormFields(f: FormState, b: Book) {
    val first = remember(f.name, b) { if (f.name.isBlank() || b.names.any { it.equals(f.name.trim(), true) }) emptyList() else b.names.filter { it.contains(f.name.trim(), true) }.sortedByDescending { it.startsWith(f.name.trim(), true) }.take(6) }
    fun learn(n: String) { val last = b.all.lastOrNull { it.name.trim().equals(n.trim(), true) }; if (!f.catByHand) { f.cat = last?.let { Cats.value(it.cat) } ?: Cats.guess(n); f.inn = f.cat == "influx" }; if (last != null && last.mode in Cats.modes && f.amt.isEmpty()) f.mode = last.mode }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Field(f.name, { f.name = it; learn(it) }, "What", Modifier.weight(1.4f), "lunch"); Field(f.amt, { f.amt = it }, "Amount", Modifier.weight(1f), "0", number = true, style = T.num.copy(fontSize = T.body.fontSize))
    }
    if (first.isNotEmpty()) { Gap(8.dp); ChipRow { first.forEach { n -> Chip(n) { f.name = n; learn(n) } } } }
    Gap(); Field(f.desc, { f.desc = it }, "Note", hint = "optional", onDone = {})
    val ds = remember(f.name, b) { if (f.name.isBlank()) emptyList() else b.descs(f.name) }
    if (ds.isNotEmpty() && f.desc.isEmpty()) { Gap(8.dp); ChipRow { ds.forEach { d -> Chip(d) { f.desc = d } } } }
    Gap(); Small("Account", Modifier.padding(bottom = 6.dp), C.ink2); Seg(Cats.modes, Cats.modes.indexOf(f.mode), Modifier.fillMaxWidth()) { f.mode = Cats.modes[it] }
    Gap(); Small("Date", Modifier.padding(bottom = 6.dp), C.ink2); DayPick(f.day, b.today) { f.day = it }
    Gap(); Small("Category", Modifier.padding(bottom = 6.dp), C.ink2); CatChips(f.cat) { f.cat = it; f.catByHand = true; f.inn = it == "influx" }
    Gap(4.dp); Toggle("Money coming in", f.inn) { f.inn = it; if (it && f.cat == null) { f.cat = "influx"; f.catByHand = true } }
}
@Composable private fun ColumnScope.FormAdd(store: Store, b: Book, start: Sheet.Add, hide: Boolean, onDone: () -> Unit) {
    val f = remember { FormState(null, start.day ?: b.today, "Sadapay") }; val i = f.item(); val buzz = LocalHapticFeedback.current
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { FormFields(f, b) }
    Gap(8.dp); BalanceStrip(b, listOfNotNull(i), hide); Gap()
    Primary(if (i == null) "Add" else "Add ${if (i.amt < 0) "+" else ""}${fmt(i.amt)}", Modifier.fillMaxWidth(), i != null) { buzz.performHapticFeedback(HapticFeedbackType.LongPress); store.add(listOf(i!!)); onDone() }
}

@Composable fun EditPanel(store: Store, b: Book, t: Tx, onDone: () -> Unit) {
    val was = remember { Store.item(t, b.rows) }
    if (was == null) { Column(Modifier.padding(16.dp)) { Empty("That entry is not where it was. Refresh and try again.") }; return }
    val f = remember { FormState(was, b.today, "Sadapay") }; var adjust by remember { mutableStateOf(true) }; var sure by remember { mutableStateOf(false) }; val i = f.item(); val latest = Grid.monthOf(b.rows, t.row)?.latest == true
    val changed = i != null && i != was.copy(mode = Logic.normMode(was.mode), cat = Cats.value(was.cat) ?: was.cat, name = was.name.trim(), desc = was.desc.trim())
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Edit entry", style = T.title); Small("${t.cycle}, row ${t.row}") }; IconBtn(Ico.trash, "Delete this entry") { sure = true } }
        Gap()
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            FormFields(f, b)
            if (latest) Toggle("Change the account balance too", adjust) { adjust = it } else Small("This is an earlier month, so today\u2019s balances stay as they are.", Modifier.padding(vertical = 8.dp))
            val ch = if (latest && adjust) store.editPreview(b, t.row, was, if (sure) null else i ?: was) else emptyList()
            if (ch.isNotEmpty()) Small(ch.joinToString("\n") { "${it.acct}: ${fmtS(it.old)} \u2192 ${fmtS(it.next)}" }, color = C.tintInk)
        }
        Gap()
        if (sure) {
            Text("Delete ${was.name}, ${fmt(was.amt)}? Later entries in ${t.cycle} move up a row.", style = T.body); Gap()
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Ghost("Keep it", Modifier.weight(1f).height(50.dp)) { sure = false }; Primary("Delete", Modifier.weight(1f)) { store.run { store.delete(t.row, was, adjust) }; onDone() } }
        } else Primary("Save", Modifier.fillMaxWidth(), changed) { store.run { store.edit(t.row, was, i!!, adjust) }; onDone() }
        Gap(16.dp)
    }
}

@Composable fun BalancesPanel(store: Store, b: Book, onDone: () -> Unit) {
    val block = b.block; if (block == null) { Empty("No month in the sheet yet."); return }
    val keys = block.acc.keys.toList(); val v = remember { mutableStateMapOf<String, Double?>().apply { block.acc.forEach { (k, c) -> put(k, c.value) }; block.g["start"]?.let { put("start", it.value) } } }
    val off = b.balance?.offset; val moved = keys.sumOf { (v[it] ?: 0.0) - block.acc[it]!!.value }; val ds = (v["start"] ?: 0.0) - (block.g["start"]?.value ?: 0.0); val next = off?.let { it + moved - ds }
    var start by remember { mutableStateOf(false) }; val gaps = keys.filter { it in Grid.ACCOUNTS && Store.differs(v[it] ?: 0.0, block.acc[it]!!.value) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text("Check your accounts", style = T.title); Small("Type what each one really holds. ${block.name}, in the sheet."); Gap()
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            keys.forEach { k -> val gap = (v[k] ?: 0.0) - block.acc[k]!!.value
                MoneyField(v[k], k) { v[k] = it }; if (abs(gap) >= 1) Small("${fmt(gap)} ${if (gap < 0) "less" else "more"} than your entries say", color = C.tintInk, modifier = Modifier.padding(top = 4.dp)); Gap() }
            if (block.g["start"] != null) { if (start) { MoneyField(v["start"], "Month start") { v["start"] = it }; Small("What the month began with, all accounts and savings together."); Gap() } else LinkText("Change the month\u2019s start amount") { start = true } }
            if (next != null) { Rule(4.dp); Line("Accounts against entries", if (abs(next) < 1) "They match" else fmtS(next), sub = if (abs(next) < 1) null else if (next < 0) "The accounts hold less than the entries add up to." else "The accounts hold more than the entries add up to.") }
        }
        Gap()
        val ok = v.values.none { it == null }
        if (gaps.isNotEmpty() && ds == 0.0) { Primary("Log the difference as entries", Modifier.fillMaxWidth(), ok) {
            store.add(gaps.map { k -> val g = block.acc[k]!!.value - v[k]!!; Item(if (g > 0) "untracked" else "balance check", g, "", sheetDate(b.today), k, if (g > 0) "untracked" else "influx") }); val rest = keys.filter { it !in Grid.ACCOUNTS && Store.differs(v[it]!!, block.acc[it]!!.value) }
            if (rest.isNotEmpty()) store.run { store.balances(block.head, rest.associateWith { v[it]!! }) }; onDone() }; Gap(8.dp)
            Ghost("Only change the balances", Modifier.fillMaxWidth(), ok) { store.run { store.balances(block.head, v.mapValues { it.value!! }) }; onDone() }
        } else Primary("Save", Modifier.fillMaxWidth(), ok && (abs(moved) >= 1 || ds != 0.0)) { store.run { store.balances(block.head, v.mapValues { it.value!! }) }; onDone() }
        Gap(16.dp)
    }
}

@Composable fun EntriesPanel(nav: Nav, b: Book, s: Sheet.Entries) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(s.title, style = T.title); if (s.sub.isNotEmpty()) Small(s.sub); Gap(8.dp)
        androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f, fill = false)) { items(s.tx.size) { k -> TxLine(s.tx[k], s.tx[k].row in b.waiting) { nav.edit(b, s.tx[k]) } }; item { Gap(16.dp) } }
    }
}
