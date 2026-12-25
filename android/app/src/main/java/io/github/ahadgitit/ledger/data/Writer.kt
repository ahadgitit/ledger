package io.github.ahadgitit.ledger.data

import io.github.ahadgitit.ledger.core.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.math.abs
import kotlin.math.max

/** An entry on its way to the sheet, or as it is there. move is cash that went from the account into Cash, on top of amt. */
@Serializable data class Item(val name: String, val amt: Double, val desc: String, val date: String, val mode: String, val cat: String, val move: Double = 0.0) {
    val cells: List<Any?> get() = listOf(name, amt, desc, date, mode, cat)
}
/** Entries added together. row is where they were last sent to, noted before sending, so a lost answer never writes them twice. */
@Serializable data class Job(val id: String, val items: List<Item>, val at: Long, val adjust: Boolean = true, val row: Int? = null, val error: String? = null)

class Change(val acct: String, val row: Int, val old: Double, val next: Double)
class Done(val month: String, val row: Int, val changes: List<Change>, val note: String = "", val before: Boolean = false)

/** What the sheet looks like: month blocks, where the next entry goes and which cells hold the balances. */
object Grid {
    val ACCOUNTS = listOf("ABL", "Sadapay", "Cash")
    private val LABEL = mapOf("abl" to "ABL", "sadapay" to "Sadapay", "sada pay" to "Sadapay", "cash" to "Cash", "at home" to "At home")
    private val OTHER = mapOf("spent" to "spent", "month start:" to "start", "month start" to "start", "total" to "total", "total - savings" to "net", "total-savings" to "net", "remaining" to "remaining", "offset" to "offset")
    class Cell(val name: String, val row: Int, val value: Double)
    class Block(val name: String, val head: Int, val acc: Map<String, Cell>, val g: Map<String, Cell>)

    fun headings(rows: Rows): List<Int> = rows.indices.filter { Logic.isHeading(rows[it]) }
    fun blocks(rows: Rows): List<Block> {
        val hs = headings(rows)
        return hs.mapIndexed { k, h ->
            val end = if (k + 1 < hs.size) hs[k + 1] - 1 else rows.size - 1; val acc = LinkedHashMap<String, Cell>(); val g = HashMap<String, Cell>()
            for (i in h until end) {
                val l = Logic.cell(rows[i], 6).lowercase(); val v = Logic.num(Logic.cell(rows[i + 1], 6)) ?: 0.0
                LABEL[l]?.let { acc.putIfAbsent(it, Cell(it, i + 2, v)) }
                OTHER[l]?.let { g.putIfAbsent(it, Cell(it, i + 2, v)) }
            }
            Block(Logic.cell(rows[h], 0), h + 1, acc, g)
        }
    }
    class Place(val month: String, val row: Int, val block: Block)
    /** Right after the last entry of the latest month. */
    fun place(rows: Rows): Place {
        val h = headings(rows).lastOrNull() ?: throw SheetsError("layout", "No month heading found in column A of the Tracking tab.")
        var last = h + 1; for (i in h + 1 until rows.size) if (Logic.filled(rows[i])) last = i
        return Place(Logic.cell(rows[h], 0), last + 2, blocks(rows).last())
    }
    class Month(val name: String, val head: Int, val last: Int, val latest: Boolean)
    fun monthOf(rows: Rows, row: Int): Month? {
        val hs = headings(rows); val k = hs.indexOfLast { it < row - 1 }; if (k < 0) return null
        val next = hs.getOrNull(k + 1) ?: rows.size; var last = hs[k] + 1
        for (i in hs[k] + 1 until next) if (Logic.filled(rows[i])) last = i
        return Month(Logic.cell(rows[hs[k]], 0), hs[k] + 1, last + 1, k == hs.size - 1)
    }
    private val CASHOUT = Regex("^([\\d.]+)k cash ?out$", RegexOption.IGNORE_CASE)
    fun itemAt(rows: Rows, row: Int): Item? {
        val r = rows.getOrNull(row - 1) ?: return null; val amt = Logic.num(Logic.cell(r, 1)) ?: return null
        if (Logic.cell(r, 0).isEmpty()) return null
        val cat = Logic.cell(r, 5); val desc = Logic.cell(r, 2)
        return Item(Logic.cell(r, 0), amt, desc, Logic.cell(r, 3), Logic.cell(r, 4), cat, if (cat.equals("transfer", true)) CASHOUT.find(desc)?.groupValues?.get(1)?.toDoubleOrNull()?.times(1000) ?: 0.0 else 0.0)
    }
    /** What entries do to the balances: spending lowers its account, money in raises it. Pay myself is already inside them. */
    fun effect(items: List<Item>, sign: Int = 1): Map<String, Double> {
        val d = LinkedHashMap<String, Double>()
        for (e in items) {
            if (e.cat.equals("savings", true)) continue
            val a = Logic.normMode(e.mode)
            if (a in ACCOUNTS) d.merge(a, -sign * (e.amt + e.move), Double::plus)
            if (e.move != 0.0) d.merge("Cash", sign * e.move, Double::plus)
        }
        return d.filterValues { abs(it) > 0.001 }
    }
    fun changes(b: Block, d: Map<String, Double>): List<Change> = d.mapNotNull { (k, v) -> b.acc[k]?.let { Change(k, it.row, it.value, Math.round((it.value + v) * 100) / 100.0) } }

