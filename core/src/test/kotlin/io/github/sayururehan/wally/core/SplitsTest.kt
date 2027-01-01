package io.github.sayururehan.wally.core

import java.io.File
import java.time.LocalDate
import java.util.Base64
import java.util.zip.Inflater
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitsTest {
    private fun part(p: Long, paid: Long, owed: Long) = Statement.Share(p, paid, owed)
    private fun w(vararg v: Long) = v.withIndex().associate { it.index.toLong() to it.value }
    private fun owed(by: SplitBy, total: Long, vararg v: Long) = Splits.divide(by, total, w(*v)).owed?.values?.toList()

    @Test fun dividesToTheLastCent() {
        assertEquals(listOf(3334L, 3333L, 3333L), owed(SplitBy.EQUAL, 10000, 1, 1, 1)); assertEquals(listOf(5000L, 5000L), owed(SplitBy.EQUAL, 10000, 7, 0, 1))
        assertEquals(listOf(2500L, 7500L), owed(SplitBy.PERCENT, 10000, 2500, 7500)); assertEquals(10000L, owed(SplitBy.PERCENT, 10000, 3333, 3333, 3333)!!.sum())
        assertEquals(listOf(4000L, 2000L), owed(SplitBy.SHARES, 6000, 200, 100)); assertEquals(listOf(4000L, 6000L), owed(SplitBy.AMOUNTS, 10000, 4000, 6000))
    }
    @Test fun saysWhatIsMissing() {
        assertNull(owed(SplitBy.AMOUNTS, 10000, 4000, 5000)); assertEquals(1000, Splits.divide(SplitBy.AMOUNTS, 10000, w(4000, 5000)).left)
        assertEquals(-500, Splits.divide(SplitBy.AMOUNTS, 10000, w(4000, 6500)).left); assertEquals(2000, Splits.divide(SplitBy.PERCENT, 10000, w(8000)).left)
        assertNull(owed(SplitBy.EQUAL, 10000, 0, 0)); assertNull(owed(SplitBy.EQUAL, 0, 1, 1))
    }
    @Test fun worksOutWhoPaysWhom() {
        // 0 paid 9000 for three. 1 paid 3000 for 1 and 2.
        val e = listOf(listOf(part(0, 9000, 3000), part(1, 0, 3000), part(2, 0, 3000)), listOf(part(1, 3000, 1500), part(2, 0, 1500)))
        assertEquals(mapOf(0L to 6000L, 1L to -1500L, 2L to -4500L), Splits.balances(e))
        assertEquals(listOf(Debt(2, 0, 4500), Debt(1, 0, 1500)), Splits.simplest(Splits.balances(e)))
        assertEquals(setOf(Debt(1, 0, 3000), Debt(2, 0, 3000), Debt(2, 1, 1500)), Splits.direct(e).toSet())
        val settled = e + listOf(listOf(part(2, 4500, 0), part(0, 0, 4500)), listOf(part(1, 1500, 0), part(0, 0, 1500)))
        assertEquals(emptyList<Debt>(), Splits.simplest(Splits.balances(settled)))
    }
    @Test fun alwaysSettlesEveryone() {
        val r = Random(7)
        repeat(300) {
            val people = (0L until r.nextLong(2, 9)).toList()
            val e = List(r.nextInt(1, 12)) {
                val total = r.nextLong(1, 5_000_000); val payers = people.shuffled(r).take(r.nextInt(1, 3)); val in_ = people.shuffled(r).take(r.nextInt(1, people.size + 1))
                val paid = payers.zip(Splits.portions(total, payers.map { r.nextLong(1, 9) })).toMap(); val due = in_.zip(Splits.portions(total, in_.map { r.nextLong(1, 9) })).toMap()
                people.map { part(it, paid[it] ?: 0, due[it] ?: 0) }
            }
            val b = Splits.balances(e); assertEquals(0L, b.values.sum())
            for (debts in listOf(Splits.simplest(b), Splits.direct(e))) {
                val after = b.toMutableMap(); debts.forEach { d -> assertTrue(d.minor > 0); after[d.from] = after.getValue(d.from) + d.minor; after[d.to] = after.getValue(d.to) - d.minor }
                assertTrue(after.values.all { it == 0L })
            }
            assertTrue(Splits.simplest(b).size < people.size)
        }
    }

    private val trip = Statement(
        "Ella \"trip\" ☕", LocalDate.parse("2027-01-01"), listOf("Rehan", "Kamal", "නිමල්"), 0,
        listOf(
            Statement.Line("Payment", LocalDate.parse("2026-12-31"), 100000, listOf(part(1, 100000, 0), part(0, 0, 100000)), true),
            Statement.Line("Dinner <b>", LocalDate.parse("2026-12-30"), 900050, listOf(part(0, 900050, 300017), part(1, 0, 300017), part(2, 0, 300016)), false),
            Statement.Line("Train", LocalDate.parse("2026-12-29"), 60000, listOf(part(2, 60000, 20000), part(0, 0, 20000), part(1, 0, 20000)), false),
        ),
        listOf(Debt(2, 0, 260016), Debt(1, 0, 220017)), "Bank of Somewhere\n123",
    )
    private fun decode(s: String): String {
        val b = Base64.getUrlDecoder().decode(s); val i = Inflater(true); i.setInput(b + 0); val out = ByteArray(1_000_000); return String(out, 0, i.inflate(out))
    }
    @Test fun aLinkHoldsTheWholeGroup() {
        val json = decode(trip.encode())
        assertTrue(json, json.startsWith("""{"v":1,"g":"Ella \"trip\" ☕","d":20819,"p":["Rehan","Kamal","නිමල්"],"m":0,"x":[["Payment",20818,100000,[1,100000],[0,100000],1],"""))
        assertTrue(json, json.endsWith(""""o":0,"t":[[900050,320017],[0,320017],[60000,320016]],"s":[[2,0,260016],[1,0,220017]],"n":"Bank of Somewhere\u000a123"}"""))
        assertTrue(trip.encode().matches(Regex("[A-Za-z0-9_-]+")))
        // Lets the web page be tested against what the app really writes. See scripts/check-split-page.mjs.
        System.getProperty("wally.sample")?.let { File(it).writeText(trip.encode()) }
    }
    @Test fun aLongGroupStillFitsInALink() {
        val many = Statement(trip.group, trip.on, trip.people, 0, List(900) { trip.lines[1].copy(title = "Expense number $it ${it * 7919 % 1000}", minor = it * 977L) }, trip.debts)
        val link = many.link("https://x/", 6000)
        assertTrue(link.length <= 6000); val json = decode(link.substringAfter('#')); val omitted = Regex(""""o":(\d+)""").find(json)!!.groupValues[1].toInt()
        assertTrue(omitted in 1..899); assertEquals(900, omitted + Regex("Expense number").findAll(json).count()); assertTrue("totals stay whole", json.contains("\"t\":[[${900 * 900050L},"))
    }
    @Test fun readsWellAsText() {
        assertEquals(
            "*Ella \"trip\" ☕*\nShared expenses on 1 Jan 2027\n\nනිමල් pays Rehan Rs 2,600.16\nKamal pays Rehan Rs 2,200.17\n\nHow to pay Rehan: Bank of Somewhere\n123\n\n" +
                "*Expenses*\nDinner <b>, Rs 9,000.50 (Rehan paid). Rs 3,000.16 each\nTrain, Rs 600 (නිමල් paid). Rs 200 each\n\n*Already paid*\nKamal paid Rehan Rs 1,000", trip.text(),
        )
        assertFalse(trip.copy(debts = emptyList()).text().contains("pays")); assertEquals(960050L, trip.totalMinor)
    }
    @Test fun saysWhoHasWhichPart() {
        fun of(vararg p: Statement.Share) = trip.shares(Statement.Line("X", trip.on, 1, p.toList(), false))
        assertEquals("Rehan Rs 10, Kamal Rs 20", of(part(0, 3000, 1000), part(1, 0, 2000))); assertEquals("All for Kamal", of(part(0, 3000, 0), part(1, 0, 3000)))
        assertEquals("Rs 10 each for Rehan and Kamal", of(part(0, 2000, 1000), part(1, 0, 1000), part(2, 0, 0)))
    }
    @Test fun onlyTheUsersPartIsSpending() {
        class S(override val shareMinor: Long?, override val lkrMinor: Long? = 9000) : Spend {
            override val id = 1L; override val type = TxnType.PURCHASE; override val amountMinor = 9000L; override val currency = "LKR"; override val merchant = "X"
            override val merchantKey = "x"; override val category = Category.FOOD; override val occurredAt = 0L; override val excluded = false
        }
        assertEquals(3000, Spending.countedMinor(S(3000), true)); assertEquals(9000, Spending.countedMinor(S(null), true)); assertEquals(0, Spending.countedMinor(S(0), true))
        assertEquals("a part of an amount in dollars", 3000, Spending.countedMinor(S(3000, null), true)); assertEquals(0, Spending.countedMinor(S(null, null), true))
    }
}
