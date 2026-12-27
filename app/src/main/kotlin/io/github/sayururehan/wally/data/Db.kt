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
import androidx.room.Update
import androidx.room.Upsert
import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.GoalEntry
import io.github.sayururehan.wally.core.IncomeEntry
import io.github.sayururehan.wally.core.MonthlyChoice
import io.github.sayururehan.wally.core.Spend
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
    val account: String?,
    /** Null for entries added by hand. */
    val bank: String?,
    val note: String = "",
    override val excluded: Boolean = false,
    /** True if [lkrMinor] was worked out from an exchange rate, not given by the bank or the user. */
    @ColumnInfo(defaultValue = "0") val lkrEstimated: Boolean = false,
) : Spend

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

@Dao
interface WallyDao {
    @Query("SELECT * FROM txn ORDER BY occurredAt DESC, id DESC") fun txns(): Flow<List<Txn>>
    @Query("SELECT * FROM txn") suspend fun allTxns(): List<Txn>
    @Insert suspend fun insert(t: Txn): Long
    @Insert suspend fun insertAll(t: List<Txn>)
    @Update suspend fun update(t: Txn)
    @Query("DELETE FROM txn WHERE id = :id") suspend fun deleteTxn(id: Long)
    @Query("UPDATE txn SET merchant = :name, category = :category WHERE merchantKey = :key")
    suspend fun applyRule(key: String, name: String, category: Category)

    @Query("SELECT * FROM txn WHERE type = 'TRANSFER_OUT' AND amountMinor = :amount AND currency = :currency AND occurredAt BETWEEN :from AND :to")
    suspend fun transfers(amount: Long, currency: String, from: Long, to: Long): List<Txn>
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
        Income::class, Goal::class, CategoryLimit::class,
    ],
    version = 3, exportSchema = true, autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
abstract class WallyDb : RoomDatabase() {
    abstract fun dao(): WallyDao

    companion object {
        fun open(context: Context): WallyDb =
            Room.databaseBuilder(context, WallyDb::class.java, "wally.db").build()
    }
}