    /** The sheet as it will be once waiting entries are in, sums included, so every figure counts them straight away. */
    fun withJobs(rows: Rows, jobs: List<Job>): Rows {
        if (jobs.isEmpty() || headings(rows).isEmpty()) return rows
        var out = rows.map { it.toMutableList() }.toMutableList()
        fun set(row: Int, col: Int, v: String) { while (out.size < row) out.add(ArrayList()); val r = out[row - 1]; while (r.size <= col) r.add(""); r[col] = v }
        for (j in jobs) {
            if (landed(out, j)) continue
            val p = place(out)
            j.items.forEachIndexed { i, e -> e.cells.forEachIndexed { c, v -> set(p.row + i, c, if (v is Double) plain(v) else v.toString()) } }
            val sum = j.items.sumOf { it.amt }; val ch = if (j.adjust) changes(p.block, effect(j.items)) else emptyList(); val moved = ch.sumOf { it.next - it.old }
            ch.forEach { set(it.row, 6, plain(it.next)) }
            fun add(k: String, d: Double) = p.block.g[k]?.let { set(it.row, 6, plain(it.value + d)) }
            add("spent", sum); add("remaining", -sum); add("total", moved); add("net", moved); add("offset", moved + sum)
        }
        return out
    }
    private fun plain(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else v.toString()
    fun landed(rows: Rows, j: Job): Boolean = j.row != null && j.items.indices.all { i -> same(itemAt(rows, j.row + i), j.items[i], 0.51) }
    /** near allows for amounts the sheet shows rounded. */
    fun same(a: Item?, b: Item, near: Double = 0.001): Boolean = a != null && a.name.trim() == b.name.trim() && abs(a.amt - b.amt) < near && a.desc.trim() == b.desc.trim() && a.date.trim() == b.date.trim() && a.cat.equals(b.cat, true)
}

/** Everything that writes. Each change is one request, checked against a fresh read of the sheet first. */
class Writer(private val api: Sheets) {
    companion object { const val ALL = "Tracking!A1:G5000" }

    private suspend fun fresh(): Rows = api.get(listOf(ALL))[0]
    /** Adds rows at the bottom when a write would go past the last one, which the sheet refuses. */
    private suspend fun room(tab: Tab?, row: Int) {
        if (tab != null && row > tab.rows) api.change(buildJsonArray { addJsonObject { putJsonObject("appendDimension") { put("sheetId", tab.id); put("dimension", "ROWS"); put("length", row - tab.rows + 500) } } })
    }
    /** Balance cells that hold a formula are left alone. */
    private suspend fun writable(ch: List<Change>): List<Change> {
        if (ch.isEmpty()) return ch
        val f = api.get(ch.map { "Tracking!G${it.row}" }, true)
        return ch.filterIndexed { i, _ -> f[i].firstOrNull()?.firstOrNull()?.startsWith("=") != true }
    }
    private fun g(ch: List<Change>) = ch.map { Cells("Tracking!G${it.row}", listOf(listOf(it.next))) }
    private fun check(back: List<Rows>, i: Int, want: List<List<Any?>>, where: String) {
        val got = back.getOrNull(i)
        val ok = got != null && want.withIndex().all { (r, w) -> w.withIndex().all { (c, v) ->
            val x = got.getOrNull(r)?.getOrNull(c) ?: ""
            when (v) { is Double -> abs((x.toDoubleOrNull() ?: Double.NaN) - v) < 0.001; null -> x.isEmpty(); else -> x == v.toString() }
        } }
        if (!ok) throw SheetsError("verify", "$where was written but did not read back as expected. Check it in the sheet.")
    }

