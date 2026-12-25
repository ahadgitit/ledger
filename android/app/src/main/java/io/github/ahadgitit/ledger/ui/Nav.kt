package io.github.ahadgitit.ledger.ui

import androidx.compose.runtime.*
import io.github.ahadgitit.ledger.core.Tx
import io.github.ahadgitit.ledger.data.Book
import io.github.ahadgitit.ledger.data.Store

sealed interface Sheet {
    /** text prefills the typed line; day is the date used when the line names none */
    class Add(val text: String = "", val day: Int? = null, val form: Boolean = false) : Sheet
    class Edit(val tx: Tx) : Sheet
    data object Balances : Sheet
    class Entries(val title: String, val sub: String, val tx: List<Tx>) : Sheet
}
enum class Full { Settings, Cycle }

/** Where the person is. Kept outside the screens so a sheet can open another one. */
class Nav(val store: Store) {
    var tab by mutableIntStateOf(0)
    var spending by mutableIntStateOf(0)
    var sheet by mutableStateOf<Sheet?>(null)
    var full by mutableStateOf<Full?>(null)
    fun add(text: String = "", day: Int? = null) { sheet = Sheet.Add(text, day) }
    fun entries(title: String, sub: String, tx: List<Tx>) { sheet = Sheet.Entries(title, sub, tx.sortedWith(compareByDescending<Tx> { it.day ?: 0 }.thenByDescending { it.row })) }
    fun edit(b: Book, t: Tx) { if (t.row in b.waiting) store.say(io.github.ahadgitit.ledger.data.Message("That entry is still waiting to reach the sheet.")) else sheet = Sheet.Edit(t) }
}
