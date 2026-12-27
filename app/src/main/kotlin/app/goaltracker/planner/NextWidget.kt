package app.goaltracker.planner

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import app.goaltracker.core.Glance
import java.time.LocalDateTime

/** The home screen widget: the session that is on or comes next. A tap opens it. */
class NextWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = draw(context, manager, ids)

    companion object {
        /** Called after every change and every alert, so the widget is never behind the app. */
        fun refresh(context: Context) {
            val m = AppWidgetManager.getInstance(context) ?: return // a device without widgets
            val ids = m.getAppWidgetIds(ComponentName(context, NextWidget::class.java)) ?: return
            if (ids.isNotEmpty()) draw(context, m, ids)
        }

        private fun draw(context: Context, m: AppWidgetManager, ids: IntArray) {
            val g = Glance.of(Store.get(context), LocalDateTime.now())
            val v = RemoteViews(context.packageName, R.layout.widget_next)
            v.setTextViewText(R.id.widget_top, g.top); v.setTextViewText(R.id.widget_name, g.name); v.setTextViewText(R.id.widget_sub, g.sub)
            val p = lookOf(context, Store.get(context).look)
            v.setInt(R.id.widget_back, "setColorFilter", Colors.full(p.accent))
            for (id in intArrayOf(R.id.widget_top, R.id.widget_name, R.id.widget_sub)) v.setTextColor(id, Colors.full(p.ink))
            v.setOnClickPendingIntent(R.id.widget, Alarms.open(context, g.slot?.let { "session:$it" } ?: "today"))
            m.updateAppWidget(ids, v)
        }
    }
}
