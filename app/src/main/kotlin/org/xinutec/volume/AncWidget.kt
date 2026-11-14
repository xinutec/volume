package org.xinutec.volume

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.RemoteViews

/**
 * The same one tap, on the home screen; it can also show the mode without being opened.
 * It never polls (that would open a channel to a headphone nobody is looking at), so it
 * shows the result of the last tap, and otherwise only the device name.
 */
class AncWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        // Cheap state only: who is connected, no control channel opened.
        val app = context.applicationContext
        Tap.work.execute {
            val state = Tap.load(app)
            render(app, AppWidgetManager.getInstance(app), state)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action != ACTION_TAP) return
        // `goAsync` first: a receiver is finished when onReceive returns, and the exchange
        // takes longer.
        val pending = goAsync()
        val app = context.applicationContext
        Tap.work.execute {
            try {
                val state = Tap.next(app)
                Log.i(LIVE, "widget tap -> ${state.label}: ${state.detail}")
                render(app, AppWidgetManager.getInstance(app), state)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val ACTION_TAP = "org.xinutec.volume.WIDGET_TAP"

        fun render(context: Context, manager: AppWidgetManager, state: Tap.State) {
            val ids = manager.getAppWidgetIds(ComponentName(context, AncWidget::class.java))
            if (ids.isEmpty()) return
            val views =
                RemoteViews(context.packageName, R.layout.anc_widget).apply {
                    setTextViewText(R.id.widget_label, state.label)
                    setTextViewText(R.id.widget_detail, state.detail ?: "")
                    setOnClickPendingIntent(R.id.widget_root, tapIntent(context))
                }
            manager.updateAppWidget(ids, views)
        }

        /** `FLAG_IMMUTABLE`: required from API 31, and nothing outside should retarget it. */
        fun tapIntent(context: Context): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, AncWidget::class.java).setAction(ACTION_TAP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
    }
}
