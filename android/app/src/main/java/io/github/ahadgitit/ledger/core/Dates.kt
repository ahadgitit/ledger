package io.github.ahadgitit.ledger.core

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.floor

/** Days are whole numbers since 1970-01-01, as in the web app. The sheet lives in Pakistan time. */
val ZONE: ZoneId = ZoneId.of("Asia/Karachi")
val MON = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
val WD = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
val WDF = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")

/** m counts from 0, w from Sunday = 0 */
data class Ymd(val y: Int, val m: Int, val d: Int, val w: Int)

fun ymd(day: Int): Ymd = LocalDate.ofEpochDay(day.toLong()).let { Ymd(it.year, it.monthValue - 1, it.dayOfMonth, it.dayOfWeek.value % 7) }

/** Like JavaScript's Date.UTC: months from 0, and anything past the end rolls over. */
fun dayNum(y: Int, m: Int, d: Int): Int = LocalDate.of(y, 1, 1).plusMonths(m.toLong()).plusDays((d - 1).toLong()).toEpochDay().toInt()
fun todayNum(): Int = ZonedDateTime.now(ZONE).toLocalDate().toEpochDay().toInt()
fun hourNow(): Int = ZonedDateTime.now(ZONE).hour
fun dm(day: Int): String = ymd(day).let { "${it.d} ${MON[it.m]}" }
fun wd(day: Int): String = WD[ymd(day).w]
fun wdf(day: Int): String = WDF[ymd(day).w]
fun sheetDate(day: Int): String = ymd(day).let { "%02d/%02d/%04d".format(it.d, it.m + 1, it.y) }
fun ym(day: Int): String = ymd(day).let { "%04d-%02d".format(it.y, it.m + 1) }
fun span(a: Int, b: Int): String {
    val x = ymd(a); val y = ymd(b)
    return if (x.m == y.m) "${x.d}\u2013${y.d} ${MON[y.m]}" else "${x.d} ${MON[x.m]} \u2013 ${y.d} ${MON[y.m]}"
}
fun ordinal(n: Int): String { val t = n % 100; return "$n" + if (t in 11..13) "th" else listOf("th", "st", "nd", "rd").getOrElse(n % 10) { "th" } }

/** Rounds halves up, as JavaScript does. */
fun jround(x: Double): Long = floor(x + 0.5).toLong()
fun r10(x: Double): Double = jround(x / 10) * 10.0
fun r100(x: Double): Double = jround(x / 100) * 100.0

fun group(n: Double): String = "%,d".format(java.util.Locale.US, abs(jround(n)))
fun fmt(n: Double): String = "Rs " + group(n)
/** with a minus sign when below zero */
fun fmtS(n: Double): String = (if (jround(n) < 0) "\u2212" else "") + fmt(n)
fun short(n: Double): String {
    val a = abs(jround(n)); val s = if (jround(n) < 0) "\u2212" else ""
    fun trim(v: Double) = if (v == floor(v)) v.toLong().toString() else v.toString()
    return when {
        a >= 1_000_000 -> s + trim(jround(a / 1e5) / 10.0) + "M"
        a >= 1000 -> { val v = a / 1000.0; s + (if (v >= 10) jround(v).toString() else trim(jround(v * 10) / 10.0)) + "k" }
        else -> s + a
    }
}
fun plural(n: Int, w: String): String = if (w == "entry") "$n ${if (n == 1) "entry" else "entries"}" else "$n $w${if (n == 1) "" else "s"}"
fun median(a: List<Double>): Double {
    if (a.isEmpty()) return 0.0
    val s = a.sorted(); val m = s.size / 2
    return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2
}
fun mean(a: List<Double>): Double = if (a.isEmpty()) 0.0 else a.sum() / a.size
