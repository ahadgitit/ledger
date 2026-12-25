package io.github.ahadgitit.ledger.core

import kotlinx.serialization.Serializable
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

@Serializable data class Named(val label: String = "", val amt: Double = 0.0)
@Serializable data class BillEdit(val amt: Double? = null, val on: Boolean? = null)
@Serializable data class Advance(val amt: Double = 0.0, val logged: Boolean = false)
@Serializable data class Planned(val ym: String, val label: String = "", val amt: Double = 0.0)
/** What you set yourself on the Plan tab. Everything has a default worked out from the sheet. */
@Serializable data class PlanSettings(
    val shopMode: Boolean = false, val onlyFood: Boolean = false, val shopCap: Double? = null, val foodCap: Double? = null,
    val bills: Map<String, Map<String, BillEdit>> = emptyMap(), val extraBills: Map<String, List<Named>> = emptyMap(),
    val ess: Map<String, Double> = emptyMap(), val essExtra: List<Named> = emptyList(),
    val adv: Map<String, Map<String, Advance>> = emptyMap(), val fees: Map<String, Double> = emptyMap(),
    val base: Double? = null, val next: Pair<String, Double>? = null, val level: Int = 0, val hz: Int = 6,
    val lumps: Boolean = true, val lumpLimit: Double? = null, val shopLimit: Double? = null, val groomAlt: Boolean = true, val essF: Map<String, Double> = emptyMap(),
    val planned: List<Planned> = emptyList(), val inflows: List<Planned> = emptyList(), val lab: Map<String, Int> = emptyMap(), val salFrom: Int = 0, val goal: Double? = null,
)

/** Can this month's Pay myself stay untouched until payday, and where are savings heading. */
object Forecast {
    class Person(val key: String, val label: String, val what: String, val fee: Double)
    val PEOPLE = listOf(Person("touheed", "Touheed", "transport fee", 27000.0), Person("mama", "Mama", "groceries", 35000.0))
    fun fee(s: PlanSettings, key: String) = s.fees[key] ?: PEOPLE.first { it.key == key }.fee
    private const val RIDE_HALF = 60.0
    private const val RIDE_SIMS = 4000
    const val MDAYS = 30.4
    private const val OSIMS = 3000
    const val BASE_PAY = 130000.0
    private class EssKind(val k: String, val label: String, val cat: String, val re: Regex)
    private val ESS = listOf(
        EssKind("laundry", "Laundry", "laundry", Regex("laund|laubdry|dry ?clean")),
        EssKind("groom", "Grooming and toiletries", "toiletries", Regex("razor|blade|gill?ett?e|gellete|shav|groom|deod|shampoo|haircut|body ?wash|tooth|oral ?max")),
    )
    private val BILL_RE = Regex("claude|internet|amazon|youtube|netflix|subscri")
    private val NOT_DAILY = setOf("savings", "transfer", "influx", "loaned", "family/home", "renovation")
    private val PEOPLE_RE = Regex("tou?heed|tohid|\\bmama\\b|advance pay|\\btransport\\b")
    private val RIDE_RE = Regex("in\\s*-?\\s*drive")

