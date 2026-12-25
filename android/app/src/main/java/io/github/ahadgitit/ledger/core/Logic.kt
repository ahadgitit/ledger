package io.github.ahadgitit.ledger.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

typealias Rows = List<List<String>>

/** One entry. cat is lower case; money in is negative; row is its 1-based row in the sheet (0 while it waits to be sent). */
data class Tx(val name: String, val desc: String, val amt: Double, val day: Int?, val mode: String, val cat: String, val row: Int, val cycle: String) {
    val text get() = "$name $desc".lowercase()
    val isSpend get() = cat != "savings" && cat != "influx" && cat != "transfer"
}

data class Balance(val remaining: Double, val start: Double?, val spent: Double?, val acc: Map<String, Double>, val total: Double?, val net: Double?, val offset: Double?)

/** A payday cycle: one month block of the Tracking tab. */
data class Cycle(val name: String, val tx: List<Tx>, val bal: Balance?, val start: Int, val end: Int, val open: Boolean) {
    val label get() = name.take(3)
}

class Parsed(val cycles: List<RawCycle>, val all: List<Tx>)
class RawCycle(val name: String, val tx: List<Tx>, val bal: Balance?)

class IncomeRow(val received: Double?, val saved: Double?, val note: String, val row: Int)

object Cats {
    /** value written to the sheet, and how it is shown */
    class Cat(val v: String, val label: String = v)
    val all = listOf(
        Cat("Food"), Cat("InDrive"), Cat("Transport"), Cat("Bills & subscriptions", "Bills"), Cat("Laundry"), Cat("Toiletries"), Cat("Utilities"),
        Cat("Family/Home"), Cat("Shopping"), Cat("Fun"), Cat("Renovation"), Cat("loaned", "Loaned"), Cat("untracked", "Untracked"),
        Cat("savings", "Savings"), Cat("transfer", "Transfer"), Cat("influx", "Money in"),
    )
    val modes = listOf("Sadapay", "Cash", "ABL")
    private val shown = mapOf("loaned" to "Loans given", "influx" to "Money in", "savings" to "Savings", "transfer" to "Transfer", "untracked" to "Untracked")
    fun value(s: String?): String? = all.firstOrNull { it.v.equals(s?.trim(), true) }?.v
    fun name(lower: String): String = shown[lower] ?: value(lower) ?: lower.replaceFirstChar { it.uppercase() }.ifEmpty { "\u2013" }
    /** fixed colour slot of a category, 0 for the grey rest: a colour never changes its meaning */
    fun slot(lower: String): Int = when (lower) {
        "food" -> 1; "indrive" -> 2; "bills & subscriptions" -> 3; "family/home" -> 4; "shopping" -> 5; "fun" -> 6; "toiletries" -> 7; "loaned" -> 8; else -> 0
    }
    private val guesses = listOf(
        Regex("pay myself|saving") to "savings",
        Regex("transfer|cash ?out|exchange") to "transfer",
        Regex("in ?drive") to "InDrive",
        Regex("careem|uber|fare|transport|petrol|fuel|ride|rickshaw") to "Transport",
        Regex("loan|lent|advance") to "loaned",
        Regex("laund|dry ?clean") to "Laundry",
        Regex("internet|bill|subscri|claude|amazon|youtube|netflix|foodpanda sub") to "Bills & subscriptions",
        Regex("shampoo|soap|deod|groom|haircut|razor|blade|shav|lip ?balm|chapstick|labello|body ?wash|tooth|oral ?max|sock") to "Toiletries",
        Regex("lunch|dinner|breakfast|snack|naan|roti|bryani|biryani|chaat|pizza|burger|cake|ice ?cream|sweet|food|yog|milk|tea|coffee|shake|cereal|cerial") to "Food",
        Regex("repair|medicine|meds|therapy|gas refill|fees") to "Utilities",
        Regex("shirt|shoe|perfume|outfit|cloth|trouser|watch|specs|glasses") to "Shopping",
        Regex("cinema|movie|ticket|gift|treat|outing") to "Fun",
    )
    fun guess(s: String): String? = guesses.firstOrNull { it.first.containsMatchIn(s.lowercase()) }?.second
}

object Logic {
    const val PAYDAY_DOM = 20
    private val MONTH_RE = Regex("^(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*$", RegexOption.IGNORE_CASE)
    private val FLOAT = Regex("^\\d*\\.?\\d*")
    private val DATE = Regex("^\\s*(\\d{1,2})/(\\d{1,2})/(\\d{4})\\s*$")

