package io.github.sayururehan.wally.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import androidx.room.Upsert
import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.CategoryChoice
import io.github.sayururehan.wally.core.GoalEntry
import io.github.sayururehan.wally.core.IncomeEntry
import io.github.sayururehan.wally.core.MonthlyChoice
import io.github.sayururehan.wally.core.Part
import io.github.sayururehan.wally.core.Recorded
import io.github.sayururehan.wally.core.SplitBy
import io.github.sayururehan.wally.core.TxnType
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "txn", indices = [Index("occurredAt"), Index("merchantKey")])
data class Txn(
    @PrimaryKey(autoGenerate = true) override val id: Long = 0,
    override val type: TxnType,
    override val amountMinor: Long,
    override val currency: String,
    override val lkrMinor: Long?,
    override val merchant: String,
    /** Vendor as first read from the SMS. Stays the same if the user renames it, so rules keep matching. */
    override val merchantKey: String,
    override val category: Category,
    override val occurredAt: Long,
    override val account: String?,
    /** Null for entries added by hand. */
    override val bank: String?,
    val note: String = "",
    override val excluded: Boolean = false,
    /** True if [lkrMinor] was worked out from an exchange rate, not given by the bank or the user. */
    @ColumnInfo(defaultValue = "0") val lkrEstimated: Boolean = false,
    override val shareMinor: Long? = null,
) : Recorded

/** The user's choice for a vendor. Wins over the built-in guess. */
@Entity(tableName = "vendor_rule")
data class VendorRule(@PrimaryKey val merchantKey: String, val name: String, val category: Category)

/** A bank message that mentions money but couldn't be read. The only place SMS text is kept. */
@Entity(tableName = "review")
data class Review(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sender: String,
    val body: String,
    val sentAt: Long,
)

/** Fingerprints of handled messages, so none is recorded twice or returns after being deleted. */
@Entity(tableName = "seen_sms", primaryKeys = ["hash", "sentAt"])
data class SeenSms(val hash: String, val sentAt: Long)

/** Rupees for one unit of a currency on a day (such as 2026-11-09). Zero means no rate exists for that day. */
@Entity(tableName = "rate", primaryKeys = ["day", "currency"])
data class Rate(val day: String, val currency: String, val lkrPerUnit: Double)

@Entity(tableName = "monthly")
data class MonthlyEntry(
    @PrimaryKey override val merchantKey: String,
    override val name: String,
    override val category: Category,
    override val currency: String,
    override val amountMinor: Long,
    override val day: Int,
    override val hidden: Boolean,
) : MonthlyChoice

/** Months are named by the calendar month they start in, such as 2026-12. */
@Entity(tableName = "income", primaryKeys = ["month", "once"])
data class Income(override val month: String, override val once: Boolean, override val amountMinor: Long) : IncomeEntry

@Entity(tableName = "goal")
data class Goal(@PrimaryKey override val month: String, override val percent: Double?, override val amountMinor: Long?) : GoalEntry

@Entity(tableName = "category_limit")
data class CategoryLimit(@PrimaryKey val category: Category, val amountMinor: Long)

/** A built-in category the user has renamed or hidden, or one of their own. */
@Entity(tableName = "category")
data class CategoryRow(
    @PrimaryKey override val category: Category, override val label: String, override val icon: String, override val hidden: Boolean,
) : CategoryChoice

/**
 * The user's answer to whether payments to a vendor stay out of their spending. [key] is the vendor's key,
 * or a single payment (see CardBill.answerKeys).
 */
@Entity(tableName = "leave_out")
data class LeaveOut(@PrimaryKey val key: String, val leaveOut: Boolean)

/** People who share expenses, such as a trip or a flat. */
@Entity(tableName = "split_group")
data class SplitGroup(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String,
    /** True to settle with as few payments as possible, even between people who never shared an expense. */
    val simplify: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "split_person", indices = [Index("groupId")])
data class SplitPerson(@PrimaryKey(autoGenerate = true) val id: Long = 0, val groupId: Long, val name: String, val isMe: Boolean = false)

