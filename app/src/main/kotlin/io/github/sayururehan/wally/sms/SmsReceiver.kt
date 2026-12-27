package io.github.sayururehan.wally.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import io.github.sayururehan.wally.WallyApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Android starts this for each incoming SMS, even when the app is closed. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent)?.filterNotNull().orEmpty()
        val sender = parts.firstOrNull()?.displayOriginatingAddress ?: return
        val body = parts.joinToString("") { it.displayMessageBody.orEmpty() }
        val wally = context.applicationContext as WallyApp
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repeated = wally.repository.handleSms(sender, body, parts.first().timestampMillis)
                if (repeated) {
                    // The same text again is either one SMS delivered twice or a second charge. The inbox tells which.
                    delay(4_000) // Gives the messaging app time to store it.
                    wally.repository.scanInbox()
                }
                wally.limitAlerts.check(notify = true)
                wally.paymentAlerts.check(notify = true)
                wally.backupFiles.saveWeekly()
            } finally {
                pending.finish()
            }
        }
    }
}
