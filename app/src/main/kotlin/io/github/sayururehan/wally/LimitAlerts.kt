package io.github.sayururehan.wally

import android.content.Context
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
        if (uses.isEmpty()) return
        val names = repository.categoryNames()
        for (use in uses) {
            val before = settings.warned(use.category, period)
            if (use.level == before) continue
            if (notify && use.level > before) show(use, names.label(use.category))
            settings.setWarned(use.category, period, use.level)
        }
    }

    private fun show(use: LimitUse, name: String) = Notifications.show(
        context, Notifications.Channel.LIMITS, use.category.id.hashCode(),
        if (use.level == 100) "$name: limit reached" else "$name: ${use.percent}% of your limit used",
        "${Money.format(use.spentMinor, cents = false)} of ${Money.format(use.limitMinor, cents = false)} spent this month",
    )
}
