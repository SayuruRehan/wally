package io.github.sayururehan.wally

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import io.github.sayururehan.wally.core.Money
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** What's left to spend, and a button to add an expense, on the phone's home screen. */
class HomeWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch { try { update(context) } finally { pending.finish() } }
    }

    companion object {
        private fun name(context: Context) = ComponentName(context, HomeWidget::class.java)

        fun canAdd(context: Context) = AppWidgetManager.getInstance(context).isRequestPinAppWidgetSupported
        fun add(context: Context) = AppWidgetManager.getInstance(context).requestPinAppWidget(name(context), null, null)

        suspend fun update(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            if (manager.getAppWidgetIds(name(context)).isEmpty()) return
            val wally = context.applicationContext as WallyApp
            val views = RemoteViews(context.packageName, R.layout.widget)
            fun fill(label: String, amount: String, detail: String) {
                views.setTextViewText(R.id.label, label); views.setTextViewText(R.id.amount, amount); views.setTextViewText(R.id.detail, detail)
            }
            // Someone who locks Wally may not want its figures on the home screen, so they decide.
            val hidden = wally.settings.prefs.value.run { lock && !widgetAmounts }
            if (hidden) fill("Wally", "Hidden", "Tap to show")
            else {
                val (month, budget) = wally.repository.standing()
                fun rs(minor: Long) = Money.format(minor, cents = false)
                if (budget == null) fill("Spent", rs(month.spentMinor), month.period.label)
                else {
                    val days = if (budget.daysLeft == 1) "1 day" else "${budget.daysLeft} days"
                    fill(
                        if (budget.leftMinor < 0) "Over budget by" else "Left to spend", rs(kotlin.math.abs(budget.leftMinor)),
                        if (budget.leftMinor < 0) "$days to go" else "${rs(budget.perDayMinor)} a day",
                    )
                }
            }
            fun opens(what: Open?) = PendingIntent.getActivity(context, 0, MainActivity.intent(context, what), PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.widget, opens(if (hidden) Open.WIDGET else null))
            views.setOnClickPendingIntent(R.id.add, opens(Open.ADD))
            manager.updateAppWidget(name(context), views)
        }
    }
}
