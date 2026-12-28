package io.github.sayururehan.wally

import android.content.Context
import io.github.sayururehan.wally.core.Money
import io.github.sayururehan.wally.core.Period
import io.github.sayururehan.wally.core.Recaps
import io.github.sayururehan.wally.core.Reminders
import io.github.sayururehan.wally.data.Repository
import io.github.sayururehan.wally.data.Settings
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What Wally says by itself: bills that are nearly due, and that a month is over. */
class News(private val context: Context, private val repository: Repository, private val settings: Settings) {
    private val shortDay = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

    suspend fun check(today: LocalDate = LocalDate.now(), hour: Int = LocalTime.now().hour) {
        if (!Reminders.goodTime(hour) || !Notifications.allowed(context)) return
        if (settings.prefs.value.billReminders) bills(today)
        if (settings.prefs.value.monthSummary) month(today)
    }

    private suspend fun bills(today: LocalDate) {
        val due = Reminders.due(repository.monthlyPayments(today), today)
        val told = settings.toldBills
        val new = due.filter { Reminders.id(it) !in told }
        settings.toldBills = due.map(Reminders::id).toSet()
        if (new.isEmpty()) return
        fun day(d: LocalDate) = when (d) { today -> "today"; today.plusDays(1) -> "tomorrow"; else -> "around ${d.format(shortDay)}" }
        val total = new.sumOf { it.lkrMinor ?: 0 }
        val one = new.singleOrNull()
        Notifications.show(
            context, Notifications.Channel.BILLS, 1,
            if (one != null) "${one.name} is due ${day(one.nextDue)}" else "${new.size} bills are due by ${new.last().nextDue.format(shortDay)}",
            when {
                one == null -> new.joinToString { it.name } + if (total > 0) ". About ${Money.format(total, cents = false)}." else ""
                one.lkrMinor != null -> "About ${Money.format(one.lkrMinor!!, cents = false)}."
                else -> "About ${Money.format(one.amountMinor, one.currency)}."
            },
            Open.MONTHLY,
        )
    }

    private suspend fun month(today: LocalDate) {
        val current = Period.of(today, settings.prefs.value.startDay)
        val spent = repository.spentByMonth()
        val over = Recaps.ready(current, today) { it.month in spent } ?: return
        val id = over.start.toString()
        if (settings.toldMonth == id || settings.seen.value.recap == id) return
        settings.toldMonth = id
        Notifications.show(
            context, Notifications.Channel.SUMMARY, 1, "Your summary for ${over.label} is ready",
            "You spent ${Money.format(spent.getValue(over.month), cents = false)}. See what changed.", Open.SUMMARY,
        )
    }
}
