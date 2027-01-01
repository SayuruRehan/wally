package io.github.sayururehan.wally.data

import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.SplitBy
import io.github.sayururehan.wally.core.TxnType
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** What a backup holds, as JSON. [BackupFiles] writes it to a file, locked with a password unless the user says otherwise. */
object Backup {
    class Data(
        val txns: List<Txn>, val rules: List<VendorRule>, val reviews: List<Review>, val seen: List<SeenSms>,
        val monthly: List<MonthlyEntry>, val incomes: List<Income>, val goals: List<Goal>, val limits: List<CategoryLimit>,
        val categories: List<CategoryRow>, val leaveOuts: List<LeaveOut>, val startDay: Int?, val splits: List<Split> = emptyList(),
    )
    /** A group of shared expenses. Ids are places in the lists of this file: of people in [people], and of payments in [Data.txns]. */
    data class Split(val group: SplitGroup, val people: List<SplitPerson>, val shared: List<Pair<SplitExpense, List<SplitPart>>>)
    class InvalidBackup(message: String) : Exception(message)

    private const val FORMAT = 5

    fun write(d: Data): String = JSONObject().apply {
        put("app", "wally")
        put("format", FORMAT)
        put("transactions", d.txns.toJson { t ->
            put("type", t.type.name); put("amountMinor", t.amountMinor); put("currency", t.currency)
            put("lkrMinor", t.lkrMinor ?: JSONObject.NULL); put("merchant", t.merchant); put("merchantKey", t.merchantKey)
            put("category", t.category.id); put("occurredAt", t.occurredAt); put("account", t.account ?: JSONObject.NULL)
            put("bank", t.bank ?: JSONObject.NULL); put("note", t.note); put("excluded", t.excluded)
            put("lkrEstimated", t.lkrEstimated); put("shareMinor", t.shareMinor ?: JSONObject.NULL)
        })
        put("vendorRules", d.rules.toJson { r -> put("merchantKey", r.merchantKey); put("name", r.name); put("category", r.category.id) })
        put("review", d.reviews.toJson { r -> put("sender", r.sender); put("body", r.body); put("sentAt", r.sentAt) })
        put("seen", d.seen.toJson { s -> put("hash", s.hash); put("sentAt", s.sentAt) })
        put("monthly", d.monthly.toJson { m ->
            put("merchantKey", m.merchantKey); put("name", m.name); put("category", m.category.id); put("currency", m.currency)
            put("amountMinor", m.amountMinor); put("day", m.day); put("hidden", m.hidden)
        })
        put("income", d.incomes.toJson { i -> put("month", i.month); put("once", i.once); put("amountMinor", i.amountMinor) })
        put("goals", d.goals.toJson { g ->
            put("month", g.month); put("percent", g.percent ?: JSONObject.NULL); put("amountMinor", g.amountMinor ?: JSONObject.NULL)
        })
        put("limits", d.limits.toJson { l -> put("category", l.category.id); put("amountMinor", l.amountMinor) })
        put("categories", d.categories.toJson { c -> put("id", c.category.id); put("label", c.label); put("icon", c.icon); put("hidden", c.hidden) })
        put("leaveOut", d.leaveOuts.toJson { l -> put("key", l.key); put("leaveOut", l.leaveOut) })
        put("groups", d.splits.toJson { s ->
            put("name", s.group.name); put("simplify", s.group.simplify); put("createdAt", s.group.createdAt)
            put("people", s.people.toJson { p -> put("name", p.name); put("me", p.isMe) })
            put("expenses", s.shared.toJson { (e, parts) ->
                put("title", e.title); put("amountMinor", e.amountMinor); put("occurredAt", e.occurredAt); put("category", e.category.id); put("method", e.method.name)
                put("settlement", e.settlement); put("transaction", e.txnId ?: JSONObject.NULL); put("ownTransaction", e.ownTxn)
                put("parts", parts.toJson { p -> put("person", p.person); put("paidMinor", p.paidMinor); put("owedMinor", p.owedMinor); put("weight", p.weight) })
            })
        })
        d.startDay?.let { put("startDay", it) }
    }.toString(1)