    class Hist(val name: String, val len: Int) {
        var food = 0.0; var shop = 0.0; var untracked = 0.0; var ride = 0.0; val ess = hashMapOf("laundry" to 0.0, "groom" to 0.0); val lumps = ArrayList<Double>()
        val vari get() = food + shop + ride + ess.values.sum()
    }
    private fun history(cyc: List<Cycle>): List<Hist> = (max(0, cyc.size - 7) until cyc.size - 1).mapNotNull { i ->
        val c = cyc[i]; val len = cyc[i + 1].start - c.start
        if (len < 14) return@mapNotNull null
        Hist(c.name, len).also { h ->
            h.ride = Logic.rides(c.tx).sumOf { it.amt }
            for (t in c.tx) {
                if (t.amt <= 0) continue
                val s = t.text
                if (t.cat == "food") { h.food += t.amt; continue }
                if (t.cat == "shopping") { h.shop += t.amt; continue }
                if (t.cat == "untracked") { h.untracked += t.amt; continue }
                // not everyday spending: savings, money moved, Touheed, Mama, renovation, bills, rides
                if (t.cat in NOT_DAILY || PEOPLE_RE.containsMatchIn(s) || BILL_RE.containsMatchIn(s) || t.cat == "bills & subscriptions") continue
                if (RIDE_RE.containsMatchIn(s) || t.cat == "indrive" || t.cat == "transport") continue
                val e = ESS.firstOrNull { it.cat == t.cat } ?: ESS.firstOrNull { it.re.containsMatchIn(s) }
                if (e != null) h.ess[e.k] = h.ess[e.k]!! + t.amt else if (t.amt >= 10000) h.lumps += t.amt
            }
        }
    }
    private fun perDay(h: List<Hist>, f: (Hist) -> Double) = mean(h.map { f(it) / it.len })

    /** mulberry32, the same stream as the web app for the same seed */
    private class Rng(seed: Int) {
        private var a = seed
        fun next(): Double {
            a += 0x6D2B79F5
            var t = (a xor (a ushr 15)) * (a or 1)
            t = t xor (t + (t xor (t ushr 7)) * (t or 61))
            return (t xor (t ushr 14)).toUInt().toDouble() / 4294967296.0
        }
    }
    class RidePred(val amt: Double, val rate: Double, val perDay: Double, val days: Int)
    /** InDrive for the next n days, from your ride record: how often you ride lately and what a ride day costs. */
    private fun ridePredict(all: List<Tx>, from: Int, start: Int, n: Int, seed: Int): RidePred {
        val by = HashMap<Int, Double>(); all.forEach { t -> Logic.rideOf(t)?.let { r -> r.day?.let { by.merge(it, r.amt, Double::plus) } } }
        var nn = 0.0; var k = 0.0; var a = 0.0; val amts = ArrayList<Double>(); val cum = ArrayList<Double>()
        for (d in from until start) { val w = 0.5.pow((start - d) / RIDE_HALF); nn += w; by[d]?.let { if (it != 0.0) { k += w; a += w * it; amts += it; cum += k } } }
        val rate = if (nn > 0) k / nn else 0.0; val per = if (k > 0) a / k else 0.0; val mu = rate * n
        if (amts.isEmpty() || n <= 0) return RidePred(0.0, rate, per, n)
        val r = Rng(seed); val out = DoubleArray(RIDE_SIMS)
        for (s in 0 until RIDE_SIMS) {
            var g = 0.0; repeat(2) { g -= ln(1 - r.next()) }
            val l = exp(-(mu * g / 2)); var c = 0; var p = r.next(); var tot = 0.0
            while (p > l) { c++; p *= r.next() }
            repeat(c) { val u = r.next() * k; var lo = 0; var hi = cum.size - 1; while (lo < hi) { val m = (lo + hi) shr 1; if (cum[m] < u) lo = m + 1 else hi = m }; tot += amts[lo] }
            out[s] = tot
        }
        out.sort()
        return RidePred(out[RIDE_SIMS shr 1], rate, per, n)
    }

    class PBill(val key: String, val label: String, val paid: Boolean, val day: Int?, val amt: Double, val on: Boolean, val extra: Boolean = false)
    class PEss(val key: String, val label: String, val def: Double, val amt: Double, val spent: Double, val months: Int, val extra: Boolean = false)
    class Saved(val day: Int, val name: String, val saved: Double)
    class Model(
        val cur: Cycle, val prev: Cycle?, val days: Int, val pay: Int, val remaining: Double, val saved: Double, val bills: List<PBill>, val ess: List<PEss>, val hist: List<Hist>,
        val ride: RidePred, val rideMonth: Double, val rideTotal: Double, val usualFood: Double, val usualShop: Double, val foodByDay: Map<Int, Double>, val today: Int, val past: List<Saved>,
    ) { val id get() = cur.start.toString(); val lastDay get() = pay - 1; val foodToday get() = foodByDay[today] ?: 0.0 }
    /** Why there is no forecast; payday = the last cycle is over and a new one should be started. */
    class NoModel(val msg: String, val payday: Boolean = false)

