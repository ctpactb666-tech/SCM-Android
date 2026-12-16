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
        fun hasWidgets(context: Context): Boolean = AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, ScmRoundWidget::class.java)).isNotEmpty()
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, ScmRoundWidget::class.java))
            if(ids.isNotEmpty()) ScmRoundWidget().onUpdate(context, manager, ids)
        }
        private fun summary(row: JSONObject?, slot: Int): String {
            if(row == null) return "Сбор №$slot • Нет данных"
            if(!row.optBoolean("open")) return "Сбор №$slot • Закрыт"
            val cap = row.optJSONObject("capacity")
            fun free(role: String): String = cap?.optJSONObject(role)?.takeIf { it.has("free") && !it.isNull("free") }?.optInt("free")?.toString() ?: "—"
            val heading = "Сбор №$slot • ${if(roundRecruitmentFull(row)) "Мест нет" else "Открыт"}"
            if(diamondOnlyRound(row)) return "$heading\nСбор за алмазы\n${diamondMinimumLabel(row)}"
            return "$heading\nДилеры: ${free("dealer")} · Спонсоры: ${free("sponsor")}\nГости: ${free("guest")} · Билеты: ${free("ticket")}"
        }
    }
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context,intent)
        if(intent.action=="com.scm.party.ROUND_WIDGET_REFRESH" && hasWidgets(context)) GoldPush.enqueue(context,"widget_refresh",urgent=true)
    }
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: android.os.Bundle) {
        super.onAppWidgetOptionsChanged(context, manager, appWidgetId, newOptions)
        onUpdate(context, manager, intArrayOf(appWidgetId))
    }
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val token = goldVault(context).read()
        val snapshot = token?.let { GoldHomeCache(context).load(it) }
        val rows = snapshot?.rows("collections").orEmpty()
        for(id in ids) {
            val options = manager.getAppWidgetOptions(id)
            val wide = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,0)>=420
            val views = RemoteViews(context.packageName, if(wide) R.layout.scm_round_widget_wide else R.layout.scm_round_widget)
            val savedAt = snapshot?.optLong("saved_at") ?: 0L
            val status = when {
                snapshot == null -> "Нет свежих данных · откройте приложение"
                System.currentTimeMillis() - savedAt > 15 * 60 * 1000L -> "Данные могут устареть: " + android.text.format.DateFormat.format("dd.MM HH:mm", savedAt)
                else -> "Обновлено: " + android.text.format.DateFormat.format("dd.MM HH:mm", savedAt)
            }
            views.setTextViewText(R.id.round_widget_status, status)
            val refreshIntent=Intent(context,ScmRoundWidget::class.java).setAction("com.scm.party.ROUND_WIDGET_REFRESH")
            views.setOnClickPendingIntent(R.id.round_widget_refresh,PendingIntent.getBroadcast(context,id,refreshIntent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            for(slot in 1..2) {
                val row = rows.firstOrNull { it.optInt("slot") == slot }
                val artId=if(slot==1) R.id.round_art_1 else R.id.round_art_2
                val art=token?.let{ScmWidgetArtwork.load(context,it,slot)}
                views.setViewVisibility(artId,if(art!=null) android.view.View.VISIBLE else android.view.View.GONE)
                if(art!=null)views.setImageViewBitmap(artId,art)
                val label = if(slot == 1) R.id.round_widget_one else R.id.round_widget_two
                val button = if(slot == 1) R.id.round_widget_open_one else R.id.round_widget_open_two
                views.setTextViewText(if(slot==1) R.id.round_time_1 else R.id.round_time_2,row?.optString("time")?.ifBlank{"—"} ?: "—")
                views.setTextViewText(label, summary(row, slot))
                views.setTextColor(label, when { row==null -> 0xFFFFF1CE.toInt(); !row.optBoolean("open") -> 0xFFFFAB91.toInt(); roundRecruitmentFull(row) -> 0xFFE1C36D.toInt(); else -> 0xFFFFF1CE.toInt() })
                val bars = if(slot==1) R.id.round_1_bars else R.id.round_2_bars
                views.setViewVisibility(bars, if(row?.optBoolean("open")==true) android.view.View.VISIBLE else android.view.View.GONE)
                val diamondsOnly = row?.let(::diamondOnlyRound) == true
                val dealerGroup = if(slot==1) R.id.round_1_dealer_group else R.id.round_2_dealer_group
                val guestGroup = if(slot==1) R.id.round_1_guest_group else R.id.round_2_guest_group
                views.setViewVisibility(dealerGroup, if(diamondsOnly || (row!=null && !roundRoleEnabled(row,"dealer"))) android.view.View.GONE else android.view.View.VISIBLE)
                views.setViewVisibility(guestGroup, if(diamondsOnly || (row!=null && !roundRoleEnabled(row,"guest"))) android.view.View.GONE else android.view.View.VISIBLE)
                val labels = if(slot==1) intArrayOf(R.id.round_1_dealer_label,R.id.round_1_sponsor_label,R.id.round_1_guest_label) else intArrayOf(R.id.round_2_dealer_label,R.id.round_2_sponsor_label,R.id.round_2_guest_label)
                val progress = if(slot==1) intArrayOf(R.id.round_1_dealer_bar,R.id.round_1_sponsor_bar,R.id.round_1_guest_bar) else intArrayOf(R.id.round_2_dealer_bar,R.id.round_2_sponsor_bar,R.id.round_2_guest_bar)
                listOf("dealer","sponsor","guest").forEachIndexed { index, role ->
                    val entry = row?.optJSONObject("capacity")?.optJSONObject(role)
                    val limit = entry?.optInt("limit") ?: 0
                    val name = listOf("Дилеры","Спонсоры","Гости")[index]
                    val free = entry?.takeIf { it.has("free") && !it.isNull("free") }?.optInt("free")
                    views.setTextViewText(labels[index], if(free==null || limit<=0) "$name: —" else if(diamondsOnly && role=="sponsor") "Спонсоры · свободно: $free / $limit" else "$name: $free / $limit")
                    views.setProgressBar(progress[index], limit.coerceAtLeast(1), if(free==null) 0 else (limit-free).coerceIn(0,limit.coerceAtLeast(0)), false)
                }
                views.setTextViewText(button, if(row?.optBoolean("open") == true && !roundRecruitmentFull(row)) "Участвовать №$slot" else if(row?.optBoolean("open")==true) "Мест нет · Информация №$slot" else "Информация №$slot")
                val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(ScmNotifications.EXTRA_SLOT, slot)
                views.setOnClickPendingIntent(button, PendingIntent.getActivity(context, id * 2 + slot, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            }
            manager.updateAppWidget(id, views)
        }
    }
}
