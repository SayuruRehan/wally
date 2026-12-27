package io.github.sayururehan.wally.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony.Sms
import androidx.room.withTransaction
import io.github.sayururehan.wally.core.Banks
import io.github.sayururehan.wally.core.Merchants
import io.github.sayururehan.wally.core.ParseResult
import io.github.sayururehan.wally.core.ParsedTxn
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class Repository(private val context: Context, private val db: WallyDb, private val settings: Settings) {
    private val dao = db.dao()
    private val writing = Mutex()

    val txns = dao.txns()
    val reviews = dao.reviews()

    fun canReadSms() = listOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
        .all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /** Records one message. Safe to call more than once with the same message. */
    suspend fun handleSms(sender: String, body: String, sentAt: Long) = writing.withLock {
        db.withTransaction { store(sender, body, sentAt) }
    }

    private suspend fun store(sender: String, body: String, sentAt: Long) {
        val bank = Banks.forSender(sender) ?: return
        val result = bank.parse(body)
        if (result == ParseResult.Ignored) return
        val hash = fingerprint(sender, body)
        if (dao.seen(hash, sentAt - SAME_MESSAGE_MS, sentAt + SAME_MESSAGE_MS)) return
        dao.insert(SeenSms(hash, sentAt))
        when (result) {
            is ParseResult.Transaction -> dao.insert(toTxn(result.txn, bank.bankName, sentAt))
            else -> dao.insert(Review(sender = sender, body = body, sentAt = sentAt))
        }
    }

    private suspend fun toTxn(p: ParsedTxn, bank: String, sentAt: Long): Txn {
        val guess = Merchants.identify(p.rawMerchant, p.type)
        val rule = dao.rule(guess.key)
        return Txn(
            type = p.type, amountMinor = p.amountMinor, currency = p.currency, lkrMinor = p.lkrMinor,
            merchant = rule?.name ?: guess.name, merchantKey = guess.key, category = rule?.category ?: guess.category,
            occurredAt = p.occurredAt ?: sentAt, account = p.account, bank = bank,
        )
    }

    /** Reads bank messages that arrived since the last scan, or the whole inbox the first time. */
    suspend fun scanInbox() = withContext(Dispatchers.IO) {
        if (!canReadSms()) return@withContext
        // Look back a little further than needed, as duplicates are skipped anyway.
        val since = (settings.scannedTo - 2 * DAY_MS).coerceAtLeast(0)
        var newest = settings.scannedTo
        val senders = Banks.all.joinToString(" OR ") { "${Sms.ADDRESS} LIKE ?" }
        val args = Banks.all.map { it.senderLike } + since.toString()
        val found = mutableListOf<Triple<String, String, Long>>()
        context.contentResolver.query(
            Sms.Inbox.CONTENT_URI, arrayOf(Sms.ADDRESS, Sms.BODY, Sms.DATE, Sms.DATE_SENT),
            "($senders) AND ${Sms.DATE} >= ?", args.toTypedArray(), "${Sms.DATE} ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                val sender = c.getString(0) ?: continue
                val body = c.getString(1) ?: continue
                val arrived = c.getLong(2)
                val sent = c.getLong(3).takeIf { it > 0 } ?: arrived
                newest = maxOf(newest, arrived)
                found += Triple(sender, body, sent)
            }
        }
        writing.withLock { db.withTransaction { found.forEach { (s, b, t) -> store(s, b, t) } } }
        settings.scannedTo = newest
    }

    /** Tries waiting messages again, because an update may have taught the parser their format. */
    suspend fun retryReviews() = writing.withLock {
        db.withTransaction {
            dao.allReviews().forEach { r ->
                val bank = Banks.forSender(r.sender) ?: return@forEach
                when (val result = bank.parse(r.body)) {
                    is ParseResult.Transaction -> { dao.insert(toTxn(result.txn, bank.bankName, r.sentAt)); dao.deleteReview(r.id) }
                    ParseResult.Ignored -> dao.deleteReview(r.id)
                    ParseResult.Unrecognised -> Unit
                }
            }
        }
    }

    /**
     * Saves an edited or new entry. Changing the vendor name or category of a bank entry applies to
     * every entry from that vendor when [forVendor] is set.
     */
    suspend fun save(t: Txn, forVendor: Boolean, resolves: Review? = null) = writing.withLock {
        db.withTransaction {
            if (t.id == 0L) dao.insert(t) else dao.update(t)
            if (forVendor) {
                dao.upsert(VendorRule(t.merchantKey, t.merchant, t.category))
                dao.applyRule(t.merchantKey, t.merchant, t.category)
            }
            resolves?.let { dao.deleteReview(it.id) }
        }
    }

    suspend fun delete(t: Txn) = dao.deleteTxn(t.id)
    suspend fun dismiss(r: Review) = dao.deleteReview(r.id)

    suspend fun export(): String = Backup.write(db.withTransaction {
        Backup.Data(dao.allTxns(), dao.allRules(), dao.allReviews(), dao.allSeen())
    })

    /** Replaces everything. The file is read completely first, so a bad file changes nothing. */
    suspend fun restore(json: String): Int {
        val data = Backup.read(json)
        writing.withLock {
            db.withTransaction {
                dao.clearTxns(); dao.clearRules(); dao.clearReviews(); dao.clearSeen()
                dao.insertAll(data.txns); dao.upsertRules(data.rules); dao.insertReviews(data.reviews); dao.insertSeen(data.seen)
            }
        }
        settings.scannedTo = 0 // Pick up messages that are newer than the backup.
        return data.txns.size
    }

    private fun fingerprint(sender: String, body: String): String =
        MessageDigest.getInstance("SHA-256").digest("${sender.uppercase()}\n${body.trim()}".toByteArray())
            .take(16).joinToString("") { "%02x".format(it) }

    private companion object {
        const val SAME_MESSAGE_MS = 2 * 60_000L
        const val DAY_MS = 86_400_000L
    }
}