    private fun spentOn(tx: List<Tx>, e: EssKind) = tx.filter { it.amt > 0 && it.cat !in setOf("savings", "transfer", "influx", "loaned") && (it.cat == e.cat || e.re.containsMatchIn(it.text)) }.sumOf { it.amt }
    private fun pm(c: Cycle) = c.tx.filter { it.cat == "savings" }.sumOf { it.amt }

    fun model(all: List<Tx>, cyc: List<Cycle>, today: Int, s: PlanSettings): Any {
        if (cyc.isEmpty()) return NoModel("No payday cycles in the Tracking tab yet.")
        val i = cyc.size - 1; val cur = cyc[i]; val bal = cur.bal ?: return NoModel("This needs the Remaining row in column G of ${cur.name}.")
        val pay = Logic.paydayAfter(cur, today); val days = max(1, pay - max(today, cur.start))
        if (pay - cur.start > 45) return NoModel("Payday has passed. Start the new month to see its forecast.", true)
        val h = history(cyc)
        if (h.isEmpty()) return NoModel("Not enough history yet: the forecast needs at least one full month of entries.")
        val id = cur.start.toString(); val bs = s.bills[id].orEmpty()
        val bills = Logic.bills(cyc, i).map { r -> val o = bs[r.key]; PBill(r.key, r.label, r.status == "paid", r.day, o?.amt ?: jround(r.amount).toDouble(), o?.on ?: (r.status != "paid")) } +
            s.extraBills[id].orEmpty().mapIndexed { j, x -> PBill("x$j", x.label, false, null, x.amt, true, true) }
        val ess = ESS.map { e -> val d = r100(perDay(h) { it.ess[e.k]!! } * days); PEss(e.k, e.label, d, s.ess[e.k] ?: d, spentOn(cur.tx, e), h.count { it.ess[e.k]!! > 0 }) } +
            s.essExtra.mapIndexed { j, x -> PEss("x$j", x.label, 0.0, x.amt, 0.0, 0, true) }
        val fd = HashMap<Int, Double>(); all.forEach { if (it.day != null && it.cat == "food" && it.amt > 0) fd.merge(it.day, it.amt, Double::plus) }
        val from = cyc[max(0, i - 6)].start; val rc = Logic.rides(cur.tx); val rs = max(today, cur.start) + if (rc.any { it.day == today }) 1 else 0
        val ride = ridePredict(all, from, rs, pay - rs, cur.start)
        val rideMonth = ridePredict(all, from, rs, jround(MDAYS).toInt(), cur.start + 1).amt
        return Model(cur, cyc.getOrNull(i - 1), days, pay, bal.remaining, pm(cur), bills, ess, h, ride, rideMonth, rc.sumOf { it.amt }, perDay(h) { it.food }, perDay(h) { it.shop }, fd, today,
            cyc.map { Saved(it.start, it.name, pm(it)) }.filter { it.saved > 0 })
    }

