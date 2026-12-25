package io.github.ahadgitit.ledger.data

import io.github.ahadgitit.ledger.core.Rows
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** code: network, unauthorized, forbidden, not_found, rate_limited, server, bad_request; or layout, verify, changed from the writer */
class SheetsError(val code: String, message: String) : Exception(message) {
    /** worth trying again later with nothing changed */
    val retryable get() = code == "network" || code == "rate_limited" || code == "server" || code == "unauthorized" || code == "signin"
}
class Tab(val id: Int, val title: String, val rows: Int)
/** Values for one range. Numbers are written as numbers, everything else as text. */
class Cells(val range: String, val rows: List<List<Any?>>)

/** The few calls the app makes to one spreadsheet. */
interface Sheets {
    suspend fun get(ranges: List<String>, formulas: Boolean = false): List<Rows>
    /** Writes every range in one request and gives back what the sheet now holds there. asTyped lets the sheet read formulas. */
    suspend fun put(data: List<Cells>, asTyped: Boolean = false): List<Rows>
    suspend fun tabs(): List<Tab>
    suspend fun change(requests: JsonArray)
}

class GoogleSheets(private val sheetId: String, private val token: suspend () -> String, private val dropToken: suspend (String) -> Unit, private val api: String = "https://sheets.googleapis.com/v4/spreadsheets/") : Sheets {
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private suspend fun call(path: String, body: JsonObject? = null, again: Boolean = true): JsonObject {
        val t = token()
        val (code, text) = withContext(Dispatchers.IO) {
            try {
                val c = URL(api + enc(sheetId) + path).openConnection() as HttpURLConnection
                try {
                    c.connectTimeout = 15000; c.readTimeout = 40000
                    c.setRequestProperty("Authorization", "Bearer $t")
                    if (body != null) {
                        c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                        c.outputStream.use { it.write(body.toString().toByteArray()) }
                    }
                    val n = c.responseCode
                    n to (if (n < 400) c.inputStream else c.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
                } finally { c.disconnect() }
            } catch (e: IOException) { throw SheetsError("network", "No connection to Google Sheets.") }
        }
        if (code == 401 && again) { dropToken(t); return call(path, body, false) }
        val j = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
        if (code in 200..299) return j ?: JsonObject(emptyMap())
        val msg = j?.get("error")?.let { runCatching { it.jsonObject["message"]!!.jsonPrimitive.content }.getOrNull() } ?: "HTTP $code"
        throw when {
            code == 401 -> SheetsError("unauthorized", "Google sign-in has expired.")
            code == 403 && "has not been used" in msg -> SheetsError("forbidden", "The Google Sheets API is switched off for this Google Cloud project.")
            code == 403 -> SheetsError("forbidden", "This Google account cannot edit the expense sheet.")
            code == 404 -> SheetsError("not_found", "The expense sheet was not found with this account.")
            code == 400 && "parse range" in msg -> SheetsError("not_found", msg)
            code == 429 -> SheetsError("rate_limited", "Google is limiting requests. Trying again shortly.")
            code >= 500 -> SheetsError("server", "Google Sheets had a problem.")
            else -> SheetsError("bad_request", msg)
        }
    }
    private fun rowsOf(j: JsonObject?): Rows = (j?.get("values") as? JsonArray)?.map { r -> r.jsonArray.map { (it as? JsonPrimitive)?.content ?: "" } } ?: emptyList()

    override suspend fun get(ranges: List<String>, formulas: Boolean): List<Rows> {
        val j = call("/values:batchGet?" + ranges.joinToString("&") { "ranges=" + enc(it) } + if (formulas) "&valueRenderOption=FORMULA&dateTimeRenderOption=FORMATTED_STRING" else "")
        return (j["valueRanges"] as? JsonArray).orEmpty().map { rowsOf(it.jsonObject) }.also { if (it.size != ranges.size) throw SheetsError("server", "Google Sheets sent an incomplete answer.") }
    }
    override suspend fun put(data: List<Cells>, asTyped: Boolean): List<Rows> {
        val j = call("/values:batchUpdate", buildJsonObject {
            put("valueInputOption", if (asTyped) "USER_ENTERED" else "RAW"); put("includeValuesInResponse", true)
            put("responseValueRenderOption", if (asTyped) "FORMULA" else "UNFORMATTED_VALUE")
            putJsonArray("data") { data.forEach { d -> addJsonObject { put("range", d.range); putJsonArray("values") { d.rows.forEach { r -> addJsonArray { r.forEach { add(cell(it)) } } } } } } }
        })
        return (j["responses"] as? JsonArray).orEmpty().map { rowsOf(it.jsonObject["updatedData"] as? JsonObject) }
    }
    override suspend fun tabs(): List<Tab> = (call("?fields=" + enc("sheets.properties(sheetId,title,gridProperties.rowCount)"))["sheets"] as? JsonArray).orEmpty().map {
        val p = it.jsonObject["properties"]!!.jsonObject
        Tab(p["sheetId"]?.jsonPrimitive?.int ?: 0, p["title"]!!.jsonPrimitive.content, p["gridProperties"]?.jsonObject?.get("rowCount")?.jsonPrimitive?.int ?: 0)
    }
    override suspend fun change(requests: JsonArray) { call(":batchUpdate", buildJsonObject { put("requests", requests) }) }

    companion object {
        fun cell(v: Any?): JsonElement = when (v) {
            null -> JsonPrimitive("")
            is Double -> if (v == Math.floor(v) && Math.abs(v) < 1e15) JsonPrimitive(v.toLong()) else JsonPrimitive(v)
            is Number -> JsonPrimitive(v)
            else -> JsonPrimitive(v.toString())
        }
    }
}
