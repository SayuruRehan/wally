package io.github.sayururehan.wally.net

import java.io.IOException
import java.time.LocalDate
import org.json.JSONException
import org.json.JSONObject

/**
 * What one US dollar was worth in every currency on a given day, from the free
 * fawazahmed0/exchange-api project. Always asking for the dollar table means the request doesn't
 * reveal which currency was spent.
 */
object RateTable {
    /** Null if there is no table for that day. */
    fun fetch(day: LocalDate): ((String) -> Double?)? {
        val c = Http.open("https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@$day/v1/currencies/usd.min.json")
        try {
            if (c.responseCode == 404) return null
            if (c.responseCode != 200) throw IOException("The rate service answered ${c.responseCode}")
            val table = JSONObject(c.inputStream.bufferedReader().readText()).getJSONObject("usd")
            return { code -> table.optDouble(code.lowercase()).takeUnless { it.isNaN() } }
        } catch (e: JSONException) {
            throw IOException("The rate service sent an answer Wally couldn't read", e)
        } finally {
            c.disconnect()
        }
    }
}
