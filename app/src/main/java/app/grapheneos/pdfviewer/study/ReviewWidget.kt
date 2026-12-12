package app.grapheneos.pdfviewer.study

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.ai.DeckStore

/** Home screen widget: how many flashcards are due today, and a button that opens the review. */
class ReviewWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val result = goAsync()
        Thread {
            try {
                render(context, manager, ids)
            } finally {
                result.finish()
            }
        }.start()
    }

    companion object {
        /** Redraws every placed widget; cheap when none is placed. Safe from any thread. */
        fun update(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = try {
                manager.getAppWidgetIds(ComponentName(context, ReviewWidget::class.java))
            } catch (_: RuntimeException) {
                return
            }
            if (ids.isEmpty()) return
            render(context, manager, ids)
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val deck = DeckStore(context).all()
            val now = System.currentTimeMillis()
            val due = deck.count { it.due <= now }
            val views = RemoteViews(context.packageName, R.layout.widget_review).apply {
                setTextViewText(R.id.widget_count, due.toString())
                setTextViewText(
                    R.id.widget_label,
                    when {
                        deck.isEmpty() -> context.getString(R.string.widget_no_cards)
                        due == 0 -> context.getString(R.string.widget_all_done)
                        else -> context.resources.getQuantityString(R.plurals.widget_due, due, due)
                    }
                )
                val open = ReviewReminder.reviewIntent(context)
                setOnClickPendingIntent(R.id.widget_root, open)
                setOnClickPendingIntent(R.id.widget_button, open)
            }
            manager.updateAppWidget(ids, views)
        }
    }
}
