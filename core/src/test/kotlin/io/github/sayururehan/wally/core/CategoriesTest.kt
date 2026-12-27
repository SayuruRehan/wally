package io.github.sayururehan.wally.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoriesTest {
    private data class C(override val category: Category, override val label: String, override val hidden: Boolean = false, override val icon: String = "tag") : CategoryChoice
    private val pets = Category("own:1")
    private val all = Categories(listOf(C(pets, "Pets"), C(Category.FOOD, "Restaurants"), C(Category.TRAVEL, "Travel", hidden = true), C(Category.OTHER, "Misc", hidden = true)))

    @Test fun renamesAddsAndHides() {
        assertEquals("Pets", all.label(pets)); assertEquals("Restaurants", all.label(Category.FOOD)); assertEquals("food", all.info(Category.FOOD).icon)
        assertTrue(all.info(pets).own); assertFalse(all.info(Category.FOOD).own)
        assertFalse(all.visible.any { it.category == Category.TRAVEL }); assertEquals("Travel", all.label(Category.TRAVEL))
        assertFalse("Wally needs this one", all.info(Category.OTHER).hidden)
    }
    @Test fun ownOnesComeBeforeTheOnesWallyUses() {
        assertEquals(listOf("Education", "Pets", "Cash", "Transfers", "Money in", "Misc"), all.all.takeLast(6).map { it.label })
    }
    @Test fun namesMustBeNewAndShort() {
        assertNull(all.problem("Rent", null)); assertNull(all.problem("Pets", pets)); assertNull(all.problem("Eating out", Category.FOOD))
        for (bad in listOf("", "  ", " pets ", "GROCERIES", "x".repeat(25))) assertTrue(bad, all.problem(bad, null) != null)
    }
    @Test fun aSelectionReadsNaturally() {
        val among = listOf(Category.FOOD, pets, Category.CASH, Category.TRANSFERS, Category.BILLS, Category.HEALTH, Category.OTHER)
        fun d(vararg c: Category) = all.describe(c.toSet(), among)
        assertEquals("All categories", d()); assertEquals("Restaurants", d(Category.FOOD)); assertEquals("Restaurants and Pets", d(Category.FOOD, pets))
        assertEquals("3 categories", d(Category.FOOD, pets, Category.CASH)); assertEquals("All except Transfers", all.describe(among.toSet() - Category.TRANSFERS, among))
        assertEquals("All categories", all.describe(among.toSet(), among))
    }
    @Test fun anEmptySelectionMeansEverything() {
        assertTrue(emptySet<Category>().covers(pets)); assertTrue(setOf(pets).covers(pets)); assertFalse(setOf(pets).covers(Category.FOOD))
    }
    /** These ids are in every user's database. */
    @Test fun builtInIdsNeverChange() = assertEquals(
        "FOOD GROCERIES TRANSPORT SHOPPING BILLS ENTERTAINMENT SOFTWARE HEALTH TRAVEL EDUCATION CASH TRANSFERS INCOME OTHER",
        Categories.builtIn.joinToString(" ") { it.category.id },
    )
}