    /** Sends one outbox job. note is called with the row just before sending. */
    suspend fun send(job: Job, note: suspend (Job) -> Unit): Done = coroutineScope {
        val tab = async { api.tabs().firstOrNull { it.title == "Tracking" } }
        val rows = fresh()
        if (Grid.landed(rows, job)) return@coroutineScope Done(Grid.monthOf(rows, job.row!!)?.name ?: "", job.row, emptyList(), before = true)
        val p = Grid.place(rows); val last = p.row + job.items.size - 1
        val want = if (job.adjust) Grid.changes(p.block, Grid.effect(job.items)) else emptyList(); val ch = writable(want)
        room(tab.await(), last)
        note(job.copy(row = p.row, error = null))
        val cells = job.items.map { it.cells }
        val back = api.put(listOf(Cells("Tracking!A${p.row}:F$last", cells)) + g(ch))
        check(back, 0, cells, "Row ${p.row}")
        ch.forEachIndexed { i, c -> check(back, i + 1, listOf(listOf(c.next)), "${c.acct} in G${c.row}") }
        Done(p.month, p.row, ch, if (ch.size < want.size) (want - ch.toSet()).joinToString { it.acct } + " holds a formula, so it was left as it is." else "")
    }

    private fun mustBe(rows: Rows, row: Int, orig: Item) { if (!Grid.same(Grid.itemAt(rows, row), orig)) throw SheetsError("changed", "Row $row changed in the sheet since you opened it. Nothing was written.") }

    fun editChanges(rows: Rows, row: Int, before: Item, after: Item?): List<Change> {
        if (Grid.monthOf(rows, row)?.latest != true) return emptyList()
        val d = LinkedHashMap(Grid.effect(listOf(before), -1)); if (after != null) Grid.effect(listOf(after)).forEach { (k, v) -> d.merge(k, v, Double::plus) }
        return Grid.changes(Grid.blocks(rows).last(), d.filterValues { abs(it) > 0.001 })
    }
    suspend fun edit(row: Int, orig: Item, next: Item, adjust: Boolean): Done {
        val rows = fresh(); mustBe(rows, row, orig)
        val ch = if (adjust) writable(editChanges(rows, row, orig, next)) else emptyList()
        val back = api.put(listOf(Cells("Tracking!A$row:F$row", listOf(next.cells))) + g(ch)); check(back, 0, listOf(next.cells), "Row $row")
        return Done(Grid.monthOf(rows, row)?.name ?: "", row, ch)
    }
    /** Takes an entry out; the ones after it in the same month move up a row and nothing else in the sheet moves. */
    suspend fun delete(row: Int, orig: Item, adjust: Boolean): Done {
        val rows = fresh(); mustBe(rows, row, orig)
        val m = Grid.monthOf(rows, row) ?: throw SheetsError("layout", "Row $row is not under a month heading.")
        val cur = api.get(listOf("Tracking!A$row:F${m.last}"), true)[0]
        if (cur.any { r -> r.any { it.startsWith("=") } }) throw SheetsError("layout", "Some entries below row $row use formulas, so nothing was moved. Delete it in the sheet.")
        val ch = if (adjust) writable(editChanges(rows, row, orig, null)) else emptyList()
        val up = (row + 1..m.last).map { r -> val c = cur.getOrNull(r - row).orEmpty(); (0..5).map { i -> val v = c.getOrNull(i) ?: ""; if (i == 1) v.toDoubleOrNull() ?: v else v } } + listOf(List<Any?>(6) { "" })
        api.put(listOf(Cells("Tracking!A$row:F${m.last}", up)) + g(ch))
        return Done(m.name, row, ch)
    }
    /** Puts an entry back where it was, moving the later ones down again. */
    suspend fun insert(row: Int, item: Item, ch: List<Change>): Done {
        val rows = fresh(); val m = Grid.monthOf(rows, row) ?: throw SheetsError("layout", "Row $row is not under a month heading.")
        val at = minOf(row, max(m.last, m.head + 1) + 1); val cur = if (at <= m.last) api.get(listOf("Tracking!A$at:F${m.last}"), true)[0] else emptyList()
        val down = listOf(item.cells) + (at..m.last).map { r -> val c = cur.getOrNull(r - at).orEmpty(); (0..5).map { i -> val v = c.getOrNull(i) ?: ""; if (i == 1) v.toDoubleOrNull() ?: v else v } }
        if (Logic.filled(rows.getOrNull(m.last)) || Logic.isHeading(rows.getOrNull(m.last))) throw SheetsError("layout", "There is no empty row after ${m.name}, so it was not put back.")
        val back = if (ch.isEmpty()) ch else Grid.changes(Grid.blocks(rows).last(), ch.associate { it.acct to it.old - it.next })
        api.put(listOf(Cells("Tracking!A$at:F${m.last + 1}", down)) + g(writable(back)))
        return Done(m.name, at, back)
    }

