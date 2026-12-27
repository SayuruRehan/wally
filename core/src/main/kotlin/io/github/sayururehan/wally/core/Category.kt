package io.github.sayururehan.wally.core

/**
 * A spending category. Only the [id] is stored with a payment, so the user can rename a category
 * without touching their payments. Names, icons and the user's own categories are in [Categories].
 */
data class Category(val id: String) : java.io.Serializable {
    companion object {
        val FOOD = Category("FOOD")
        val GROCERIES = Category("GROCERIES")
        val TRANSPORT = Category("TRANSPORT")
        val SHOPPING = Category("SHOPPING")
        val BILLS = Category("BILLS")
        val ENTERTAINMENT = Category("ENTERTAINMENT")
        val SOFTWARE = Category("SOFTWARE")
        val HEALTH = Category("HEALTH")
        val TRAVEL = Category("TRAVEL")
        val EDUCATION = Category("EDUCATION")
        val CASH = Category("CASH")
        val TRANSFERS = Category("TRANSFERS")
        val INCOME = Category("INCOME")
        val OTHER = Category("OTHER")
    }
}

/** Whether a selection includes [c]. An empty selection stands for every category. */
fun Set<Category>.covers(c: Category) = isEmpty() || contains(c)

/** What the user has saved about a category: a new name for a built-in one, or one of their own. */
interface CategoryChoice {
    val category: Category
    val label: String
    /** The name of an icon, such as "pets". */
    val icon: String
    val hidden: Boolean
}

data class CategoryInfo(val category: Category, val label: String, val icon: String, val hidden: Boolean = false, val own: Boolean = false) {
    /** Wally puts payments in these by itself, so they can be renamed but not hidden. */
    val fixed get() = category in Categories.FIXED
}

/** Every category under the name the user knows it by, in the order to show them. */
class Categories(choices: List<CategoryChoice> = emptyList()) {
    private val byCategory: Map<Category, CategoryInfo>
    val all: List<CategoryInfo>
    val visible: List<CategoryInfo> get() = all.filter { !it.hidden }

    init {
        val chosen = choices.associateBy { it.category }
        val (first, last) = builtIn.map { b -> chosen[b.category]?.let { b.copy(label = it.label, hidden = it.hidden && !b.fixed) } ?: b }.partition { !it.fixed }
        val known = builtIn.map { it.category }.toSet()
        val own = choices.filter { it.category !in known }.map { CategoryInfo(it.category, it.label, it.icon, it.hidden, own = true) }
        all = first + own.sortedBy { it.label.lowercase() } + last
        byCategory = all.associateBy { it.category }
    }

    fun info(c: Category): CategoryInfo = byCategory[c] ?: CategoryInfo(c, "Removed category", "other", hidden = true, own = true)
    fun label(c: Category) = info(c).label

    /** Why [name] can't be used for [c] (null for a new category), or null if it can. */
    fun problem(name: String, c: Category?): String? = when {
        name.isBlank() -> "Enter a name"
        name.trim().length > MAX_NAME -> "Use $MAX_NAME characters or fewer"
        all.any { it.category != c && it.label.equals(name.trim(), ignoreCase = true) } -> "You already have a category with this name"
        else -> null
    }

    /** A short name for a selection, such as "All except Transfers". */
    fun describe(selected: Set<Category>, among: List<Category>): String {
        val left = among.filter { it !in selected }
        return when {
            selected.isEmpty() || left.isEmpty() -> "All categories"
            selected.size <= 2 -> selected.map(::label).joinToString(" and ")
            left.size <= 2 -> "All except " + left.map(::label).joinToString(" and ")
            else -> "${selected.size} categories"
        }
    }

    companion object {
        const val MAX_NAME = 24
        val FIXED = setOf(Category.CASH, Category.TRANSFERS, Category.INCOME, Category.OTHER)
        val builtIn = listOf(
            CategoryInfo(Category.FOOD, "Eating out", "food"),
            CategoryInfo(Category.GROCERIES, "Groceries", "groceries"),
            CategoryInfo(Category.TRANSPORT, "Transport", "transport"),
            CategoryInfo(Category.SHOPPING, "Shopping", "shopping"),
            CategoryInfo(Category.BILLS, "Bills", "bills"),
            CategoryInfo(Category.ENTERTAINMENT, "Entertainment", "entertainment"),
            CategoryInfo(Category.SOFTWARE, "Apps & software", "software"),
            CategoryInfo(Category.HEALTH, "Health", "health"),
            CategoryInfo(Category.TRAVEL, "Travel", "travel"),
            CategoryInfo(Category.EDUCATION, "Education", "education"),
            CategoryInfo(Category.CASH, "Cash", "cash"),
            CategoryInfo(Category.TRANSFERS, "Transfers", "transfers"),
            CategoryInfo(Category.INCOME, "Money in", "income"),
            CategoryInfo(Category.OTHER, "Other", "other"),
        )
        /** Icons offered for the user's own categories. */
        val icons = listOf(
            "key", "family", "pets", "baby", "gift", "sport", "clothes", "beauty", "repairs", "garden", "giving", "work",
            "fuel", "bus", "phone", "furniture", "music", "books", "savings", "coffee", "bank", "card", "travel", "tag",
        )
    }
}
