package com.scm.party

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Native Android notification channels, schedule and verified server delivery. */
internal object ScmNotifications {
    const val CHANNEL = "scm_collection_reminders_v1"
    const val EXTRA_SLOT = "scm_collection_slot"
    private const val PREFS = "scm_notifications"
    private const val UNIQUE_SYNC = "scm-notification-sync"
    private const val PERIODIC = "scm-notification-periodic"
    private val offsets = listOf(30,10)
    internal val workerLock = Any()
    fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun selected(ctx: Context) = offsets.filter { prefs(ctx).getBoolean("minutes_$it", true) }
    fun set(ctx: Context, minutes: Int, enabled: Boolean) {
        if(minutes !in offsets) return
        prefs(ctx).edit().putBoolean("minutes_$minutes",enabled).apply()
        enqueue(ctx)
    }
    fun channels(ctx: Context) {
        val audio = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT).build()
        val channel = NotificationChannel(CHANNEL, ScmTranslation.text(ctx,"Напоминания SCM Party"), NotificationManager.IMPORTANCE_HIGH).apply { setShowBadge(false);
            description = "Звуковые напоминания о подтверждённых сборах"
            enableVibration(true)
            setSound(Uri.parse("android.resource://${ctx.packageName}/${R.raw.scm_reminder}"), audio)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }
    fun allowed(ctx: Context): Boolean = (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED) && NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    fun highPriority(ctx: Context): Boolean = (ctx.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)?.importance ?: 0) >= NotificationManager.IMPORTANCE_HIGH
    fun exact(ctx: Context): Boolean = Build.VERSION.SDK_INT < 31 || ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    fun firebaseReady(ctx: Context): Boolean = FirebaseApp.getApps(ctx).isNotEmpty()
    fun settings(ctx: Context): Intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,ctx.packageName).putExtra(Settings.EXTRA_CHANNEL_ID,CHANNEL)
    fun exactSettings(ctx: Context): Intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:${ctx.packageName}"))
    private fun alarm(ctx: Context, slot: Int, offset: Int, flags: Int): PendingIntent? = PendingIntent.getBroadcast(ctx,slot*100+offset,Intent(ctx,ScmReminderReceiver::class.java),flags or PendingIntent.FLAG_IMMUTABLE)
    private fun cancelAlarms(ctx: Context) {
        val manager=ctx.getSystemService(AlarmManager::class.java)
        for(slot in 1..2) for(offset in listOf(5,10,15,30)) alarm(ctx,slot,offset,PendingIntent.FLAG_NO_CREATE)?.let { manager.cancel(it);it.cancel() }
    }
    fun clear(ctx: Context) {
        cancelAlarms(ctx)
        NotificationManagerCompat.from(ctx).cancelAll()
        WorkManager.getInstance(ctx).cancelUniqueWork(UNIQUE_SYNC)
        WorkManager.getInstance(ctx).cancelUniqueWork(PERIODIC)
        prefs(ctx).edit().remove("last_sync").remove("status").remove("delivered").remove("invite_delivered").apply()
    }
    fun periodic(ctx: Context) {
        val work=PeriodicWorkRequestBuilder<ScmNotificationWorker>(15,TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(PERIODIC,ExistingPeriodicWorkPolicy.KEEP,work)
    }
    fun enqueue(ctx: Context, urgent: Boolean = false) {
        if(TokenVault(ctx).read()==null) return
        val builder=OneTimeWorkRequestBuilder<ScmNotificationWorker>().setInputData(workDataOf("urgent" to urgent))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        if(urgent) builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        WorkManager.getInstance(ctx).enqueueUniqueWork(UNIQUE_SYNC,ExistingWorkPolicy.APPEND_OR_REPLACE,builder.build())
    }
    fun reconcile(ctx: Context, events: JSONArray) {
        cancelAlarms(ctx)
        if(!allowed(ctx)) return
        val now=System.currentTimeMillis()
        val manager=ctx.getSystemService(AlarmManager::class.java)
        val selected=selected(ctx)
        val activeIds=mutableSetOf<String>()
        val delivered=prefs(ctx).getStringSet("delivered",emptySet()).orEmpty().toMutableSet()
        for(i in 0 until events.length()) {
            val event=events.optJSONObject(i) ?: continue
            val slot=event.optInt("slot"); val offset=event.optInt("minutes"); val id=event.optString("id")
            val due=event.optLong("due_ms"); val expires=event.optLong("expires_ms")
            if(slot !in 1..2 || offset !in selected || !id.matches(Regex("[a-f0-9]{64}")) || expires<=now || event.optLong("start_ms")<=now) continue
            activeIds.add(id)
            if(id in delivered)continue
            if(due<=now) {
                // Feed is authenticated and freshly fetched; never announce a cancelled or rescheduled round from stale cache.
                if(show(ctx,slot,offset,event.optString("time"),id)) delivered.add(id)
            } else {
                val intent=alarm(ctx,slot,offset,PendingIntent.FLAG_UPDATE_CURRENT) ?: continue
                try {
                    if(exact(ctx)) manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,due,intent)
                    else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,due,intent)
                } catch(_:SecurityException) { manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,due,intent) }
            }
        }
        // Keep only active event IDs; expired events are never returned again.
        for(id in delivered-activeIds) for(slot in 1..2) for(offset in offsets) NotificationManagerCompat.from(ctx).cancel(id,slot*100+offset)
        prefs(ctx).edit().putStringSet("delivered",delivered.intersect(activeIds)).apply()
    }
    fun reconcileInvitations(ctx: Context, events: JSONArray) {
        val now=System.currentTimeMillis()
        val store=prefs(ctx)
        val previous=runCatching { JSONObject(store.getString("invite_delivered","{}") ?: "{}") }.getOrDefault(JSONObject())
        val active=mutableSetOf<String>()
        val delivered=JSONObject()
        for(id in previous.keys()) if(previous.optLong(id)>now) delivered.put(id,previous.optLong(id))
        for(i in 0 until events.length()) {
            val event=events.optJSONObject(i) ?: continue
            val id=event.optString("id");val slot=event.optInt("slot");val expiry=event.optLong("expires_ms")
            if(slot !in 1..2 || !id.matches(Regex("[a-f0-9]{64}")) || expiry<=now || expiry-now>300000L)continue
            active.add(id)
            if(delivered.has(id) || !allowed(ctx))continue
            val intent=Intent(ctx,MainActivity::class.java).putExtra(EXTRA_SLOT,slot).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val open=PendingIntent.getActivity(ctx,slot,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val message=ScmTranslation.text(ctx,"Собиратель готов. Откройте сбор, чтобы увидеть приглашение и войти в игру.")
            GoldPush.channels(ctx)
            val notification=NotificationCompat.Builder(ctx,GoldPush.categoryChannel(ctx,"invite")).setSmallIcon(R.drawable.ic_scm_notification)
                .setContentTitle(ScmTranslation.format(ctx,"Сбор №%1\$d — входим в игру!",slot)).setContentText(message).setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_EVENT)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setAutoCancel(true).setTimeoutAfter(expiry-now).setContentIntent(open)
                .addAction(R.drawable.ic_scm_notification,ScmTranslation.text(ctx,"Открыть сбор"),open).build()
            try { NotificationManagerCompat.from(ctx).notify(id,slot*100+1,notification);delivered.put(id,expiry) } catch(_:SecurityException) { }
        }
        // Cancel removed/closed invitations but retain their deduplication record until expiry.
        for(id in previous.keys()) if(id !in active) for(slot in 1..2) NotificationManagerCompat.from(ctx).cancel(id,slot*100+1)
        store.edit().putString("invite_delivered",delivered.toString()).apply()
    }
    private fun show(ctx: Context, slot: Int, minutes: Int, time: String, id: String): Boolean {
        if(!allowed(ctx))return false
        val intent=Intent(ctx,MainActivity::class.java).putExtra(EXTRA_SLOT,slot).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open=PendingIntent.getActivity(ctx,slot,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val title=if(slot==0) ScmTranslation.text(ctx,"Проверка уведомлений SCM") else ScmTranslation.format(ctx,"До сбора №%1\$d осталось %2\$d мин.",slot,minutes)
        val description=if(slot==0) ScmTranslation.text(ctx,"Звук и всплывающее уведомление настроены.") else ScmTranslation.format(ctx,"Начало в %1\$s (время SCM). Вы записаны на сбор.",time)
        GoldPush.channels(ctx)
        val notification=NotificationCompat.Builder(ctx,GoldPush.categoryChannel(ctx,if(minutes==10)"reminder_10" else "reminder_30")).setSmallIcon(R.drawable.ic_scm_notification)
            .setContentTitle(title).setContentText(description).setStyle(NotificationCompat.BigTextStyle().bigText(description))
            .setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setAutoCancel(true).setContentIntent(open)
            .addAction(R.drawable.ic_scm_notification,ScmTranslation.text(ctx,if(slot==0) "Открыть SCM" else "Открыть сбор"),open).build()
        try { NotificationManagerCompat.from(ctx).notify(id,slot*100+minutes,notification);return true } catch(_:SecurityException) {return false}
    }
    fun test(ctx: Context) { channels(ctx);show(ctx,0,0,"","scm-test") }
}