    /** Sets balances, and the month start when given under the name "start". Rows are checked to be where they were. */
    suspend fun balances(head: Int, values: Map<String, Double>): List<Change> {
        val rows = fresh(); val b = Grid.blocks(rows).firstOrNull { it.head == head } ?: throw SheetsError("changed", "The month moved in the sheet. Refresh and try again.")
        val ch = values.mapNotNull { (k, v) -> (b.acc[k] ?: b.g[k])?.let { Change(k, it.row, it.value, v) } }.filter { abs(it.old - it.next) >= 0.001 }
        val ok = writable(ch); if (ok.size < ch.size) throw SheetsError("layout", (ch - ok.toSet()).joinToString { it.acct } + " holds a formula in the sheet. Change it there.")
        if (ch.isEmpty()) return ch
        val back = api.put(g(ch)); ch.forEachIndexed { i, c -> check(back, i, listOf(listOf(c.next)), "${c.acct} in G${c.row}") }
        return ch
    }
    /** One cell of an entry, for the tidy-up suggestions: only if it still holds what was suggested on. */
    suspend fun fix(fixes: List<Pair<Int, Brain.Fix>>) {
        val rows = fresh()
        fixes.forEach { (r, f) -> if (Logic.cell(rows.getOrNull(r - 1), f.col) != f.from) throw SheetsError("changed", "Row $r changed in the sheet. Refresh and try again.") }
        api.put(fixes.map { (r, f) -> Cells("Tracking!${'A' + f.col}$r", listOf(listOf(f.to))) })
    }

