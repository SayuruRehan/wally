package io.github.sayururehan.wally

import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.SplitBy
import io.github.sayururehan.wally.core.TxnType
import io.github.sayururehan.wally.data.Backup
import io.github.sayururehan.wally.data.CategoryLimit
import io.github.sayururehan.wally.data.CategoryRow
import io.github.sayururehan.wally.data.Goal
import io.github.sayururehan.wally.data.Income
import io.github.sayururehan.wally.data.LeaveOut
import io.github.sayururehan.wally.data.MonthlyEntry
import io.github.sayururehan.wally.data.Review
import io.github.sayururehan.wally.data.SeenSms
import io.github.sayururehan.wally.data.SplitExpense
import io.github.sayururehan.wally.data.SplitGroup
import io.github.sayururehan.wally.data.SplitPart
import io.github.sayururehan.wally.data.SplitPerson
import io.github.sayururehan.wally.data.Txn
import io.github.sayururehan.wally.data.VendorRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupTest {
    private val rent = Category("own:1")
    private val txns = listOf(
        Txn(0, TxnType.PURCHASE, 1199, "USD", null, "Netflix \"HD\"", "netflix", Category.ENTERTAINMENT, 5, "1234", "Commercial Bank", "note\nරු"),
        Txn(0, TxnType.TRANSFER_OUT, 4500000, "LKR", 4500000, "Landlord", "landlord", rent, 6, null, null, "", excluded = true, lkrEstimated = true, shareMinor = 1500000),
    )
    private val data = Backup.Data(
        txns, listOf(VendorRule("a", "A", rent)), listOf(Review(0, "HSBC", "text", 7)), listOf(SeenSms("ab", 8)),
        listOf(MonthlyEntry("gym", "Gym", Category.HEALTH, "LKR", 500000, 5, true)), listOf(Income("2026-12", false, 9)),
        listOf(Goal("2026-12", 20.5, null), Goal("2027-01", null, 7)), listOf(CategoryLimit(rent, 10)),
        listOf(CategoryRow(rent, "Rent", "key", false), CategoryRow(Category.TRAVEL, "Trips", "travel", true)), listOf(LeaveOut("visa", true)), 25,
        listOf(
            Backup.Split(
                SplitGroup(name = "Trip", simplify = false, createdAt = 3), listOf(SplitPerson(groupId = 0, name = "Me", isMe = true), SplitPerson(groupId = 0, name = "නිමල්")),
                listOf(
                    SplitExpense(groupId = 0, title = "Van", amountMinor = 900, occurredAt = 4, category = rent, method = SplitBy.SHARES, txnId = 1) to listOf(SplitPart(0, 0, 900, 300, 100), SplitPart(0, 1, 0, 600, 200)),
                    SplitExpense(groupId = 0, title = "Payment", amountMinor = 600, occurredAt = 5, category = Category.OTHER, settlement = true) to listOf(SplitPart(0, 1, 600, 0, 0), SplitPart(0, 0, 0, 600, 0)),
                ),
            ),
        ),
    )

    @Test fun everythingComesBack() {
        val back = Backup.read(Backup.write(data))
        assertEquals(data.txns, back.txns); assertEquals(data.rules, back.rules); assertEquals(data.reviews, back.reviews); assertEquals(data.seen, back.seen)
        assertEquals(data.monthly, back.monthly); assertEquals(data.incomes, back.incomes); assertEquals(data.goals, back.goals); assertEquals(data.limits, back.limits)
        assertEquals(data.categories, back.categories); assertEquals(data.leaveOuts, back.leaveOuts); assertEquals(25, back.startDay); assertEquals(data.splits, back.splits)
    }
    @Test fun readsBackupsFromOlderVersions() {
        val first = """{"app":"wally","format":1,"transactions":[{"type":"PURCHASE","amountMinor":100,"currency":"LKR","lkrMinor":100,"merchant":"Cafe",
            "merchantKey":"cafe","category":"FOOD","occurredAt":5,"account":null,"bank":"Commercial Bank","note":"","excluded":false}],"vendorRules":[],"review":[],"seen":[]}"""
        val back = Backup.read(first)
        assertEquals(Category.FOOD, back.txns.single().category); assertEquals(0, back.categories.size); assertEquals(null, back.startDay); assertEquals(0, back.splits.size)
    }
    @Test fun refusesOtherFiles() {
        for (bad in listOf("", "hello", "{}", "{\"app\":\"wally\",\"format\":5}", "{\"app\":\"wally\",\"format\":99}", Backup.write(data).dropLast(30)))
            assertThrows(bad.take(20), Backup.InvalidBackup::class.java) { Backup.read(bad) }
    }
}
