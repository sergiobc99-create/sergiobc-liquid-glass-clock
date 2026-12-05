package com.glassclock

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle

class ClockWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        ids.forEach { WidgetUpdater.fullUpdate(context, mgr, it) }
        WeatherWorker.schedule(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, mgr: AppWidgetManager, id: Int, newOptions: Bundle) {
        WidgetUpdater.fullUpdate(context, mgr, id)
    }

    override fun onEnabled(context: Context) {
        WeatherWorker.schedule(context)
        WeatherWorker.runNow(context)
    }

    override fun onDisabled(context: Context) {
        WeatherWorker.cancel(context)
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        ids.forEach { Prefs.removeWidget(context, it) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            WidgetUpdater.ACTION_TOGGLE -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (id != AppWidgetManager.INVALID_APPWIDGET_ID) WidgetUpdater.toggle(context, id)
            }
            WidgetUpdater.ACTION_MIDNIGHT -> {
                WidgetUpdater.refreshDynamic(context)
                WidgetUpdater.scheduleMidnight(context)
            }
            AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED -> WidgetUpdater.refreshDynamic(context)
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_LOCALE_CHANGED -> {
                WidgetUpdater.refreshDynamic(context)
                WidgetUpdater.scheduleMidnight(context)
            }
        }
    }
}
