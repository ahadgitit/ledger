package io.github.ahadgitit.ledger

import io.github.ahadgitit.ledger.data.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/** The requests as they go over the wire, against a stand-in for the Sheets API. */
class GoogleSheetsTest {
    private class Seen(val method: String, val uri: String, val auth: String?, val body: String)
    private val seen = ArrayList<Seen>(); private val answers = ArrayDeque<Pair<Int, String>>(); private val dropped = ArrayList<String>(); private var token = "t1"
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val loop = thread { while (true) { val c = try { server.accept() } catch (e: Exception) { break }; c.use { serve(it) } } }
    private fun serve(c: Socket) {
        val i = c.getInputStream(); fun line(): String { val b = StringBuilder(); while (true) { val x = i.read(); if (x < 0 || x == 10) break; if (x != 13) b.append(x.toChar()) }; return b.toString() }
        val first = line().split(" "); val h = HashMap<String, String>(); while (true) { val l = line(); if (l.isEmpty()) break; h[l.substringBefore(":").lowercase()] = l.substringAfter(":").trim() }
        val body = i.readNBytes(h["content-length"]?.toInt() ?: 0).decodeToString(); seen += Seen(first[0], first[1], h["authorization"], body)
        val (n, a) = answers.removeFirst(); val o = a.toByteArray(); c.getOutputStream().run { write("HTTP/1.1 $n X\r\nContent-Length: ${o.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(o); flush() }
    }
    private val api = GoogleSheets("ID", { token }, { dropped += it; token = "t2" }, "http://127.0.0.1:${server.localPort}/v4/spreadsheets/")
    @After fun end() = server.close()
    private fun fails(code: Int, body: String): SheetsError { answers += code to body; return try { runBlocking { api.get(listOf("Tracking!A1:G5")) }; throw AssertionError("no error") } catch (e: SheetsError) { e } }

    @Test fun reads() = runBlocking {
        answers += 200 to """{"valueRanges":[{"range":"x","values":[["lunch","1,250"],[],["a",5]]},{"range":"y"}]}"""
        val r = api.get(listOf("Tracking!A1:G5000", "Income!A1:E400"))
        assertEquals(listOf(listOf("lunch", "1,250"), emptyList(), listOf("a", "5")), r[0]); assertTrue(r[1].isEmpty())
        assertEquals("/v4/spreadsheets/ID/values:batchGet?ranges=Tracking%21A1%3AG5000&ranges=Income%21A1%3AE400", seen[0].uri); assertEquals("Bearer t1", seen[0].auth); assertEquals("GET", seen[0].method)
    }
    @Test fun writes() = runBlocking {
        answers += 200 to """{"responses":[{"updatedData":{"values":[["lunch",670,"café","25/12/2026"]]}},{"updatedData":{"values":[[5730.5]]}}]}"""
        val r = api.put(listOf(Cells("Tracking!A9:D9", listOf(listOf("lunch", 670.0, "café", "25/12/2026"))), Cells("Tracking!G3", listOf(listOf(5730.5)))))
        assertEquals("5730.5", r[1][0][0]); val j = Json.parseToJsonElement(seen[0].body).jsonObject; assertEquals("/v4/spreadsheets/ID/values:batchUpdate", seen[0].uri); assertEquals("POST", seen[0].method)
        assertEquals("RAW", j["valueInputOption"]!!.jsonPrimitive.content); val row = j["data"]!!.jsonArray[0].jsonObject["values"]!!.jsonArray[0].jsonArray
        assertFalse(row[1].jsonPrimitive.isString); assertEquals("670", row[1].jsonPrimitive.content); assertTrue(row[3].jsonPrimitive.isString); assertEquals("café", row[2].jsonPrimitive.content)
    }
    @Test fun anOldTokenIsRenewedOnce() = runBlocking {
        answers += 401 to "{}"; answers += 200 to """{"sheets":[{"properties":{"title":"Tracking","gridProperties":{"rowCount":2002}}}]}"""
        assertEquals(2002, api.tabs()[0].rows); assertEquals(listOf("t1"), dropped); assertEquals("Bearer t2", seen[1].auth)
        answers += 401 to "{}"; assertEquals("unauthorized", fails(401, "{}").code)
    }
    @Test fun errorsAreTold() {
        fun e(m: String) = """{"error":{"message":"$m"}}"""
        assertEquals("not_found", fails(400, e("Unable to parse range: Income!A1:E400")).code); assertEquals("bad_request", fails(400, e("Range exceeds grid limits")).code); assertFalse(fails(403, e("no")).retryable); assertTrue(fails(429, e("slow")).retryable); assertTrue(fails(503, "<html>").retryable)
        server.close(); val x = try { runBlocking { api.tabs() }; null } catch (e: SheetsError) { e }; assertEquals("network", x?.code)
    }
}
