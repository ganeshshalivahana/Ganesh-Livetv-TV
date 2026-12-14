package com.ganesh.livetv

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/** Home-screen widget listing favorite channel names (set from the app). */
class FavoritesWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val names = try {
            Store(context).widgetNames()
        } catch (_: Exception) {
            ""
        }
        val text = names.ifBlank { "No favorites yet.\nTap ★ on a channel in the app." }
        for (id in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.widget_favorites)
            views.setTextViewText(R.id.widget_text, text)
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_group", "Favorites")
            }
            val pi = PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_root, pi)
            appWidgetManager.updateAppWidget(id, views)
        }
    }
}
