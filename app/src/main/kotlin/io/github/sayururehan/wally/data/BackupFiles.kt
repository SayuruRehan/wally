package io.github.sayururehan.wally.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import io.github.sayururehan.wally.core.SealedFile
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Reads and writes backup files, and keeps the weekly ones. */
class BackupFiles(private val context: Context, private val repository: Repository, private val settings: Settings) {
    private val resolver get() = context.contentResolver
    private val weekly = Mutex()

    /** Without a [key] the file is plain JSON. */
    suspend fun save(to: Uri, key: SealedFile.Key?) = withContext(Dispatchers.IO) {
        val text = repository.export()
        write(to, key?.let { SealedFile.seal(text, it) } ?: text.toByteArray())
        settings.saveBackupState(settings.backup.value.copy(savedAt = System.currentTimeMillis()))
    }

    suspend fun read(from: Uri): ByteArray = withContext(Dispatchers.IO) { files { (resolver.openInputStream(from) ?: throw IOException()).use { it.readBytes() } } }

    /**
     * Saves a backup to the chosen folder if the last one there is a week old. Runs when the app is opened
     * and when a bank message arrives. With neither there is nothing new to save, so no timer is needed.
     */
    suspend fun saveWeekly(now: Long = System.currentTimeMillis()): Unit = withContext(Dispatchers.IO) {
        weekly.withLock {
            val state = settings.backup.value
            val key = settings.backupKey ?: return@withLock
            val folder = state.folder?.let(Uri::parse) ?: return@withLock
            if (now - state.weeklyAt < WEEK_MS && now >= state.weeklyAt) return@withLock
            try {
                val file = SealedFile.seal(repository.export(), key)
                files { saveTo(folder, file) }
                settings.saveBackupState(settings.backup.value.copy(savedAt = now, weeklyAt = now, failed = false))
            } catch (_: IOException) { // Such as a folder that was deleted, or a full phone. Tried again next time.
                settings.saveBackupState(settings.backup.value.copy(failed = true))
            }
        }
    }

    private fun saveTo(folder: Uri, file: ByteArray) {
        val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        val name = "wally-weekly-${LocalDate.now()}.wally"
        val before = list(folder)
        val target = before[name] ?: DocumentsContract.createDocument(resolver, parent, "application/octet-stream", name) ?: throw IOException()
        write(target, file)
        // Only now that the new one is safe, let go of the oldest.
        (before - name).toSortedMap(reverseOrder()).values.drop(KEEP - 1).forEach { DocumentsContract.deleteDocument(resolver, it) }
    }

    /** The weekly backups in the folder. Nothing else there is ever touched. */
    private fun list(folder: Uri): Map<String, Uri> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        val found = mutableMapOf<String, Uri>()
        (resolver.query(children, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME), null, null, null) ?: throw IOException()).use { c ->
            while (c.moveToNext()) c.getString(1)?.takeIf(WEEKLY_NAME::matches)?.let { found[it] = DocumentsContract.buildDocumentUriUsingTree(folder, c.getString(0)) }
        }
        return found
    }

    private fun write(to: Uri, bytes: ByteArray) = files { (resolver.openOutputStream(to, "wt") ?: throw IOException()).use { it.write(bytes) } }

    /** Storage apps report trouble in many ways. To Wally they all mean that the file couldn't be reached. */
    private fun <T> files(block: () -> T): T = try { block() } catch (e: RuntimeException) { throw IOException(e) }

    private companion object {
        const val WEEK_MS = 7 * 86_400_000L
        const val KEEP = 4
        val WEEKLY_NAME = Regex("""wally-weekly-\d{4}-\d{2}-\d{2}\.wally""")
    }
}