    fun num(s: String?): Double? {
        val t = (s ?: "").trim()
        if (t.isEmpty()) return null
        val neg = (t.startsWith("(") && t.endsWith(")")) || t.startsWith("-") || t.startsWith("\u2212")
        val n = FLOAT.find(t.filter { it.isDigit() || it == '.' })?.value?.toDoubleOrNull() ?: return null
        return if (neg) -n else n
    }
    fun parseDate(s: String?): Int? {
        val m = DATE.find(s ?: "") ?: return null
        val (d, mo, y) = m.destructured.toList().map { it.toInt() }
        if (mo !in 1..12 || d !in 1..31) return null
        return dayNum(y, mo - 1, d)
    }
    fun cell(r: List<String>?, i: Int): String = r?.getOrNull(i)?.trim() ?: ""
    fun filled(r: List<String>?): Boolean = r != null && r.take(6).any { it.isNotBlank() }
    fun isHeading(r: List<String>?): Boolean = MONTH_RE.matches(cell(r, 0)) && (1..5).all { cell(r, it).isEmpty() }
    fun normMode(m: String?): String {
        val t = (m ?: "").trim()
        return when {
            Regex("^sada\\s*pay$", RegexOption.IGNORE_CASE).matches(t) -> "Sadapay"
            t.equals("abl", true) -> "ABL"
            t.equals("cash", true) -> "Cash"
            else -> t.ifEmpty { "Other" }
        }
    }

    private fun balanceOf(g: List<String>): Balance? {
        fun after(label: String): Double? {
            for (i in 0 until g.size - 1) if (g[i].lowercase().removeSuffix(":") == label) {
                if (g[i + 1].trim() == "-") return 0.0
                return num(g[i + 1])
            }
            return null
        }
        val r = after("remaining") ?: return null
        val acc = linkedMapOf<String, Double>()
        for ((k, l) in listOf("ABL" to "abl", "Sadapay" to "sadapay", "Cash" to "cash", "At home" to "at home")) {
            val v = after(l) ?: if (l == "sadapay") after("sada pay") else null
            if (v != null) acc[k] = v
        }
        return Balance(r, after("month start"), after("spent"), acc, after("total"), after("total - savings"), after("offset"))
    }

    fun parseTracking(rows: Rows): Parsed {
        class B(val name: String) { val tx = ArrayList<Tx>(); val g = ArrayList<String>() }
        val cyc = ArrayList<B>(); val all = ArrayList<Tx>(); var cur: B? = null
        rows.forEachIndexed { i, r ->
            val a = cell(r, 0)
            if (isHeading(r)) { cur = B(a).also { cyc.add(it) }; return@forEachIndexed }
            val g = cell(r, 6)
            if (g.isNotEmpty()) cur?.g?.add(g)
            if (a.isEmpty() || a.equals("expense", true)) return@forEachIndexed
            val amt = num(r.getOrNull(1)); val cat = cell(r, 5).lowercase()
            if (amt == null || cat.isEmpty()) return@forEachIndexed
            val t = Tx(a, r.getOrNull(2) ?: "", amt, parseDate(r.getOrNull(3)), normMode(r.getOrNull(4)), cat, i + 1, cur?.name ?: "")
            all.add(t); cur?.tx?.add(t)
        }
        return Parsed(cyc.map { RawCycle(it.name, it.tx, balanceOf(it.g)) }, all)
    }

    fun cycles(p: Parsed, today: Int): List<Cycle> {
        class P(val c: RawCycle, val start: Int, val maxDay: Int)
        val out = p.cycles.mapNotNull { c ->
            val days = c.tx.mapNotNull { it.day }
            if (days.isEmpty()) return@mapNotNull null
            P(c, c.tx.firstOrNull { it.cat == "savings" && it.day != null }?.day ?: days.min(), days.max())
        }.sortedBy { it.start }
        return out.mapIndexed { i, x ->
            val n = out.getOrNull(i + 1)
            Cycle(x.c.name, x.c.tx, x.c.bal, x.start, if (n != null) max(n.start - 1, x.start) else max(today, x.maxDay), n == null)
        }
    }