    class Budget(val dayLimit: Double?, val money: Double, val adv: Double, val bills: Double, val ess: Double, val ride: Double, val base: Double, val cap: Double?, val left: Double?, val kept: Double, val rec: Double, val short: Double)
    fun compute(m: Model, s: PlanSettings, only0: Boolean): Budget {
        val food = !s.shopMode; val only = only0 && food
        val bills = m.bills.sumOf { if (it.on) it.amt else 0.0 }; val ess = if (only) 0.0 else m.ess.sumOf { it.amt }; val ride = if (only) 0.0 else r100(m.ride.amt)
        val adv = s.adv[m.id].orEmpty(); val total = adv.values.sumOf { it.amt }
        // an advance already logged in the sheet lowered Remaining, but it is paid out of Pay myself
        val money = m.remaining + adv.values.sumOf { if (it.logged) it.amt else 0.0 }; val base = money - bills - ess - ride
        val cap = if (only) 0.0 else if (food) s.shopCap else s.foodCap; val ft = m.foodToday
        // a food cap covers the days left, today included, and today's logged food is already out of Remaining
        val left = cap?.let { base - if (food) it else max(0.0, it - ft) }
        val dayLimit = if (food) left?.let { (it + ft) / m.days } else cap?.let { it / m.days }
        val need = if (food) max(0.0, m.usualFood * m.days - ft) else 0.0
        val short = if (left == null) 0.0 else maxOf(0.0, need - left, -left)
        return Budget(dayLimit, money, total, bills, ess, ride, base, cap, left, m.saved, if (short > 0) floor((m.saved - short) / 100) * 100 else m.saved, short)
    }

    class Due(val key: String, val label: String, val amt: Double, val day: Int?, val extra: Boolean)
    /** The day's allowance on the Today tab. out is the last day the money covers at your usual pace. */
    class Today(val m: Model, val free: Double, val spentToday: Double, val late: Double?, val range: Brain.PayRange?, val due: List<Due>, val out: Int?) {
        fun per(pay: Int) = (free + spentToday) / max(1, pay - m.today)
        val day get() = per(m.pay)
        val left get() = day - spentToday
    }
    fun today(m: Model, cyc: List<Cycle>, s: PlanSettings): Today {
        val free = compute(m, s.copy(shopMode = false), true).base
        val spent = m.cur.tx.filter { it.day == m.today && Brain.everyday(it) }.sumOf { it.amt }
        val late = Brain.lateDaily(cyc, m.today - m.cur.start, 4)
        val due = m.bills.filter { it.on && it.amt > 0 }.map { Due(it.key, it.label.ifEmpty { "Bill" }, it.amt, if (it.extra) null else it.day, it.extra) }.sortedBy { it.day ?: Int.MAX_VALUE }
        return Today(m, free, spent, late, Brain.paydayRange(cyc), due, if (late != null && late > 0) m.today + max(0, floor((free + spent) / late).toInt()) else null)
    }

    // ------------------------------------------------------------ savings outlook
    val LEVELS = listOf(-1 to "Lower", 0 to "Same", 1 to "Higher")
    class Month(val day: Int) { val ym = ym(day); val name = MON[ymd(day).m]; val year = ymd(day).y }
    fun months(m: Model, n: Int): List<Month> = ymd(m.pay).let { d -> (0 until n).map { Month(dayNum(d.y, d.m + it, Logic.PAYDAY_DOM)) } }
    fun essDef(m: Model): Map<String, Double> {
        val b = m.hist.filter { it.ess["groom"]!! > 0 }
        return mapOf("laundry" to r100(perDay(m.hist) { it.ess["laundry"]!! } * MDAYS), "groom" to r100(if (b.isEmpty()) 0.0 else mean(b.map { it.ess["groom"]!! / it.len * MDAYS })))
    }
    private const val SHOP_OVER = 0.1
    /** Most months land somewhere between 40% and all of the limit, and about one in ten goes a little over. */
    private fun drawShop(limit: Double, r: Rng): Double = if (limit <= 0) 0.0 else if (r.next() < SHOP_OVER) limit * (1 + 0.2 * r.next()) else limit * (0.4 + 0.6 * r.next().pow(0.6))
    private fun shopMean(limit: Double) = if (limit > 0) limit * ((1 - SHOP_OVER) * (0.4 + 0.6 / 1.6) + SHOP_OVER * 1.1) else 0.0
    private fun poisson(lam: Double, r: Rng): Int { if (lam <= 0) return 0; val l = exp(-lam); var k = 0; var p = 1.0; do { k++; p *= r.next() } while (p > l && k < 40); return k - 1 }
    private fun q(s: DoubleArray, p: Double): Double { val i = (s.size - 1) * p; val lo = floor(i).toInt(); return s[lo] + (s[ceil(i).toInt()] - s[lo]) * (i - lo) }

