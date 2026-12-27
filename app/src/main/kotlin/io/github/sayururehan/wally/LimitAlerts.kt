package io.github.sayururehan.wally

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import io.github.sayururehan.wally.core.LimitUse
import io.github.sayururehan.wally.core.Money
import io.github.sayururehan.wally.data.Repository
import io.github.sayururehan.wally.data.Settings
import java.time.LocalDate

/** Warns once when a category reaches 80% of its limit, and once more at 100%, in each of the user's months. */
class LimitAlerts(private val context: Context, private val repository: Repository, private val settings: Settings) {

    /** With [notify] off, it only notes where things stand, so what the user has already seen isn't announced later. */
    suspend fun check(notify: Boolean) {
        val (period, uses) = repository.limitUse(LocalDate.now())
        for (use in uses) {
            val before = settings.warned(use.category, period)
            if (use.level == before) continue
            if (notify && use.level > before) show(use)
            settings.setWarned(use.category, period, use.level)
        }
    }

    fun allowed() = Build.VERSION.SDK_INT < 33 ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun show(use: LimitUse) {
        if (!allowed()) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Category limits", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(
            use.category.ordinal,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(if (use.level == 100) "${use.category.label}: limit reached" else "${use.category.label}: ${use.percent}% of your limit used")
                .setContentText("${Money.format(use.spentMinor, cents = false)} of ${Money.format(use.limitMinor, cents = false)} spent this month")
                .setVisibility(Notification.VISIBILITY_PRIVATE) // Hides amounts on a locked screen.
                .setContentIntent(open).setAutoCancel(true).build(),
        )
    }

    private companion object {
        const val CHANNEL = "limits"
    }
}