    class Agg(val by: Map<String, Double>, val spent: Double, val saved: Double, val back: Double, val mode: Map<String, Double>, val top: List<Tx>, val daily: List<Pair<Int, Double>>, val outside: Int) {
        val dayCount get() = daily.size
        val count get() = top.size
    }
    fun aggregate(c: Cycle): Agg {
        val by = linkedMapOf<String, Double>(); val mode = linkedMapOf<String, Double>(); val days = HashMap<Int, Double>(); val top = ArrayList<Tx>()
        var saved = 0.0; var back = 0.0; var outside = 0; var spent = 0.0
        for (t in c.tx) {
            when (t.cat) { "savings" -> { saved += t.amt; continue }; "influx" -> { back -= t.amt; continue }; "transfer" -> continue }
            by.merge(t.cat, t.amt, Double::plus); spent += t.amt; mode.merge(t.mode, t.amt, Double::plus); top.add(t)
            if (t.day == null || t.day < c.start || t.day > c.end) outside++ else days.merge(t.day, t.amt, Double::plus)
        }
        return Agg(by, spent, saved, back, mode, top, (c.start..c.end).map { it to (days[it] ?: 0.0) }, outside)
    }

    fun parseIncome(rows: Rows): Map<String, IncomeRow> {
        val out = sortedMapOf<String, IncomeRow>()
        rows.forEachIndexed { j, r ->
            val y = num(r.getOrNull(0)) ?: return@forEachIndexed; val m = num(r.getOrNull(1)) ?: return@forEachIndexed
            if (y > 2000 && m >= 1 && m <= 12) out["%04d-%02d".format(y.toInt(), m.toInt())] = IncomeRow(num(r.getOrNull(2)), num(r.getOrNull(3)), r.getOrNull(4) ?: "", j + 1)
        }
        return out
    }

    // ------------------------------------------------------------ bills
    class Sub(val key: String, val label: String, val re: Regex, val notCat: String? = null)
    val SUBS = listOf(
        Sub("claude", "Claude", Regex("claude")), Sub("internet", "Internet bill", Regex("internet")), Sub("amazon", "Amazon", Regex("amazon")),
        Sub("foodpanda", "foodpanda", Regex("foodpanda"), "food"), Sub("youtube", "YouTube", Regex("youtube")), Sub("netflix", "Netflix", Regex("netflix")),
    )
    fun subKey(t: Tx): String? {
        if (t.cat == "savings" || t.cat == "influx" || t.cat == "transfer" || t.cat == "loaned") return null
        val s = t.text
        return SUBS.firstOrNull { it.re.containsMatchIn(s) && !(it.notCat != null && t.cat == it.notCat) }?.key
    }
    /** status: paid, due or missed; when is the day paid, or the day expected */
    class Bill(val key: String, val label: String, val status: String, val amount: Double, val day: Int?)
    fun bills(cyc: List<Cycle>, idx: Int): List<Bill> {
        class Last(val day: Int?, val amt: Double)
        class Per(val paid: Double, val n: Int, val last: Last?)
        val p = cyc[idx]
        return SUBS.mapNotNull { s ->
            val per = cyc.map { q ->
                var paid = 0.0; var n = 0; var last: Last? = null
                for (t in q.tx) {
                    if (t.amt <= 0 || subKey(t) != s.key) continue
                    paid += t.amt; n++
                    // the bill itself, not a small top-up logged after it
                    val l = last
                    if (l == null || t.amt > l.amt || (t.amt == l.amt && t.day != null)) last = Last(t.day, t.amt)
                }
                Per(paid, n, last)
            }
            val seen = per.count { it.n > 0 }
            if (seen == 0) return@mapNotNull null
            val c = per[idx]
            if (c.n > 0) return@mapNotNull Bill(s.key, s.label, "paid", c.paid, c.last?.day)
            if (seen < 2) return@mapNotNull null
            // the last real bill: a cycle that only holds a small extra says nothing about the next one
            val past = per.take(idx).filter { it.n > 0 }.map { it.last!!.amt }.sorted()
            val usual = if (past.isEmpty()) 0.0 else past[past.size / 2]
            val ex = (idx - 1 downTo 0).firstOrNull { per[it].n > 0 && per[it].last!!.amt >= usual / 2 }?.let { per[it].last } ?: return@mapNotNull null
            val due = ex.day?.let { d -> val dom = ymd(d).d; (p.start..p.start + 34).firstOrNull { ymd(it).d == dom } }
            Bill(s.key, s.label, if (p.open) "due" else "missed", ex.amt, due)
        }
    }