    class Row(val m: Month, val salary: Double, val mama: Double, val touheed: Double, val bills: Double, val spend: Double, val groom: Double, val shop: Double, val planned: Double, val inflow: Double) {
        val save get() = salary + inflow - mama - touheed - bills - spend - shop - planned
        var surprise = 0.0; var likely = 0.0; var p10 = 0.0; var p90 = 0.0; var bal = 0.0
    }
    class Outlook(
        val rows: List<Row>, val start: Double, val kept: Double, val food: Double, val shopLimit: Double, val ess: Double, val ride: Double, val bills: Double, val mama: Double, val touheed: Double,
        val base: Double, val expSurprise: Double, val gMonth: Double, val groomAlt: Boolean, val surpriseChance: Double,
    ) {
        val gain get() = (rows.last().bal - start + rows.sumOf { it.planned - it.inflow } - (rows[0].salary - base)) / rows.size
    }
    fun outlook(m: Model, s: PlanSettings): Outlook {
        val c = compute(m, s, false); val f = 1 + s.level * 0.1; val h = if (s.hz == 12) 12 else 6; val k = MDAYS / m.days; val def = essDef(m)
        val laundry = s.essF["laundry"] ?: def["laundry"]!!; val groomE = s.essF["groom"] ?: def["groom"]!!
        val pFood = if (s.shopMode && s.foodCap != null) s.foodCap * k else m.usualFood * MDAYS
        val pShop = if (!s.shopMode && s.shopCap != null) s.shopCap * k else m.usualShop * MDAYS
        val pEss = laundry + groomE; val bills = m.bills.sumOf { it.amt }; val mamaFee = fee(s, "mama"); val touFee = fee(s, "touheed"); val base = s.base ?: BASE_PAY
        val limit = s.shopLimit ?: (ceil(pShop / 1000) * 1000); val other = (pFood + pEss + m.rideMonth) * f; val mon = months(m, h)
        val plan = s.planned.groupBy { it.ym }.mapValues { e -> e.value.sumOf { it.amt } }; val inflow = s.inflows.groupBy { it.ym }.mapValues { e -> e.value.sumOf { it.amt } }
        val adv = s.adv[m.id].orEmpty(); val advT = adv["touheed"]?.amt ?: 0.0; val advM = adv["mama"]?.amt ?: 0.0
        // how each past month's everyday spending ran against the average, shopping left out since it is drawn on its own
        val per = m.hist.map { (it.vari - it.shop) / it.len }; val avg = mean(per).let { if (it == 0.0) 1.0 else it }; val ratios = per.map { it / avg }
        val lumps = m.hist.flatMap { it.lumps }; val lam = if (s.lumps) lumps.size.toDouble() / m.hist.size else 0.0; val pS = 1 - exp(-lam); val lim = if (s.lumps && (s.lumpLimit ?: 0.0) > 0) s.lumpLimit else null
        fun surprise(r: Rng): Double {
            if (lim != null) return if (r.next() < pS) lim * (0.3 + 0.7 * r.next()) else 0.0
            var l = 0.0; repeat(poisson(lam, r)) { l += lumps[floor(r.next() * lumps.size).toInt()] }; return l
        }
        // toiletries every other month, counted from the last cycle you bought them
        val gMonth = groomE * f; var since = 1; val g = ESS[1]
        if ((m.ess.firstOrNull { it.key == "groom" }?.amt ?: 0.0) > 0 || m.cur.tx.any { it.amt > 0 && (it.cat == "toiletries" || g.re.containsMatchIn(it.text)) }) since = 0
        else m.hist.indexOfLast { it.ess["groom"]!! > 0 }.let { if (it >= 0) since = m.hist.size - it }
        val id = m.cur.start; val rt = Rng(id * 17 + 7)
        val rows = mon.mapIndexed { i, mo ->
            val sal = if (i == 0 && s.next != null && s.next.first == m.id) s.next.second else base
            val shop = r100(drawShop(limit, rt)); val groom = if (!s.groomAlt || (since + i + 1) % 2 == 0) gMonth else 0.0
            Row(mo, sal, max(0.0, mamaFee - if (i == 0) advM else 0.0), max(0.0, touFee - if (i == 0) advT else 0.0), bills, other - gMonth + groom, groom, shop, plan[mo.ym] ?: 0.0, inflow[mo.ym] ?: 0.0)
        }
        val r = Rng(id * 31 + h); val paths = Array(h) { DoubleArray(OSIMS) }
        for (n in 0 until OSIMS) {
            var bal = c.rec
            for (i in 0 until h) {
                val w = rows[i]; val v = w.spend * ratios[floor(r.next() * ratios.size).toInt()]; val l = surprise(r)
                bal += w.salary + w.inflow - w.mama - w.touheed - w.bills - v - drawShop(limit, r) - l - w.planned
                paths[i][n] = bal
            }
        }
        val exp = if (!s.lumps) 0.0 else if (lim != null) pS * lim * 0.65 else lam * mean(lumps)
        val bound = if (s.lumps) lim ?: mean(lumps) else 0.0; val ex = if (bound > 0) min(0.95, exp / bound) else 0.0; val a = 2 / (1 + ex) - 1; val rs = Rng(id * 13 + 5); var cum = r100(c.rec)
        rows.forEachIndexed { i, w ->
            paths[i].sort(); w.p10 = q(paths[i], 0.1); w.p90 = q(paths[i], 0.9)
            w.surprise = if (bound > 0) r100(bound * (2 * rs.next().pow(a) - 1)) else 0.0
            w.likely = r100(w.save - w.surprise); cum += w.likely; w.bal = cum
        }
        return Outlook(rows, c.rec, c.kept, pFood * f, limit, pEss * f, m.rideMonth * f, bills, mamaFee, touFee, base, exp, gMonth, s.groomAlt, pS)
    }

