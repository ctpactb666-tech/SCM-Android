package com.scm.party

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import org.json.JSONObject

class ScmRoundWidget : AppWidgetProvider() {
    companion object {
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, ScmRoundWidget::class.java))
            if(ids.isNotEmpty()) ScmRoundWidget().onUpdate(context, manager, ids)
        }
        private fun summary(row: JSONObject?, slot: Int): String {
            if(row == null) return "Сбор №$slot • Нет данных"
            val time = row.optString("time").ifBlank { "Не назначено" }
            if(!row.optBoolean("open")) return "Сбор №$slot • Закрыт\n$time"
            val cap = row.optJSONObject("capacity")
            fun free(role: String): String = cap?.optJSONObject(role)?.takeIf { it.has("free") }?.optInt("free")?.toString() ?: "—"
            return "Сбор №$slot • Открыт • $time\nДилеры: ${free("dealer")} · Спонсоры: ${free("sponsor")}\nГости: ${free("guest")} · Билеты: ${free("ticket")}"
        }
    }
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val token = TokenVault(context).read()
        val snapshot = token?.let { GoldHomeCache(context).load(it) }
        val rows = snapshot?.rows("collections").orEmpty()
        for(id in ids) {
            val views = RemoteViews(context.packageName, R.layout.scm_round_widget)
            views.setTextViewText(R.id.round_widget_status, if(snapshot == null) "Откройте приложение для обновления" else "Кэш · " + android.text.format.DateFormat.format("dd.MM HH:mm", snapshot.optLong("saved_at")))
            for(slot in 1..2) {
                val row = rows.firstOrNull { it.optInt("slot") == slot }
                val label = if(slot == 1) R.id.round_widget_one else R.id.round_widget_two
                val button = if(slot == 1) R.id.round_widget_open_one else R.id.round_widget_open_two
                views.setTextViewText(label, summary(row, slot))
                views.setTextViewText(button, if(row?.optBoolean("open") == true) "Участвовать №$slot" else "Открыть сбор №$slot")
                val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(ScmNotifications.EXTRA_SLOT, slot)
                views.setOnClickPendingIntent(button, PendingIntent.getActivity(context, id * 2 + slot, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            }
            manager.updateAppWidget(id, views)
        }
    }
}