/** A shared expense, or ([settlement]) money one person gave another. Always in rupees. */
@Entity(tableName = "split_expense", indices = [Index("groupId"), Index("txnId")])
data class SplitExpense(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val groupId: Long, val title: String, val amountMinor: Long, val occurredAt: Long,
    val category: Category, val method: SplitBy = SplitBy.EQUAL, val settlement: Boolean = false,
    /** The entry among the user's payments that stands for this. It may have been deleted since. */
    val txnId: Long? = null,
    /** True if Wally added that entry for this expense, false if it was there before. */
    val ownTxn: Boolean = false,
)

@Entity(tableName = "split_part", primaryKeys = ["expenseId", "person"])
data class SplitPart(
    val expenseId: Long, override val person: Long, override val paidMinor: Long, override val owedMinor: Long,
    /** What the user typed for this person, see Splits.divide. */
    val weight: Long,
) : Part

/** A category is stored as its id. */
class Converters {
    @TypeConverter fun toId(c: Category): String = c.id
    @TypeConverter fun toCategory(id: String): Category = Category(id)
}

@Dao
interface WallyDao {
    @Query("SELECT * FROM txn ORDER BY occurredAt DESC, id DESC") fun txns(): Flow<List<Txn>>
    @Query("SELECT * FROM txn") suspend fun allTxns(): List<Txn>
    @Query("SELECT * FROM txn WHERE id = :id") suspend fun txn(id: Long): Txn?
    @Insert suspend fun insert(t: Txn): Long
    @Insert suspend fun insertAll(t: List<Txn>): List<Long>
    @Update suspend fun update(t: Txn)
    @Upsert suspend fun upsertTxns(t: List<Txn>)
    @Query("DELETE FROM txn WHERE id IN (:ids)") suspend fun deleteTxns(ids: List<Long>)
    @Query("UPDATE txn SET category = :category WHERE id IN (:ids)") suspend fun setCategory(ids: List<Long>, category: Category)
    @Query("UPDATE txn SET excluded = :excluded WHERE id IN (:ids)") suspend fun setExcluded(ids: List<Long>, excluded: Boolean)
    @Query("UPDATE txn SET excluded = :excluded WHERE merchantKey = :key AND type IN ('PURCHASE', 'TRANSFER_OUT', 'REFUND')")
    suspend fun setVendorExcluded(key: String, excluded: Boolean)
    /** Before 0.6, money received on a credit card counted as income. */
    @Query("UPDATE txn SET excluded = 1 WHERE type = 'CREDIT' AND merchantKey = :key") suspend fun leaveOutReceived(key: String)
    @Query("UPDATE txn SET merchant = :name, category = :category WHERE merchantKey = :key")
    suspend fun applyRule(key: String, name: String, category: Category)

    @Query("SELECT * FROM txn WHERE occurredAt BETWEEN :from AND :to") suspend fun between(from: Long, to: Long): List<Txn>
    @Query("SELECT * FROM txn WHERE currency != 'LKR' AND type != 'DECLINED' AND (lkrMinor IS NULL OR lkrEstimated)")
    suspend fun unconverted(): List<Txn>
    /** Leaves the row alone if the user has typed in the real amount in the meantime. */
    @Query("UPDATE txn SET lkrMinor = :lkr, lkrEstimated = 1 WHERE id = :id AND amountMinor = :amount AND (lkrMinor IS NULL OR lkrEstimated)")
    suspend fun setEstimate(id: Long, amount: Long, lkr: Long)
    @Query("UPDATE txn SET lkrMinor = NULL, lkrEstimated = 0 WHERE lkrEstimated") suspend fun clearEstimates()
    @Query("UPDATE txn SET merchantKey = :to WHERE merchantKey = :from") suspend fun rekey(from: String, to: String)
    @Query("SELECT * FROM rate WHERE day = :day AND currency = :currency") suspend fun rate(day: String, currency: String): Rate?
    @Upsert suspend fun upsert(r: Rate)

