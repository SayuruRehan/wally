package io.github.sayururehan.wally.data

import android.content.Context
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
import io.github.sayururehan.wally.core.Spend
import io.github.sayururehan.wally.core.TxnType
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "txn", indices = [Index("occurredAt"), Index("merchantKey")])
data class Txn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    override val type: TxnType,
    override val amountMinor: Long,
    override val currency: String,
    override val lkrMinor: Long?,
    override val merchant: String,
    /** Vendor as first read from the SMS. Stays the same if the user renames it, so rules keep matching. */
    val merchantKey: String,
    override val category: Category,
    override val occurredAt: Long,
    val account: String?,
    /** Null for entries added by hand. */
    val bank: String?,
    val note: String = "",
    override val excluded: Boolean = false,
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

    @Upsert suspend fun upsert(r: VendorRule)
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
@Database(entities = [Txn::class, VendorRule::class, Review::class, SeenSms::class], version = 1, exportSchema = true)
abstract class WallyDb : RoomDatabase() {
    abstract fun dao(): WallyDao

    companion object {
        fun open(context: Context): WallyDb =
            Room.databaseBuilder(context, WallyDb::class.java, "wally.db").build()
    }
}
