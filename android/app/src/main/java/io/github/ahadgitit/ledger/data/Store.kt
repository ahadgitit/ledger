package io.github.ahadgitit.ledger.data

import io.github.ahadgitit.ledger.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import kotlin.math.abs

@Serializable data class Copy(val rows: List<List<String>> = emptyList(), val income: List<List<String>> = emptyList(), val at: Long = 0)
@Serializable data class Prefs(
    val lock: Boolean = false, val hideWidget: Boolean = false, val remind: Boolean = false, val remindAt: Int = 21, val dow: Int = 1, val everyday: Boolean = false,
    val settled: Map<String, Int> = emptyMap(), val skipped: Set<String> = emptySet(), val connected: Boolean = false, val ridesOff: Boolean = false, val seen: Int = 0,
)
/** busy: reading or writing. signIn: Google wants the person to agree first. error: why the last try failed. */
data class Status(val busy: Boolean = false, val signIn: Boolean = false, val error: String? = null, val at: Long = 0, val loaded: Boolean = false)
class Message(val text: String, val action: String? = null, val run: (suspend () -> Unit)? = null)

class Store(private val dir: File, private val api: Sheets, private val scope: CoroutineScope, private val compute: CoroutineDispatcher = Dispatchers.Default) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; allowStructuredMapKeys = true }
    private val writer = Writer(api)
    private val lock = Mutex()

    private val copy = MutableStateFlow(read("sheet.json", Copy.serializer()) ?: Copy())
    private val outbox = MutableStateFlow(read("outbox.json", ListSerializer(Job.serializer())) ?: emptyList())
    val plan = MutableStateFlow(read("plan.json", PlanSettings.serializer()) ?: PlanSettings())
    val prefs = MutableStateFlow(read("prefs.json", Prefs.serializer()) ?: Prefs())
    val status = MutableStateFlow(Status(at = copy.value.at, loaded = copy.value.rows.isNotEmpty()))
    val messages = MutableSharedFlow<Message>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val today = MutableStateFlow(todayNum())
    val book: StateFlow<Book?> = combine(copy, outbox, plan, today) { c, o, p, t -> if (c.rows.isEmpty()) null else Book(c.rows, c.income, o, p, t) }
        .flowOn(compute).stateIn(scope, SharingStarted.Eagerly, null)
    val jobs: StateFlow<List<Job>> = outbox

    /** Set by the app: starts the background sender. */
    var onWaiting: () -> Unit = {}

    private fun <T> read(name: String, s: KSerializer<T>): T? = File(dir, name).takeIf { it.exists() }?.let { f -> runCatching { json.decodeFromString(s, f.readText()) }.getOrNull() }
    /** Written beside the old file and then swapped in, so a crash never leaves half a file. */
    private fun <T> keep(name: String, s: KSerializer<T>, v: T) { dir.mkdirs(); val t = File(dir, "$name.new"); t.outputStream().use { it.write(json.encodeToString(s, v).toByteArray()); it.fd.sync() }; t.renameTo(File(dir, name)) }
    private fun setCopy(c: Copy) { copy.value = c; keep("sheet.json", Copy.serializer(), c); status.update { it.copy(at = c.at, loaded = c.rows.isNotEmpty()) } }
    @Synchronized private fun setOutbox(f: (List<Job>) -> List<Job>) { val n = f(outbox.value); keep("outbox.json", ListSerializer(Job.serializer()), n); outbox.value = n }
    @Synchronized fun setPlan(f: (PlanSettings) -> PlanSettings) { val n = f(plan.value); plan.value = n; scope.launch(Dispatchers.IO) { savePlan() } }
    @Synchronized private fun savePlan() = keep("plan.json", PlanSettings.serializer(), plan.value)
    @Synchronized fun setPrefs(f: (Prefs) -> Prefs) { val n = f(prefs.value); prefs.value = n; keep("prefs.json", Prefs.serializer(), n) }
    fun say(m: Message) { messages.tryEmit(m) }
    fun newDay() { today.value = todayNum() }

    fun fail(e: Throwable) = failed(e)
    private fun failed(e: Throwable) {
        if (e is CancellationException) throw e
        val s = e as? SheetsError
        status.update { it.copy(error = if (s?.code == "signin") null else e.message ?: "Something went wrong.", signIn = it.signIn || s?.code == "signin") }
    }
    private suspend fun <T> busy(f: suspend () -> T): T = lock.withLock { status.update { it.copy(busy = true) }; try { f() } finally { status.update { it.copy(busy = false) } } }

    // ------------------------------------------------------------ reading
    private suspend fun pull() {
        val rows: Rows; var inc: Rows = emptyList()
        val both = try { api.get(listOf(Writer.ALL, "Income!A1:E400")) } catch (e: SheetsError) { if (e.code != "not_found") throw e; null }
        if (both != null) { rows = both[0]; inc = both[1] } else rows = api.get(listOf(Writer.ALL))[0]
        if (rows.isEmpty()) throw SheetsError("layout", "The Tracking tab is empty.")
        setCopy(Copy(rows, inc, System.currentTimeMillis())); status.update { it.copy(error = null, signIn = false) }
        if (!prefs.value.connected) setPrefs { it.copy(connected = true) }
    }
    /** Sends what is waiting, then reads the sheet again. True when nothing is left to send and the copy is fresh. */
    suspend fun sync(): Boolean {
        newDay()
        return busy { try { flushLocked(); pull(); outbox.value.isEmpty() } catch (e: Throwable) { failed(e); false } }
    }
    fun refresh() { scope.launch { sync() } }
    fun refreshIfOld(ms: Long) { newDay(); if (prefs.value.connected && !status.value.busy && (System.currentTimeMillis() - copy.value.at > ms || outbox.value.isNotEmpty())) refresh() }

    // ------------------------------------------------------------ the outbox
    private val sent = LinkedHashMap<String, Done>()
    /** Entries count at once on this phone, and go to the sheet now or as soon as there is a connection. */
    fun add(items: List<Item>, adjust: Boolean = true): String {
        val job = Job(UUID.randomUUID().toString(), items, System.currentTimeMillis(), adjust)
        val old = copy.value.rows.takeIf { it.isNotEmpty() }?.let { Grid.withJobs(it, outbox.value) }
        setOutbox { it + job }; onWaiting()
        val ch = if (adjust && old != null) Grid.blocks(old).lastOrNull()?.let { Grid.changes(it, Grid.effect(items)) }.orEmpty() else emptyList()
        say(Message(itemsText(items) + changesText(ch), "Undo") { undoAdd(job) })
        scope.launch { sync() }
        return job.id
    }
    private fun itemsText(l: List<Item>) = if (l.size == 1) "Added ${l[0].name}, ${if (l[0].amt < 0) "+" else ""}${fmt(l[0].amt)}." else "Added ${l.size} entries, ${fmtS(l.sumOf { it.amt })}."
    fun changesText(ch: List<Change>) = if (ch.isEmpty()) "" else " " + ch.joinToString(", ") { "${it.acct} ${fmtS(it.old).removePrefix("Rs ")} \u2192 ${fmtS(it.next).removePrefix("Rs ")}" } + "."

    private suspend fun flushLocked() {
        while (true) {
            val j = outbox.value.firstOrNull() ?: return
            try {
                val d = writer.send(j) { n -> setOutbox { l -> l.map { if (it.id == n.id) n else it } } }
                sent[j.id] = d; while (sent.size > 20) sent.remove(sent.keys.first())
                // counted in the copy first, so the entry does not vanish until the next read
                val local = if (copy.value.rows.isEmpty()) copy.value.rows else Grid.withJobs(copy.value.rows, listOf(j))
                if (local.isNotEmpty()) copy.value = copy.value.copy(rows = local)
                setOutbox { l -> l.filter { it.id != j.id } }
                if (d.note.isNotEmpty()) say(Message(d.note))
            } catch (e: SheetsError) {
                if (!e.retryable) setOutbox { l -> l.map { if (it.id == j.id) it.copy(error = e.message) else it } }
                throw e
            }
        }
    }
    private suspend fun undoAdd(job: Job) = act {
        // still here and never sent: just drop it
        val here = outbox.value.firstOrNull { it.id == job.id }
        if (here != null && here.row == null) { setOutbox { l -> l.filter { it.id != job.id } }; say(Message("Not added.")); return@act }
        if (here != null) flushLocked()
        val row = sent[job.id]?.row ?: throw SheetsError("changed", "That entry can no longer be found to undo.")
        for (i in job.items.indices.reversed()) writer.delete(row + i, job.items[i], job.adjust)
        say(Message("Removed ${if (job.items.size == 1) job.items[0].name else "${job.items.size} entries"} from the sheet."))
    }
    fun discard(id: String) = setOutbox { l -> l.filter { it.id != id } }

    // ------------------------------------------------------------ changes to what is in the sheet
    /** Runs one change, reads the sheet again and says what went wrong if it did. True when it worked. */
    private suspend fun act(f: suspend () -> Unit): Boolean = busy {
        try { f(); runCatching { pull() }.onFailure { failed(it) }; true }
        catch (e: Throwable) { failed(e); say(Message(e.message ?: "That did not work.")); if ((e as? SheetsError)?.code == "changed") runCatching { pull() }; false }
    }
    suspend fun edit(row: Int, before: Item, after: Item, adjust: Boolean): Boolean = act {
        flushLocked(); val d = writer.edit(row, before, after, adjust)
        say(Message("Saved ${after.name}." + changesText(d.changes), "Undo") { act { writer.edit(row, after, before, adjust); say(Message("Put back as it was.")) } })
    }
    suspend fun delete(row: Int, item: Item, adjust: Boolean): Boolean = act {
        flushLocked(); val d = writer.delete(row, item, adjust)
        say(Message("Deleted ${item.name}." + changesText(d.changes), "Undo") { act { writer.insert(row, item, d.changes); say(Message("${item.name} is back.")) } })
    }
    suspend fun balances(head: Int, v: Map<String, Double>): Boolean = act {
        flushLocked(); val ch = writer.balances(head, v)
        say(Message(if (ch.isEmpty()) "Nothing to change." else "Balances updated.", if (ch.isEmpty()) null else "Undo") { act { writer.balances(head, ch.associate { (if (it.acct == "start") "start" else it.acct) to it.old }); say(Message("Balances put back.")) } })
    }
    suspend fun fix(l: List<Brain.Tidy>): Boolean = act {
        val f = l.mapNotNull { t -> t.fix?.let { t.row to it } }; writer.fix(f)
        say(Message("Fixed ${plural(f.size, "row")}.", "Undo") { act { writer.fix(f.map { (r, x) -> r to Brain.Fix(x.col, x.to, x.from) }); say(Message("Put back as it was.")) } })
    }
    fun lastMonth(b: Book) = writer.lastMonth(b.rows)
    fun editPreview(b: Book, row: Int, before: Item, after: Item?) = writer.editChanges(b.rows, row, before, after)
    suspend fun newCycle(c: Writer.NewCycle): Boolean = act {
        flushLocked(); val inc = Logic.parseIncome(copy.value.income)["%04d-%02d".format(c.year, MONTHS.indexOf(c.month) + 1)]?.row
        val d = writer.newCycle(c, inc); say(Message("${c.month} started at row ${d.row}. " + d.note))
    }
    suspend fun income(y: Int, m: Int, v: Double): Boolean = act { writer.income(y, m, v, Logic.parseIncome(copy.value.income)["%04d-%02d".format(y, m)]?.row); say(Message("Saved ${fmt(v)} for ${MONTHS[m - 1]} $y.")) }
    /** Forgets everything kept on this phone except entries that have not reached the sheet. */
    fun forget() { setCopy(Copy()); setPrefs { it.copy(connected = false) }; status.value = Status() }
    fun run(f: suspend () -> Unit) { scope.launch { f() } }

    companion object {
        fun item(d: Draft) = Item(d.name, d.amt, d.desc, sheetDate(d.day), d.mode, d.cat ?: "", d.move)
        fun item(t: Tx, rows: Rows): Item? = Grid.itemAt(rows, t.row)
        fun differs(a: Double, b: Double) = abs(a - b) >= 1
    }
}