    class NewCycle(val month: String, val day: Int, val salary: Double, val savings: Double, val acc: Map<String, Double>, val mama: Double, val mamaMode: String, val close: Boolean) {
        val start get() = acc.values.sum()
        val year get() = ymd(day).let { d -> val m = MONTHS.indexOf(month); if (m == 0 && d.m == 11) d.y + 1 else if (m == 11 && d.m == 0) d.y - 1 else d.y }
    }
    class Last(val name: String, val head: Int, val lastEntry: Int, val end: Int, val savings: Double, val block: Grid.Block)
    fun lastMonth(rows: Rows): Last? {
        val h = Grid.headings(rows).lastOrNull() ?: return null; var a = h + 1; var g = h; var pm = 0.0
        for (i in h + 1 until rows.size) { if (Logic.filled(rows[i])) { a = i; if (Logic.cell(rows[i], 5).equals("savings", true)) pm += Logic.num(Logic.cell(rows[i], 1)) ?: 0.0 }; if (Logic.cell(rows[i], 6).isNotEmpty()) g = i }
        return Last(Logic.cell(rows[h], 0), h + 1, a + 1, max(a, g) + 1, pm, Grid.blocks(rows).last())
    }
    /** The next month's heading, balances and formulas, laid out like the ones before; the old month's Spent stops at its last row. */
    suspend fun newCycle(c: NewCycle, incomeRow: Int?): Done {
        val rows = fresh(); val lm = lastMonth(rows) ?: throw SheetsError("layout", "No month heading found in column A of the Tracking tab.")
        if (lm.name.equals(c.month, true)) throw SheetsError("layout", "${c.month} is already in the sheet.")
        val h = lm.end + 1
        for (i in h - 1 until h + 22) if (rows.getOrNull(i)?.any { it.isNotBlank() } == true) throw SheetsError("layout", "Row ${i + 1} is not empty, so the new month was not added.")
        val f = api.get(listOf("Tracking!G${lm.head + 2}:G${lm.head + 3}"), true)[0]; val sp = f.getOrNull(1)?.firstOrNull() ?: ""
        val close = c.close && Logic.cell(f.firstOrNull(), 0).equals("spent", true) && Regex("^=SUM\\(B\\d+:B\\d+\\)$", RegexOption.IGNORE_CASE).matches(sp)
        val tabs = api.tabs(); val t = tabs.firstOrNull { it.title == "Tracking" }; room(t, h + 40)
        // the new month looks like the last one; a failure here only costs the formatting
        if (t != null) runCatching { api.change(buildJsonArray { addJsonObject { putJsonObject("copyPaste") {
            fun JsonObjectBuilder.box(k: String, r: Int) = putJsonObject(k) { put("sheetId", t.id); put("startRowIndex", r - 1); put("endRowIndex", r + 22); put("startColumnIndex", 0); put("endColumnIndex", 7) }
            box("source", lm.head); box("destination", h); put("pasteType", "PASTE_FORMAT")
        } } }) }
        val acc = LinkedHashMap(c.acc); if (c.mama > 0) acc.merge(c.mamaMode, -c.mama, Double::plus); val date = sheetDate(c.day)
        fun g(r: Int, v: Any) = Cells("Tracking!G$r", listOf(listOf(v)))
        val data = arrayListOf(
            Cells("Tracking!A$h", listOf(listOf(c.month))), Cells("Tracking!A${h + 1}:G${h + 1}", listOf(listOf("Expense", "Amount", "Description", "Date", "Payment mode", "Category", "TOTAL_Dec"))),
            Cells("Tracking!A${h + 2}:F${h + 2}", listOf(listOf("Pay myself", c.savings, "savings", date, "ABL", "savings"))),
            g(h + 2, "Spent"), g(h + 4, "month start:"), g(h + 5, c.start), g(h + 6, "Remaining"), g(h + 9, "ABL"), g(h + 10, acc["ABL"] ?: 0.0), g(h + 11, "Sadapay"), g(h + 12, acc["Sadapay"] ?: 0.0),
            g(h + 13, "Cash"), g(h + 14, acc["Cash"] ?: 0.0), g(h + 15, "at Home"), g(h + 16, acc["At home"] ?: 0.0), g(h + 17, "Total"), g(h + 19, "Total - savings"), g(h + 21, "offset"),
        )
        if (c.mama > 0) data += Cells("Tracking!A${h + 3}:F${h + 3}", listOf(listOf("groceries", c.mama, "to mama", date, c.mamaMode, "Family/Home")))
        api.put(data)
        api.put(listOfNotNull(
            g(h + 3, "=SUM(B${h + 2}:B${h + 400})"), g(h + 7, "=G${h + 5}-G${h + 3}"), g(h + 18, "=SUM(G${h + 10},G${h + 12},G${h + 14},G${h + 16})"), g(h + 20, "=(G${h + 18}-B${h + 2})"), g(h + 22, "=G${h + 20}-G${h + 7}"),
            if (close) g(lm.head + 3, "=SUM(B${lm.head + 2}:B${lm.lastEntry})") else null,
        ), true)
        val back = api.get(listOf("Tracking!A$h:A${h + 2}"))[0]
        if (Logic.cell(back.getOrNull(0), 0) != c.month || Logic.cell(back.getOrNull(2), 0) != "Pay myself") throw SheetsError("verify", "The new month was written but did not read back as expected. Check row $h in the sheet.")
        val note = runCatching { income(c.year, MONTHS.indexOf(c.month) + 1, c.salary, incomeRow, tabs) }.fold({ "" }, { "The pay could not be saved in the Income tab." })
        return Done(c.month, h, emptyList(), note)
    }
    suspend fun income(y: Int, m: Int, received: Double, row: Int?, known: List<Tab>? = null) {
        val t = (known ?: api.tabs()).firstOrNull { it.title == "Income" }
        if (t == null) {
            api.change(buildJsonArray { addJsonObject { putJsonObject("addSheet") { putJsonObject("properties") { put("title", "Income") } } } })
            api.put(listOf(Cells("Income!A1:E1", listOf(listOf("Year", "Month", "Received", "Saved", "Note")))))
        }
        val r = row ?: (max(api.get(listOf("Income!A1:A400"))[0].size, 1) + 1)
        api.put(listOf(Cells("Income!A$r:C$r", listOf(listOf(y, m, received)))))
    }
}