    fun read(text: String): Data = try {
        val o = JSONObject(text)
        if (o.optString("app") != "wally") throw InvalidBackup("This isn't a Wally backup file.")
        if (o.getInt("format") > FORMAT) throw InvalidBackup("This backup is from a newer version of Wally. Update the app first.")
        Data(
            txns = o.getJSONArray("transactions").map { t ->
                Txn(
                    type = TxnType.valueOf(t.getString("type")), amountMinor = t.getLong("amountMinor"), currency = t.getString("currency"),
                    lkrMinor = if (t.isNull("lkrMinor")) null else t.getLong("lkrMinor"),
                    merchant = t.getString("merchant"), merchantKey = t.getString("merchantKey"), category = Category(t.getString("category")),
                    occurredAt = t.getLong("occurredAt"), account = t.text("account"), bank = t.text("bank"),
                    note = t.getString("note"), excluded = t.getBoolean("excluded"),
                    lkrEstimated = t.optBoolean("lkrEstimated"), shareMinor = if (t.isNull("shareMinor")) null else t.getLong("shareMinor"),
                )
            },
            rules = o.getJSONArray("vendorRules").map { VendorRule(it.getString("merchantKey"), it.getString("name"), Category(it.getString("category"))) },
            reviews = o.getJSONArray("review").map { Review(sender = it.getString("sender"), body = it.getString("body"), sentAt = it.getLong("sentAt")) },
            seen = o.getJSONArray("seen").map { SeenSms(it.getString("hash"), it.getLong("sentAt")) },
            monthly = o.optJSONArray("monthly")?.map { // Added in format 2.
                MonthlyEntry(
                    it.getString("merchantKey"), it.getString("name"), Category(it.getString("category")), it.getString("currency"),
                    it.getLong("amountMinor"), it.getInt("day"), it.getBoolean("hidden"),
                )
            }.orEmpty(),
            // Added in format 3.
            incomes = o.optJSONArray("income")?.map { Income(it.getString("month"), it.getBoolean("once"), it.getLong("amountMinor")) }.orEmpty(),
            goals = o.optJSONArray("goals")?.map { g ->
                Goal(g.getString("month"), if (g.isNull("percent")) null else g.getDouble("percent"), if (g.isNull("amountMinor")) null else g.getLong("amountMinor"))
            }.orEmpty(),
            limits = o.optJSONArray("limits")?.map { CategoryLimit(Category(it.getString("category")), it.getLong("amountMinor")) }.orEmpty(),
            // Added in format 4.
            categories = o.optJSONArray("categories")?.map { CategoryRow(Category(it.getString("id")), it.getString("label"), it.getString("icon"), it.getBoolean("hidden")) }.orEmpty(),
            leaveOuts = o.optJSONArray("leaveOut")?.map { LeaveOut(it.getString("key"), it.getBoolean("leaveOut")) }.orEmpty(),
            startDay = o.optInt("startDay").takeIf { it in 1..31 },
            // Added in format 5.
            splits = o.optJSONArray("groups")?.map { g ->
                Split(
                    SplitGroup(name = g.getString("name"), simplify = g.getBoolean("simplify"), createdAt = g.getLong("createdAt")),
                    g.getJSONArray("people").map { SplitPerson(groupId = 0, name = it.getString("name"), isMe = it.getBoolean("me")) },
                    g.getJSONArray("expenses").map { e ->
                        SplitExpense(
                            groupId = 0, title = e.getString("title"), amountMinor = e.getLong("amountMinor"), occurredAt = e.getLong("occurredAt"),
                            category = Category(e.getString("category")), method = SplitBy.valueOf(e.getString("method")), settlement = e.getBoolean("settlement"),
                            txnId = if (e.isNull("transaction")) null else e.getLong("transaction"), ownTxn = e.getBoolean("ownTransaction"),
                        ) to e.getJSONArray("parts").map { SplitPart(0, it.getLong("person"), it.getLong("paidMinor"), it.getLong("owedMinor"), it.getLong("weight")) }
                    },
                )
            }.orEmpty(),
        )
    } catch (_: JSONException) {
        throw InvalidBackup("This file is damaged or isn't a Wally backup.")
    } catch (_: IllegalArgumentException) {
        throw InvalidBackup("This file is damaged or isn't a Wally backup.")
    }

    private fun JSONObject.text(key: String) = if (isNull(key)) null else getString(key)
    private fun <T> List<T>.toJson(fill: JSONObject.(T) -> Unit) = JSONArray().also { a -> forEach { a.put(JSONObject().apply { fill(it) }) } }
    private fun <T> JSONArray.map(f: (JSONObject) -> T): List<T> = List(length()) { f(getJSONObject(it)) }
}