    fun paydayAfter(c: Cycle, today: Int): Int {
        val d = ymd(c.start); var m = d.m + 1
        var pay = dayNum(d.y, m, PAYDAY_DOM)
        while (pay <= today) { m++; pay = dayNum(d.y, m, PAYDAY_DOM) }
        return pay
    }

    // ------------------------------------------------------------ rides
    private val RIDE_RE = Regex("in\\s*-?\\s*drive", RegexOption.IGNORE_CASE)
    class Ride(val day: Int?, val amt: Double, val from: String, val to: String, val note: String, val tags: List<String>, val office: Boolean) {
        val route get() = when { from.isNotEmpty() && to.isNotEmpty() -> "$from \u2192 $to"; to.isNotEmpty() -> "\u2192 $to"; from.isNotEmpty() -> "$from \u2192"; note.isNotEmpty() -> note; office -> "Office trip"; else -> "\u2013" }
    }
    private fun place(s0: String): String {
        var s = s0.replace(Regex("\\s+"), " ").trim()
        if (Regex("^(house|my house|home)$").matches(s)) s = "home"
        return s.replaceFirstChar { it.uppercase() }
    }
    fun rideOf(t: Tx): Ride? {
        if (t.amt <= 0 || t.cat == "influx" || t.cat == "transfer" || t.cat == "savings" || t.cat == "loaned") return null
        if (!RIDE_RE.containsMatchIn(t.name) && !RIDE_RE.containsMatchIn(t.desc)) return null
        var d = t.desc.lowercase(); val tags = ArrayList<String>()
        if (Regex("\\babsent\\b").containsMatchIn(d)) tags += "Touheed absent"
        if (Regex("\\bweekend\\b").containsMatchIn(d)) tags += "Weekend"
        d = d.replace(Regex("\\b(absent|weekend|touheed|in\\s*-?\\s*drive)\\b"), " ").replace(Regex("\\s+"), " ").trim()
        var from = ""; var to = ""
        val a = Regex("^to (.+?) from (.+)$").find(d); val b = Regex("^(?:from )?(.+?) to (.+)$").find(d); val c = Regex("^to (.+)$").find(d); val e = Regex("^from (.+)$").find(d)
        when { a != null -> { to = a.groupValues[1]; from = a.groupValues[2] }; b != null -> { from = b.groupValues[1]; to = b.groupValues[2] }; c != null -> to = c.groupValues[1]; e != null -> from = e.groupValues[1] }
        from = place(from); to = place(to)
        val note = if (from.isEmpty() && to.isEmpty()) place(d).ifEmpty { if (RIDE_RE.containsMatchIn(t.name)) "" else place(t.name) } else ""
        return Ride(t.day, t.amt, from, to, note, tags, Regex("\\boffice\\b").containsMatchIn(d) || "Touheed absent" in tags)
    }
    fun rides(tx: List<Tx>): List<Ride> = tx.mapNotNull { rideOf(it) }.sortedBy { it.day ?: Int.MAX_VALUE }

    /** Rides Touheed should have given: weekday rides between home and office, and any noted "absent", by the 15th to the 14th. */
    class Skips(val start: Int, val end: Int, val rides: List<Ride>, val current: Boolean) { val label get() = MON[ymd(start).m]; val count get() = rides.size }
    fun skips(all: List<Tx>, today: Int): List<Skips> {
        val list = ArrayList<Ride>(); var first: Int? = null
        for (t in all) {
            val r = rideOf(t) ?: continue; val day = r.day ?: continue
            if (first == null || day < first) first = day
            val w = ymd(day).w
            if ("Weekend" in r.tags) continue
            val ends = listOf(r.from, r.to).map { it.lowercase() }
            val office = ends.any { Regex("^office\\b").containsMatchIn(it) }
            val homeOk = ends.all { it.isEmpty() || Regex("^(office|home|house|my house)\\b").containsMatchIn(it) }
            if ("Touheed absent" in r.tags || (w != 0 && w != 6 && office && homeOk)) list += r
        }
        val f = first ?: return emptyList()
        fun startOf(day: Int) = ymd(day).let { if (it.d < 15) dayNum(it.y, it.m - 1 + 0, 15) else dayNum(it.y, it.m, 15) }
        val end = startOf(today); var s = startOf(max(f, end - 400)); val out = ArrayList<Skips>()
        while (s <= end) {
            val y = ymd(s); val next = dayNum(y.y, y.m + 1, 15)
            out += Skips(s, next - 1, list.filter { it.day!! in s until next }.sortedBy { it.day }, today in s until next)
            s = next
        }
        return out
    }
}
