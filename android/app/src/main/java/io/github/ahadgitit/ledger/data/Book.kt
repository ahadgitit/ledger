package io.github.ahadgitit.ledger.data

import io.github.ahadgitit.ledger.core.*

/** Everything the screens show, worked out once from the rows, the waiting entries and your settings. */
class Book(sheet: Rows, income: Rows, val jobs: List<Job>, val plan: PlanSettings, val today: Int) {
    val rows: Rows = Grid.withJobs(sheet, jobs)
    private val parsed = Logic.parseTracking(rows)
    val all: List<Tx> = parsed.all
    val cycles: List<Cycle> = Logic.cycles(parsed, today)
    val income: Map<String, IncomeRow> = Logic.parseIncome(income)
    val look = Brain.Look(all)
    val block: Grid.Block? = Grid.blocks(rows).lastOrNull()
    /** The latest month that has a heading, entries or not. */
    val month: String get() = block?.name ?: ""
    val balance: Balance? get() = cycles.lastOrNull()?.bal
    /** Pay myself of the latest month. */
    val saved: Double? get() = cycles.lastOrNull()?.takeIf { it.bal != null }?.let { model?.saved ?: Logic.aggregate(it).saved }
    private val forecast: Any = Forecast.model(all, cycles, today, plan)
    val model: Forecast.Model? = forecast as? Forecast.Model
    val noModel: Forecast.NoModel? = forecast as? Forecast.NoModel
    val now: Forecast.Today? = model?.let { Forecast.today(it, cycles, plan) }
    val outlook: Forecast.Outlook? by lazy { model?.let { Forecast.outlook(it, plan) } }
    val names: List<String> by lazy { all.asReversed().map { it.name.trim() }.distinctBy { it.lowercase() } }
    /** Rows not in the sheet yet: the last entries of the latest month, one for each waiting item. */
    val waiting: Set<Int> by lazy {
        val n = jobs.filter { !Grid.landed(sheet, it) }.sumOf { it.items.size }
        all.asReversed().take(n).map { it.row }.toSet()
    }
    fun descs(name: String): List<String> = all.asReversed().filter { it.name.trim().equals(name.trim(), true) && it.desc.isNotBlank() }.map { it.desc.trim() }.distinct().take(6)
}
