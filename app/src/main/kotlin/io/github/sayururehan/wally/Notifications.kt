package io.github.sayururehan.wally

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import io.github.sayururehan.wally.core.Alert
import io.github.sayururehan.wally.data.Repository
import io.github.sayururehan.wally.data.Settings

object Notifications {
    enum class Channel(val id: String, val label: String) {
        LIMITS("limits", "Category limits"), PAYMENTS("payments", "Unusual payments"),
        BILLS("bills", "Bills nearly due"), SUMMARY("summary", "Monthly summary")
    }

    fun allowed(context: Context) = Build.VERSION.SDK_INT < 33 ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun show(context: Context, channel: Channel, id: Int, title: String, text: String, opens: Open? = null) {
        if (!allowed(context)) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(channel.id, channel.label, NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 0, MainActivity.intent(context, opens), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(
            channel.id, id,
            Notification.Builder(context, channel.id)
                .setSmallIcon(R.drawable.ic_notification).setContentTitle(title).setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setVisibility(Notification.VISIBILITY_PRIVATE) // Hides amounts on a locked screen.
                .setContentIntent(open).setAutoCancel(true).build(),
        )
    }
}

/** Tells the user once about each payment that deserves a second look. */
class PaymentAlerts(private val context: Context, private val repository: Repository, private val settings: Settings) {

    /** With [notify] off, current alerts are only marked as known, because the user can see them on Home. */
    suspend fun check(notify: Boolean) {
        val alerts = if (settings.prefs.value.paymentAlerts) repository.alerts() else emptyList()
        val known = settings.announced
        if (notify) alerts.filter { it.id !in known && fresh(it) }.forEach {
            Notifications.show(context, Notifications.Channel.PAYMENTS, it.id.hashCode(), it.title, it.detail)
        }
        settings.announced = alerts.map { it.id }.toSet()
    }

    private fun fresh(a: Alert) = a.txn.occurredAt > System.currentTimeMillis() - 86_400_000L
}