    @Query("SELECT * FROM income") fun incomes(): Flow<List<Income>>
    @Query("SELECT * FROM income") suspend fun allIncomes(): List<Income>
    @Upsert suspend fun upsert(i: Income)
    @Upsert suspend fun upsertIncomes(i: List<Income>)
    @Query("DELETE FROM income WHERE month = :month AND once") suspend fun deleteOnce(month: String)
    @Query("DELETE FROM income") suspend fun clearIncomes()
    @Query("SELECT * FROM goal") fun goals(): Flow<List<Goal>>
    @Query("SELECT * FROM goal") suspend fun allGoals(): List<Goal>
    @Upsert suspend fun upsert(g: Goal)
    @Upsert suspend fun upsertGoals(g: List<Goal>)
    @Query("DELETE FROM goal") suspend fun clearGoals()
    @Query("SELECT * FROM category_limit") fun limits(): Flow<List<CategoryLimit>>
    @Query("SELECT * FROM category_limit") suspend fun allLimits(): List<CategoryLimit>
    @Upsert suspend fun upsert(l: CategoryLimit)
    @Upsert suspend fun upsertLimits(l: List<CategoryLimit>)
    @Query("DELETE FROM category_limit WHERE category = :c") suspend fun deleteLimit(c: Category)
    @Query("DELETE FROM category_limit") suspend fun clearLimits()

    @Query("SELECT * FROM category") fun categories(): Flow<List<CategoryRow>>
    @Query("SELECT * FROM category") suspend fun allCategories(): List<CategoryRow>
    @Upsert suspend fun upsert(c: CategoryRow)
    @Upsert suspend fun upsertCategories(c: List<CategoryRow>)
    @Query("DELETE FROM category WHERE category = :c") suspend fun deleteCategory(c: Category)
    @Query("DELETE FROM category") suspend fun clearCategories()
    @Query("UPDATE txn SET category = :to WHERE category = :from") suspend fun moveTxns(from: Category, to: Category)
    @Query("UPDATE vendor_rule SET category = :to WHERE category = :from") suspend fun moveRules(from: Category, to: Category)
    @Query("UPDATE monthly SET category = :to WHERE category = :from") suspend fun moveMonthly(from: Category, to: Category)

    @Query("SELECT * FROM leave_out") fun leaveOuts(): Flow<List<LeaveOut>>
    @Query("SELECT * FROM leave_out") suspend fun allLeaveOuts(): List<LeaveOut>
    @Query("SELECT leaveOut FROM leave_out WHERE `key` = :key") suspend fun leaveOut(key: String): Boolean?
    @Upsert suspend fun upsertLeaveOuts(l: List<LeaveOut>)
    @Query("DELETE FROM leave_out WHERE `key` IN (:keys)") suspend fun deleteLeaveOuts(keys: List<String>)
    @Query("DELETE FROM leave_out") suspend fun clearLeaveOuts()

    @Query("SELECT * FROM monthly") fun monthly(): Flow<List<MonthlyEntry>>
    @Query("SELECT * FROM monthly") suspend fun allMonthly(): List<MonthlyEntry>
    @Upsert suspend fun upsert(m: MonthlyEntry)
    @Upsert suspend fun upsertMonthly(m: List<MonthlyEntry>)
    @Query("DELETE FROM monthly WHERE merchantKey = :key") suspend fun deleteMonthly(key: String)
    @Query("DELETE FROM monthly") suspend fun clearMonthly()

    @Upsert suspend fun upsert(r: VendorRule)
    @Query("DELETE FROM vendor_rule WHERE merchantKey = :key") suspend fun deleteRule(key: String)
    @Upsert suspend fun upsertRules(r: List<VendorRule>)
    @Query("SELECT * FROM vendor_rule WHERE merchantKey = :key") suspend fun rule(key: String): VendorRule?
    @Query("SELECT * FROM vendor_rule") suspend fun allRules(): List<VendorRule>

    @Query("SELECT * FROM review ORDER BY sentAt DESC") fun reviews(): Flow<List<Review>>
    @Query("SELECT * FROM review") suspend fun allReviews(): List<Review>
    @Insert suspend fun insert(r: Review)
    @Insert suspend fun insertReviews(r: List<Review>)
    @Query("DELETE FROM review WHERE id = :id") suspend fun deleteReview(id: Long)

