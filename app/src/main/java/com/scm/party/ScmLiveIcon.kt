package com.scm.party

import android.app.PendingIntent
import android.app.NotificationManager
import android.content.ComponentName
import android.view.View
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/** Compact launchers need a two-line caption; unknown sizes use the safe layout. */
internal fun scmLiveIconCaption(widthDp:Int,fontScale:Float):String =
    if(widthDp<=0||widthDp<72||fontScale>=1.25f) "SCM\nParty" else "SCM Party"

/** Experimental launcher-hosted animation; no background service or periodic updates. */
class ScmLiveIcon : AppWidgetProvider() {
    companion object {
        private const val DISMISSED = "com.scm.party.WIDGET_NOTICE_DISMISSED"
        fun dismissalIntent(context: Context, id: Int): PendingIntent = PendingIntent.getBroadcast(context, id, Intent(context, ScmLiveIcon::class.java).setAction(DISMISSED), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun diagnostics(context: Context): String {
            val ids = AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, ScmLiveIcon::class.java))
            val state = context.packageManager.getComponentEnabledSetting(ComponentName(context, "${context.packageName}.ScmLauncher"))
            val count = context.getSystemService(NotificationManager::class.java).activeNotifications.size
            return "widgets=${ids.size}, launcherState=$state, activeNotifications=$count"
        }
        fun reconcile(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, ScmLiveIcon::class.java))
            ScmLiveIcon().setLauncherVisible(context, true)
            refreshBadge(context)
            android.util.Log.i("ScmLiveIcon", diagnostics(context))
        }
        fun refreshBadge(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, ScmLiveIcon::class.java))
            if (ids.isEmpty()) return
            val app = context.applicationContext
            ScmLiveIcon().render(app, manager, ids)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                val current = manager.getAppWidgetIds(ComponentName(app, ScmLiveIcon::class.java))
                if (current.isNotEmpty()) ScmLiveIcon().render(app, manager, current)
            }, 750L)
        }
        private fun bindBadge(context: Context, views: RemoteViews) {
            val count = context.getSystemService(NotificationManager::class.java).activeNotifications.count {
                it.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY == 0
            }
            views.setTextViewText(R.id.live_icon_badge, if (count > 99) "99+" else count.toString())
            views.setViewVisibility(R.id.live_icon_badge, if (count > 0) View.VISIBLE else View.GONE)
        }
    }
    private fun setLauncherVisible(context: Context, visible: Boolean) {
        val component = ComponentName(context, "${context.packageName}.ScmLauncher")
        val pm = context.packageManager
        val state = if (visible) android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED else android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        if (pm.getComponentEnabledSetting(component) != state) pm.setComponentEnabledSetting(component, state, android.content.pm.PackageManager.DONT_KILL_APP)
    }
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == DISMISSED) refreshBadge(context)
    }
    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        reconcile(context)
    }
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        reconcile(context)
    }
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: android.os.Bundle) {
        super.onAppWidgetOptionsChanged(context, manager, appWidgetId, newOptions)
        onUpdate(context, manager, intArrayOf(appWidgetId))
    }
    override fun onDisabled(context: Context) {
        setLauncherVisible(context, true)
        super.onDisabled(context)
    }
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        render(context, manager, ids)
        setLauncherVisible(context, true)
    }
    private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) {
            val launch = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_LAUNCHER)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            }
            val click = PendingIntent.getActivity(context, id, launch,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val views = RemoteViews(context.packageName, R.layout.scm_live_icon)
            val widthDp = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            views.setTextViewText(R.id.live_icon_caption, scmLiveIconCaption(widthDp, context.resources.configuration.fontScale))
            views.setOnClickPendingIntent(R.id.live_icon_root, click)
            views.setOnClickPendingIntent(R.id.live_icon_flipper, click)
            bindBadge(context, views)
            manager.updateAppWidget(id, views)
        }
    }
}
