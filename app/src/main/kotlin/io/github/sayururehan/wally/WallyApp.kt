package io.github.sayururehan.wally

import android.app.Application
import io.github.sayururehan.wally.data.BackupFiles
import io.github.sayururehan.wally.data.Repository
import io.github.sayururehan.wally.data.Settings
import io.github.sayururehan.wally.data.WallyDb
import io.github.sayururehan.wally.update.Updater

class WallyApp : Application() {
    val settings by lazy { Settings(this) }
    val repository by lazy { Repository(this, WallyDb.open(this), settings) }
    val limitAlerts by lazy { LimitAlerts(this, repository, settings) }
    val paymentAlerts by lazy { PaymentAlerts(this, repository, settings) }
    val backupFiles by lazy { BackupFiles(this, repository, settings) }
    val updater by lazy { Updater(this) }
}