    @Query("SELECT EXISTS(SELECT 1 FROM seen_sms WHERE hash = :hash AND sentAt BETWEEN :from AND :to)")
    suspend fun seen(hash: String, from: Long, to: Long): Boolean
    @Query("SELECT sentAt FROM seen_sms WHERE hash = :hash AND sentAt BETWEEN :from AND :to")
    suspend fun seenTimes(hash: String, from: Long, to: Long): List<Long>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(s: SeenSms)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertSeen(s: List<SeenSms>)
    @Query("SELECT * FROM seen_sms") suspend fun allSeen(): List<SeenSms>

    @Query("SELECT * FROM split_group") fun groups(): Flow<List<SplitGroup>>
    @Query("SELECT * FROM split_person") fun people(): Flow<List<SplitPerson>>
    @Query("SELECT * FROM split_expense ORDER BY occurredAt DESC, id DESC") fun shared(): Flow<List<SplitExpense>>
    @Query("SELECT * FROM split_part") fun parts(): Flow<List<SplitPart>>
    @Query("SELECT * FROM split_group") suspend fun allGroups(): List<SplitGroup>
    @Query("SELECT * FROM split_person") suspend fun allPeople(): List<SplitPerson>
    @Query("SELECT * FROM split_expense") suspend fun allShared(): List<SplitExpense>
    @Query("SELECT * FROM split_part") suspend fun allParts(): List<SplitPart>
    @Query("SELECT * FROM split_person WHERE groupId = :group") suspend fun people(group: Long): List<SplitPerson>
    @Query("SELECT * FROM split_expense WHERE id = :id") suspend fun shared(id: Long): SplitExpense?
    @Insert suspend fun insert(g: SplitGroup): Long
    @Insert suspend fun insert(p: SplitPerson): Long
    @Insert suspend fun insert(e: SplitExpense): Long
    @Update suspend fun update(g: SplitGroup)
    @Update suspend fun update(p: SplitPerson)
    @Update suspend fun update(e: SplitExpense)
    @Insert suspend fun insertPeople(p: List<SplitPerson>)
    @Insert suspend fun insertShared(e: List<SplitExpense>)
    @Insert suspend fun insertParts(p: List<SplitPart>)
    @Query("DELETE FROM split_part WHERE expenseId = :id") suspend fun deleteParts(id: Long)
    @Query("DELETE FROM split_expense WHERE id = :id") suspend fun deleteShared(id: Long)
    @Query("DELETE FROM split_person WHERE id = :id") suspend fun deletePerson(id: Long)
    @Query("DELETE FROM split_group WHERE id = :id") suspend fun deleteGroup(id: Long)
    @Query("DELETE FROM split_group") suspend fun clearGroups()
    @Query("DELETE FROM split_person") suspend fun clearPeople()
    @Query("DELETE FROM split_expense") suspend fun clearShared()
    @Query("DELETE FROM split_part") suspend fun clearParts()

    @Query("DELETE FROM txn") suspend fun clearTxns()
    @Query("DELETE FROM vendor_rule") suspend fun clearRules()
    @Query("DELETE FROM review") suspend fun clearReviews()
    @Query("DELETE FROM seen_sms") suspend fun clearSeen()
}

// When a table changes, raise the version and add a Migration. Never allow destructive migration:
// an update must not lose data.
@Database(
    entities = [
        Txn::class, VendorRule::class, Review::class, SeenSms::class, Rate::class, MonthlyEntry::class,
        Income::class, Goal::class, CategoryLimit::class, CategoryRow::class, LeaveOut::class,
        SplitGroup::class, SplitPerson::class, SplitExpense::class, SplitPart::class,
    ],
    version = 5, exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5)],
)
@TypeConverters(Converters::class)
abstract class WallyDb : RoomDatabase() {
    abstract fun dao(): WallyDao

    companion object {
        fun open(context: Context): WallyDb =
            Room.databaseBuilder(context, WallyDb::class.java, "wally.db").build()
    }
}