class ScmNotificationWorker(context: Context, params: WorkerParameters): Worker(context,params) {
    // WorkManager uses a foreground notification for expedited jobs on Android 11 and below.
    override fun getForegroundInfo(): ForegroundInfo {
        val ctx=applicationContext
        val id="scm_background_sync_v1"
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(id,ScmTranslation.text(ctx,"Фоновая синхронизация SCM"),NotificationManager.IMPORTANCE_LOW).apply{setShowBadge(false)})
        val notification=NotificationCompat.Builder(ctx,id).setSmallIcon(R.drawable.ic_scm_notification)
            .setContentTitle("SCM Party").setContentText(ScmTranslation.text(ctx,"Проверяем время сборов")).setSilent(true).setOngoing(true).build()
        return ForegroundInfo(901,notification)
    }
    override fun doWork(): Result = synchronized(ScmNotifications.workerLock) {
        val ctx=applicationContext
        val vault=TokenVault(ctx)
        val token=vault.read() ?: return@synchronized Result.success()
        ScmNotifications.channels(ctx)
        val urgent=inputData.getBoolean("urgent",false)
        val allowed=ScmNotifications.allowed(ctx)
        try {
            val response=runBlocking {
                if(urgent) request("/notifications",token)
                else {
                    val firebase=if(allowed && ScmNotifications.firebaseReady(ctx)) runCatching { Tasks.await(FirebaseMessaging.getInstance().token,6,TimeUnit.SECONDS) }.getOrNull() else null
                    // A transient Google token error must not delete a valid server registration.
                    if(allowed && ScmNotifications.firebaseReady(ctx) && firebase==null) request("/notifications",token)
                    else {
                        val body=JSONObject().put("token",firebase ?: JSONObject.NULL).put("minutes",JSONArray(if(allowed) ScmNotifications.selected(ctx) else emptyList<Int>()))
                        request("/notifications/device",token,true,body)
                    }
                }
            }
            if(vault.read()!=token)return@synchronized Result.success()
            ScmNotifications.reconcile(ctx,response.optJSONArray("events") ?: JSONArray())
            ScmNotifications.reconcileInvitations(ctx,response.optJSONArray("invitations") ?: JSONArray())
            ScmNotifications.prefs(ctx).edit().putLong("last_sync",System.currentTimeMillis()).putString("status","Синхронизация выполнена").apply()
            Result.success()
        } catch(e:ApiError) {
            if(e.status==401 || e.status==403) {
                if(vault.read()==token) ScmNotifications.clear(ctx)
                Result.success()
            } else Result.retry()
        } catch(_:Exception) {
            ScmNotifications.prefs(ctx).edit().putString("status","Нет связи с сервером").apply()
            Result.retry()
        }
    }
}

class ScmReminderReceiver: BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) { ScmNotifications.enqueue(context,true) }
}
class ScmBootReceiver: BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if(TokenVault(context).read()!=null) { ScmNotifications.periodic(context);ScmNotifications.enqueue(context) }
    }
}
class ScmFirebaseService: FirebaseMessagingService() {
    override fun onNewToken(token: String) { ScmNotifications.periodic(this);ScmNotifications.enqueue(this) }
    override fun onMessageReceived(message: RemoteMessage) {
        if(message.data["kind"] in listOf("reminder","invite") || message.data["type"]=="refresh") { ScmNotifications.periodic(this);ScmNotifications.enqueue(this,true) }
        if(message.data["kind"]=="update") ScmUpdates.enqueue(this)
    }
}