    // ------------------------------------------------------------ future lab
    class Lever(val key: String, val label: String)
    val LEVERS = listOf(Lever("food", "Food"), Lever("shop", "Shopping"), Lever("ride", "InDrive"), Lever("sur", "Surprise buys"), Lever("mama", "Groceries to Mama"), Lever("touheed", "Transport to Touheed"), Lever("bills", "Bills"), Lever("ess", "Laundry and toiletries"))
    class Lab(val month: Map<String, Double>, val pay: Double, val path: List<Double>, val delta: List<Double>)
    fun lab(o: Outlook, s: PlanSettings): Lab {
        val base = mapOf("food" to o.food, "shop" to shopMean(o.shopLimit), "ride" to o.ride, "sur" to o.expSurprise, "mama" to o.mama, "touheed" to o.touheed, "bills" to o.bills, "ess" to o.ess - if (o.groomAlt) o.gMonth / 2 else 0.0)
        val sal = s.lab["sal"] ?: 0
        val d = o.rows.mapIndexed { i, r -> -LEVERS.sumOf { base[it.key]!! * (s.lab[it.key] ?: 0) } / 100 + if (i >= s.salFrom) r.salary * sal / 100 else 0.0 }
        var c = 0.0
        return Lab(base.mapValues { it.value * (1 + (s.lab[it.key] ?: 0) / 100.0) }, o.base * (1 + sal / 100.0), o.rows.mapIndexed { i, r -> c += d[i]; r.bal + c }, d)
    }
}
