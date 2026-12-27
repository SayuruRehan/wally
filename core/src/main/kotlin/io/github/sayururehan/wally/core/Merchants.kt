package io.github.sayururehan.wally.core

enum class Category(val label: String) {
    FOOD("Eating out"),
    GROCERIES("Groceries"),
    TRANSPORT("Transport"),
    SHOPPING("Shopping"),
    BILLS("Bills"),
    ENTERTAINMENT("Entertainment"),
    HEALTH("Health"),
    TRAVEL("Travel"),
    EDUCATION("Education"),
    CASH("Cash"),
    TRANSFERS("Transfers"),
    INCOME("Money in"),
    OTHER("Other");

    companion object {
        fun of(name: String?): Category = entries.firstOrNull { it.name == name } ?: OTHER
    }
}

data class Merchant(val name: String, val category: Category) {
    /** Groups the same vendor across differently worded messages. */
    val key: String get() = keyOf(name)

    companion object {
        fun keyOf(name: String) = name.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "unknown" }
    }
}

/** Turns a bank's vendor text ("UBER   *EATS COLOMBO LK") into a name and a likely category. */
object Merchants {
    private class Brand(val name: String, val category: Category, pattern: String) {
        val regex = Regex(pattern, RegexOption.IGNORE_CASE)
    }

    // First match wins, so specific names come before general ones.
    private val brands = listOf(
        Brand("Uber Eats", Category.FOOD, """\buber\W*eats"""),
        Brand("Uber", Category.TRANSPORT, """\buber\b"""),
        Brand("PickMe Food", Category.FOOD, """\bpick\s?me\W*food"""),
        Brand("PickMe", Category.TRANSPORT, """\bpick\s?me\b"""),
        Brand("Mintpay", Category.SHOPPING, """\bmint\s?pay"""),
        Brand("Koko", Category.SHOPPING, """\bkoko\b|\bdaraz\s?koko"""),
        Brand("Keells", Category.GROCERIES, """\bkeells?\b"""),
        Brand("Cargills", Category.GROCERIES, """\bcargills?\b"""),
        Brand("Arpico", Category.GROCERIES, """\barpico"""),
        Brand("Glomark", Category.GROCERIES, """\bglomark"""),
        Brand("Laugfs", Category.GROCERIES, """\blaugfs\b"""),
        Brand("SPAR", Category.GROCERIES, """\bspar\b"""),
        Brand("Daraz", Category.SHOPPING, """\bdaraz"""),
        Brand("Kapruka", Category.SHOPPING, """\bkapruka"""),
        Brand("Odel", Category.SHOPPING, """\bodel\b"""),
        Brand("AliExpress", Category.SHOPPING, """\bali\s?express"""),
        Brand("Amazon", Category.SHOPPING, """\bamazon|\bamzn"""),
        Brand("Dialog", Category.BILLS, """\bdialog\b"""),
        Brand("SLT-Mobitel", Category.BILLS, """\bmobitel|\bslt\b"""),
        Brand("Hutch", Category.BILLS, """\bhutch\b"""),
        Brand("Airtel", Category.BILLS, """\bairtel"""),
        Brand("CEB", Category.BILLS, """\bceb\b|ceylon electricity"""),
        Brand("LECO", Category.BILLS, """\bleco\b"""),
        Brand("Water Board", Category.BILLS, """\bnwsdb\b|water board"""),
        Brand("Netflix", Category.ENTERTAINMENT, """\bnetflix"""),
        Brand("Spotify", Category.ENTERTAINMENT, """\bspotify"""),
        Brand("YouTube", Category.ENTERTAINMENT, """\byoutube"""),
        Brand("Steam", Category.ENTERTAINMENT, """\bsteam(?:games|powered)?\b"""),
        Brand("Scope Cinemas", Category.ENTERTAINMENT, """\bscope cinema"""),
        Brand("KFC", Category.FOOD, """\bkfc\b"""),
        Brand("McDonald's", Category.FOOD, """\bmc\s?donald"""),
        Brand("Pizza Hut", Category.FOOD, """\bpizza hut"""),
        Brand("Domino's", Category.FOOD, """\bdomino'?s"""),
        Brand("Burger King", Category.FOOD, """\bburger king"""),
        Brand("Barista", Category.FOOD, """\bbarista"""),
        Brand("Java Lounge", Category.FOOD, """\bjava lounge"""),
        Brand("Booking.com", Category.TRAVEL, """\bbooking\.com"""),
        Brand("Airbnb", Category.TRAVEL, """\bairbnb"""),
        Brand("SriLankan Airlines", Category.TRAVEL, """\bsri\s?lankan air"""),
        Brand("Healthguard", Category.HEALTH, """\bhealth\s?guard"""),
    )

    private val words = listOf(
        Category.FOOD to """restaurant|cafe|café|coffee|bakery|bakers|pizza|burger|kitchen|food|hotel & rest|juice|dine""",
        Category.GROCERIES to """super\s?market|supermart|grocer|food city|\bsuper\b""",
        Category.TRANSPORT to """\bfuel|filling station|petrol|\bioc\b|ceypetco|sinopec|\bcab\b|\btaxi|parking|railway|expressway""",
        Category.HEALTH to """pharmac|hospital|medical|clinic|dental|channell?ing|\blab""",
        Category.TRAVEL to """airline|airways|hotel|resort|\bvilla""",
        Category.EDUCATION to """school|college|university|institute|udemy|coursera|book\s?shop|bookstore""",
        Category.BILLS to """insurance|assurance|telecom|electricity|utility""",
        Category.ENTERTAINMENT to """cinema|theatre|\bgames?\b""",
        Category.SHOPPING to """fashion|clothing|textile|boutique|\bstore|\bmart\b|jewel|electronics|\bshop""",
    ).map { (c, p) -> c to Regex(p, RegexOption.IGNORE_CASE) }

    private val country = Regex("""[\s,]+(?:LK|LKA|SRI LANKA)$""", RegexOption.IGNORE_CASE)
    private val city = Regex("""[\s,]+(?:COLOMBO(?:\s*\d{1,2})?|KANDY|GALLE|NEGOMBO|DEHIWALA|NUGEGODA|RAJAGIRIYA|MAHARAGAMA)$""", RegexOption.IGNORE_CASE)
    private val refNumber = Regex("""\s+[#*]?\d{5,}$""")

    fun identify(raw: String, type: TxnType): Merchant {
        val name = clean(raw)
        when (type) {
            TxnType.WITHDRAWAL -> return Merchant(if (name == "ATM") name else "ATM $name", Category.CASH)
            TxnType.TRANSFER_OUT -> return Merchant(name, Category.TRANSFERS)
            TxnType.CREDIT -> return Merchant(name, Category.INCOME)
            else -> Unit
        }
        brands.firstOrNull { it.regex.containsMatchIn(raw) }?.let { return Merchant(it.name, it.category) }
        return Merchant(name, words.firstOrNull { it.second.containsMatchIn(raw) }?.first ?: Category.OTHER)
    }

    private fun clean(raw: String): String {
        val tidy = raw.replace(Regex("""[\s*_]+"""), " ").trim()
        val short = tidy.replace(country, "").replace(city, "").replace(refNumber, "").trim(' ', ',', '-', '.')
        val name = short.ifBlank { tidy }.ifBlank { "Unknown" }
        // Banks shout. Leave short words alone, since they are often initials.
        return name.split(" ").joinToString(" ") { w ->
            if (w.length > 3 && w.all { !it.isLetter() || it.isUpperCase() }) w.lowercase().replaceFirstChar(Char::uppercase) else w
        }
    }
}
