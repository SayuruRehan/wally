package io.github.sayururehan.wally

import android.app.Application
import io.github.sayururehan.wally.data.BackupFiles
import io.github.sayururehan.wally.data.Repository
import io.github.sayururehan.wally.data.Settings
import io.github.sayururehan.wally.data.WallyDb
import io.github.sayururehan.wally.sms.InboxCheck
import io.github.sayururehan.wally.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class WallyApp : Application() {
    val settings by lazy { Settings(this) }
    val repository by lazy { Repository(this, WallyDb.open(this), settings) }
    val limitAlerts by lazy { LimitAlerts(this, repository, settings) }
    val paymentAlerts by lazy { PaymentAlerts(this, repository, settings) }
    private val news by lazy { News(this, repository, settings) }
    val backupFiles by lazy { BackupFiles(this, repository, settings) }
    val updater by lazy { Updater(this) }
    /** For work that should finish even if the screen that started it is gone. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        InboxCheck.plan(this)
    }

    /** What Wally does while it is closed: after a new bank message, and every so often. */
    suspend fun catchUp(scan: Boolean) {
        if (scan) repository.scanInbox()
        limitAlerts.check(notify = true)
        paymentAlerts.check(notify = true)
        news.check()
        HomeWidget.update(this)
        backupFiles.saveWeekly()
    }
}
