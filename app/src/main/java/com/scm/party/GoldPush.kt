package com.scm.party

import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.*
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.TimeUnit
import org.json.JSONObject

internal data class StaffNoticeTarget(val slot:Int,val uid:Long,val topupId:Long,val sequence:Int=0,val eventId:String="")
internal fun staffApplicationTarget(row:org.json.JSONObject)=StaffNoticeTarget(row.optInt("slot"),row.optLong("target_uid"),row.optLong("topup_id"),eventId=row.str("id"))
internal object GoldPush {
    internal const val CHANNEL="scm_gold_events"
    private const val SILENT="scm_gold_silent"
    private const val PUSH_TAG="scm_gold_push_work"
    private val feedLock=Mutex()
    private val categories=linkedMapOf("broadcast" to "Рассылки администрации","collection_1" to "Сбор №1 · открытие","collection_2" to "Сбор №2 · открытие","reminder_30" to "Сбор · 30 минут","reminder_10" to "Сбор · 10 минут","invite" to "Приглашение в игру","chat" to "Сообщения чатов","support" to "Поддержка","receipt" to "Результат проверки моего чека","staff_receipt" to "Администрация · новый чек","update" to "Обновления приложения","security" to "Безопасность устройств")
    fun soundCategories()=categories.toMap()
    private fun soundName(kind:String)=when(kind){
        "collection_1"->"scm_collection1";"collection_2"->"scm_collection2";"reminder_30"->"scm_alert30";"reminder_10"->"scm_alert10";"invite","broadcast"->"scm_invite";"chat"->"scm_chat";"support"->"scm_support";"receipt"->"scm_userproof";"staff_receipt"->"scm_staffproof";"update"->"scm_update";"security"->"scm_security";else->"scm_alert30"
    }
    private fun soundUri(ctx:Context,kind:String)=android.net.Uri.parse("android.resource://${ctx.packageName}/raw/${soundName(kind)}")
    private fun baseChannel(kind:String)=when(kind){
        "collection_1","collection_2","broadcast","invite","chat","support","receipt","staff_receipt","reminder_30","reminder_10","update","security"->"scm_gold_${kind}_sound_v2"
        "reminder","collection_opened","collection"->"scm_gold_collection"
        else->CHANNEL
    }
    private fun soundPrefs(ctx:Context)=ctx.getSharedPreferences("scm_sound_channels",Context.MODE_PRIVATE)
    fun categoryChannel(ctx:Context,kind:String):String=if(kind in categories)soundPrefs(ctx).getString(kind,null)?:baseChannel(kind) else baseChannel(kind)
    @Synchronized fun resetSound(ctx:Context,kind:String):Boolean{
        if(kind !in categories)return false
        channels(ctx)
        val manager=ctx.getSystemService(NotificationManager::class.java)
        val old=manager.getNotificationChannel(categoryChannel(ctx,kind))?:return false
        if(old.sound==soundUri(ctx,kind))return true
        val id=baseChannel(kind)+"_"+UUID.randomUUID().toString()
        val replacement=NotificationChannel(id,old.name,old.importance).apply{
            description=old.description
            setShowBadge(old.canShowBadge())
            vibrationPattern=old.vibrationPattern
            enableVibration(old.shouldVibrate())
            enableLights(old.shouldShowLights())
            lightColor=old.lightColor
            lockscreenVisibility=old.lockscreenVisibility
            setSound(soundUri(ctx,kind),android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION).build())
        }
        manager.createNotificationChannel(replacement)
        if(manager.getNotificationChannel(id)==null)return false
        return soundPrefs(ctx).edit().putString(kind,id).commit()
    }
    fun channels(ctx:Context){
        val manager=ctx.getSystemService(NotificationManager::class.java)
        val audio=android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION).build()
        fun create(id:String,label:String,kind:String){
            manager.createNotificationChannel(NotificationChannel(id,label,NotificationManager.IMPORTANCE_HIGH).apply{
                setShowBadge(false);enableVibration(true)
                vibrationPattern=when(kind){"reminder_10"->longArrayOf(0,550,160,550,160,550);"staff_receipt"->longArrayOf(0,250,100,250,100,400);else->longArrayOf(0,180,120,180)}
                setSound(soundUri(ctx,kind),audio);lockscreenVisibility=Notification.VISIBILITY_PRIVATE
            })
        }
        create(CHANNEL,ScmTranslation.text(ctx,"SCM Party · уведомления"),"collection")
        create(categoryChannel(ctx,"collection"),ScmTranslation.text(ctx,"SCM · Сборы и напоминания"),"collection")
        manager.createNotificationChannel(NotificationChannel(SILENT,ScmTranslation.text(ctx,"SCM Party · без звука"),NotificationManager.IMPORTANCE_DEFAULT).apply{setShowBadge(false);setSound(null,null);lockscreenVisibility=Notification.VISIBILITY_PRIVATE})
        manager.deleteNotificationChannel("scm_gold_reminder_15");manager.deleteNotificationChannel("scm_gold_reminder_5")
        categories.forEach{(kind,label)->create(categoryChannel(ctx,kind),"SCM · "+ScmTranslation.text(ctx,label),kind)}
    }
    fun channelSettings(ctx:Context,kind:String="")=Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,ctx.packageName).putExtra(android.provider.Settings.EXTRA_CHANNEL_ID,categoryChannel(ctx,kind))
    fun deliveryStatus(ctx:Context,serverPush:Boolean?=null):String {
        channels(ctx)
        if(!ScmNotifications.allowed(ctx))return "Уведомления запрещены в Android. Разрешите их в настройках приложения."
        val channel=ctx.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)
        if(channel.importance==NotificationManager.IMPORTANCE_NONE)return "Канал SCM Party отключён в Android."
        val provider=preferredProvider(ctx)
        val fallback=if(GoldBackgroundDelivery.running)"Активна резервная фоновая доставка." else "Включите резервную фоновую доставку ниже."
        if(provider==null)return "Google и Huawei Push недоступны. $fallback"
        val label=if(provider=="hms")"Huawei Push Kit" else "Google FCM"
        if(!registrationCurrent(ctx,provider))return "$label: устройство ещё не зарегистрировано. $fallback"
        if(!prefs(ctx).getBoolean("server_push",false))return "$label: серверная доставка не подтверждена. $fallback"
        return "$label: устройство зарегистрировано, сервер настроен. Фактическая доставка зависит от Android."

    }
    private fun firebaseTransportAvailable(ctx:Context):Boolean =
        FirebaseApp.getApps(ctx).isNotEmpty() &&
        runCatching {
            val info=ctx.packageManager.getApplicationInfo("com.google.android.gms",0)
            info.enabled
        }.getOrDefault(false)
    fun hmsTransportAvailable(ctx:Context):Boolean=runCatching { com.huawei.hms.api.HuaweiApiAvailability.getInstance().isHuaweiMobileServicesAvailable(ctx)==0 }.getOrDefault(false)
    private fun availableProviders(ctx:Context):List<String> = listOfNotNull("fcm".takeIf{firebaseTransportAvailable(ctx)},"hms".takeIf{hmsTransportAvailable(ctx)})
    private fun preferredProvider(ctx:Context):String? {
        val available=availableProviders(ctx)
        return prefs(ctx).getString("registered_provider",null)?.takeIf{it in available && registrationCurrent(ctx,it) && prefs(ctx).getBoolean("server_push",false)} ?: available.firstOrNull()
    }
    private fun registrationCurrent(ctx:Context,provider:String):Boolean=prefs(ctx).getString("registered_provider",null)==provider&&prefs(ctx).getInt("registered_version",0)==BuildConfig.VERSION_CODE&&prefs(ctx).getString("registered",null)!=null
    fun pushAvailable(ctx:Context):Boolean=preferredProvider(ctx)?.let{registrationCurrent(ctx,it)&&prefs(ctx).getBoolean("server_push",false)}?:false
    fun schedule(ctx:Context){
        clearInstalledUpdateNotices(ctx)
        if(goldVault(ctx).read()==null)return
        val scheduler=prefs(ctx)
        if(!scheduler.getBoolean("scheduler_v2",false)){
            WorkManager.getInstance(ctx).cancelUniqueWork("gold_sync")
            WorkManager.getInstance(ctx).cancelUniqueWork("gold_periodic")
            scheduler.edit().putBoolean("scheduler_v2",true).apply()
        }
        val constraints=Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val p=PeriodicWorkRequestBuilder<GoldPushWorker>(15,TimeUnit.MINUTES).setConstraints(constraints).addTag(PUSH_TAG).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("gold_periodic",ExistingPeriodicWorkPolicy.KEEP,p)
        val direct=PeriodicWorkRequestBuilder<ScmDirectRecoveryWorker>(15,TimeUnit.MINUTES)
            .setConstraints(constraints).addTag(PUSH_TAG).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("scm_direct_recovery",ExistingPeriodicWorkPolicy.KEEP,direct)
        enqueueRegistration(ctx)
        enqueue(ctx)
    }
    fun recoverDirect(ctx:Context){
        if(goldVault(ctx).read()==null||!GoldBackgroundDelivery.enabled(ctx)||!ScmDirectPreferences(ctx).background())return
        val work=OneTimeWorkRequestBuilder<ScmDirectRecoveryWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .addTag(PUSH_TAG).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("scm_direct_boot",ExistingWorkPolicy.KEEP,work)
    }
    fun enqueueRegistration(ctx:Context){
        if(goldVault(ctx).read()==null||availableProviders(ctx).isEmpty())return
        val work=OneTimeWorkRequestBuilder<GoldPushRegisterWorker>().setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).addTag(PUSH_TAG).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("gold_register",ExistingWorkPolicy.KEEP,work)
    }
    fun enqueue(ctx:Context,event:String="",urgent:Boolean=false){
        if(goldVault(ctx).read()==null)return
        val b=OneTimeWorkRequestBuilder<GoldPushWorker>().setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).setInputData(workDataOf("event" to event)).addTag(PUSH_TAG)
        if((urgent||event.isNotBlank())&&Build.VERSION.SDK_INT>=31)b.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        // Do not append work every five seconds to a potentially long queue. A real FCM event has its own expedited job.
        val name=if(event.isBlank()){if(urgent)"gold_push_refresh" else "gold_sync"} else "gold_event:"+event.take(128)
        WorkManager.getInstance(ctx).enqueueUniqueWork(name,ExistingWorkPolicy.KEEP,b.build())
    }
    fun privacy(ctx:Context,kind:String):Int=ctx.getSharedPreferences("scm_notice_privacy",Context.MODE_PRIVATE).getInt(kind,0).coerceIn(0,3)
    fun setPrivacy(ctx:Context,kind:String,value:Int){ctx.getSharedPreferences("scm_notice_privacy",Context.MODE_PRIVATE).edit().putInt(kind,value.coerceIn(0,3)).apply()}
    fun lastSuccessfulSync(ctx:Context):Long=prefs(ctx).getLong("last_successful_sync",0L)
    private fun prefs(ctx:Context)=ctx.getSharedPreferences("scm_gold_push",Context.MODE_PRIVATE)
    suspend fun acknowledge(ctx:Context,token:String,id:String){
        if(id.isBlank()||id.startsWith("staff_receipt:")||id.startsWith("test:")||id.startsWith("security:"))return
        if(goldVault(ctx).read()!=token)return
        try{goldAction(token,"chat","notification_ack",json("id" to id))}catch(e:ApiError){if(e.status!=404)throw e}
        if(goldVault(ctx).read()==token)ctx.getSystemService(NotificationManager::class.java).cancel(id,id.hashCode())
        ScmLiveIcon.refreshBadge(ctx)
    }
    fun clearInstalledUpdateNotices(ctx:Context){
        val manager=ctx.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter{n->n.tag?.takeIf{it.startsWith("update:")}?.removePrefix("update:")?.toLongOrNull()?.let{it<=BuildConfig.VERSION_CODE}==true}.forEach{manager.cancel(it.tag,it.id)}
    }
    fun clear(ctx:Context){GoldGameInvites.clear();GoldOverlayAuto.cancel(ctx);ScmAvatarCache.clear(ctx);ctx.stopService(Intent(ctx,GoldBackgroundService::class.java));WorkManager.getInstance(ctx).cancelAllWorkByTag(PUSH_TAG);WorkManager.getInstance(ctx).cancelUniqueWork("gold_register");WorkManager.getInstance(ctx).cancelUniqueWork("gold_sync");WorkManager.getInstance(ctx).cancelUniqueWork("gold_periodic");NotificationManagerCompat.from(ctx).cancelAll();ScmLiveIcon.refreshBadge(ctx);prefs(ctx).edit().clear().apply()}
    fun test(ctx:Context,kind:String="",sound:Boolean=true,preview:Boolean=true){if(ScmNotifications.allowed(ctx)){ctx.getSystemService(NotificationManager::class.java).cancel("test:$kind","test:$kind".hashCode());show(ctx,"test:$kind",0,ScmTranslation.text(ctx,"Проверка уведомлений"),ScmTranslation.text(ctx,categories[kind]?:"SCM Party")+" · "+ScmTranslation.text(ctx,"Мелодия, вибрация и показ"),sound,preview,kind)}}
    private fun collectionMedallion(slot:Int):android.graphics.Bitmap {
        val bitmap=android.graphics.Bitmap.createBitmap(192,192,android.graphics.Bitmap.Config.ARGB_8888)
        val canvas=android.graphics.Canvas(bitmap)
        val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color=0xFF163B2B.toInt()
        canvas.drawCircle(96f,96f,88f,paint)
        paint.color=0xFFD8B66A.toInt()
        paint.style=android.graphics.Paint.Style.STROKE
        paint.strokeWidth=6f
        canvas.drawCircle(96f,96f,84f,paint)
        paint.style=android.graphics.Paint.Style.FILL
        paint.typeface=android.graphics.Typeface.create("serif",android.graphics.Typeface.BOLD)
        paint.textSize=86f
        paint.textAlign=android.graphics.Paint.Align.CENTER
        canvas.drawText(if(slot==1)"Ⅰ" else "Ⅱ",96f,96f-(paint.ascent()+paint.descent())/2f,paint)
        return bitmap
    }
    private fun show(ctx:Context,id:String,slot:Int,title:String,text:String,sound:Boolean,preview:Boolean,kind:String="",targetUid:Long=0,topupId:Long=0,room:String="",timeoutMs:Long=0):Boolean{if(kind in listOf("chat","support")&&GoldChatPresence.visible(room))return true;if(!ScmNotifications.allowed(ctx))return false;if(Build.VERSION.SDK_INT>=33&&ContextCompat.checkSelfPermission(ctx,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return false;channels(ctx);val intent=Intent(ctx,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("scm_notice_kind",kind).putExtra("scm_notice_event",id).putExtra("scm_notice_room",room).putExtra(ScmNotifications.EXTRA_SLOT,slot).putExtra("scm_open_updates",id.startsWith("update:")).putExtra("scm_staff_receipt",kind=="staff_receipt"&&targetUid!=0L).putExtra("scm_target_uid",targetUid).putExtra("scm_topup_id",topupId).putExtra("scm_staff_event",if(kind=="staff_receipt")id else "");intent.data=android.net.Uri.Builder().scheme("scm-notice").authority("event").appendPath(id).build();val pi=PendingIntent.getActivity(ctx,id.hashCode(),intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE);val manager=ctx.getSystemService(NotificationManager::class.java);val category=manager.getNotificationChannel(categoryChannel(ctx,kind));if(category?.importance==NotificationManager.IMPORTANCE_NONE)return true;val noticeCategory=if(kind=="login_lock"||id.startsWith("broadcast:reset_"))"security" else if(kind=="collection_opened"&&slot in 1..2)"collection_$slot" else kind;val selectedChannel=categoryChannel(ctx,noticeCategory);val activeChannel=manager.getNotificationChannel(selectedChannel);if(activeChannel==null)return false;if(activeChannel.importance==NotificationManager.IMPORTANCE_NONE)return true;val public=NotificationCompat.Builder(ctx,selectedChannel).setSmallIcon(R.drawable.ic_scm_notification).setContentTitle("SCM Party").setContentText(ScmTranslation.text(ctx,"Новое уведомление")).build();val opened=kind=="collection_opened"&&slot in 1..2;val displayTitle=if(opened)"НАЧАТ СБОР №$slot" else title;val displayText=if(opened)"Регистрация участников открыта!\nНажмите, чтобы перейти к сбору." else text;val n=NotificationCompat.Builder(ctx,selectedChannel).setSmallIcon(R.drawable.ic_scm_notification).setLargeIcon(if(opened)collectionMedallion(slot) else android.graphics.BitmapFactory.decodeResource(ctx.resources,R.drawable.scm_logo)).setColor(0xFFC6A344.toInt()).setContentTitle(if(kind in listOf("chat","support"))title else ScmTranslation.text(ctx,displayTitle)).setContentText(if(kind in listOf("chat","support","broadcast"))text else ScmTranslation.text(ctx,displayText)).setContentIntent(pi).setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_EVENT).setStyle(NotificationCompat.BigTextStyle().bigText(if(kind in listOf("chat","support","broadcast"))text else ScmTranslation.text(ctx,displayText))).setDeleteIntent(ScmLiveIcon.dismissalIntent(ctx,id.hashCode())).setAutoCancel(kind!="staff_receipt").setSilent(!sound).setOnlyAlertOnce(true).setTimeoutAfter(timeoutMs).setVisibility(when{privacy(ctx,kind)==3||privacy(ctx,noticeCategory)==3||category?.lockscreenVisibility==Notification.VISIBILITY_SECRET||activeChannel.lockscreenVisibility==Notification.VISIBILITY_SECRET->NotificationCompat.VISIBILITY_SECRET;noticeCategory=="security"||privacy(ctx,kind)==2||privacy(ctx,noticeCategory)==2->NotificationCompat.VISIBILITY_PRIVATE;privacy(ctx,noticeCategory)==1||privacy(ctx,kind)==1||preview->NotificationCompat.VISIBILITY_PUBLIC;else->NotificationCompat.VISIBILITY_PRIVATE}).setPublicVersion(public).build();return try { NotificationManagerCompat.from(ctx).notify(id,id.hashCode(),n);ScmLiveIcon.refreshBadge(ctx);true } catch (_:SecurityException) { false }}
    private val registrationLock=kotlinx.coroutines.sync.Mutex()
    suspend fun register(ctx:Context,force:Boolean=false)=registrationLock.withLock {
        val token=goldVault(ctx).read()?:throw IllegalStateException("Нет активной сессии")
        val p=prefs(ctx)
        val providers=availableProviders(ctx)
        val preferred=preferredProvider(ctx)
        val ordered=listOfNotNull(preferred)+providers.filter{it!=preferred}
        val installation=p.getString("installation",null)?:UUID.randomUUID().toString().replace("-","").also{p.edit().putString("installation",it).apply()}
        var failure="Нет доступного Push-провайдера"
        for(provider in ordered){
            if(goldVault(ctx).read()!=token)return@withLock
            try {
                val push=kotlinx.coroutines.withTimeoutOrNull(20000L){withContext(Dispatchers.IO){if(provider=="fcm") Tasks.await(FirebaseMessaging.getInstance().token,15,TimeUnit.SECONDS) else kotlinx.coroutines.runInterruptible { com.huawei.hms.aaid.HmsInstanceId.getInstance(ctx).getToken(BuildConfig.HMS_APP_ID,"HCM") }}}
                if(push.isNullOrBlank()){failure="$provider: токен не получен";continue}
                if(goldVault(ctx).read()!=token)return@withLock
                val marker=java.security.MessageDigest.getInstance("SHA-256").digest((token+provider+push+BuildConfig.VERSION_CODE).toByteArray()).joinToString(""){"%02x".format(it.toInt() and 255)}
                val now=System.currentTimeMillis()
                if(!force&&registrationCurrent(ctx,provider)&&p.getBoolean("server_push",false)&&marker==p.getString("registered",null)&&now-p.getLong("registered_at",0L)<=6*60*60*1000L)return@withLock
                val registration=goldAction(token,"chat","device_register",json("installation" to installation,"push_token" to push,"push_provider" to provider,"version_code" to BuildConfig.VERSION_CODE))
                if(goldVault(ctx).read()!=token)return@withLock
                val ready=registration.optString("push_delivery")==provider+"_configured"
                p.edit().putBoolean("server_push",ready).putString("registered",marker).putLong("registered_at",now).putInt("registered_version",BuildConfig.VERSION_CODE).putString("registered_provider",provider).apply()
                if(ready)return@withLock
                failure="$provider: сервер не подтвердил конфигурацию"
            } catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:ApiError){failure="$provider: HTTP ${e.status}";if(e.status==401||e.status==403)throw e;if(goldVault(ctx).read()!=token)return@withLock}
            catch(e:Exception){failure="$provider: ${e.javaClass.simpleName}";if(goldVault(ctx).read()!=token)return@withLock}
        }
        if(goldVault(ctx).read()==token){
            p.edit().putBoolean("server_push",false).apply()
            if(force||ordered.isNotEmpty())throw IllegalStateException(failure)
        }
    }
    private var lastReleaseCheck=-1L
    private var releaseSession:String?=null
    suspend fun sync(ctx:Context,event:String,expectedSession:String?=null):Boolean = feedLock.withLock {
        val token=goldVault(ctx).read()?:return@withLock true
        if(expectedSession!=null&&token!=expectedSession)return@withLock true
        if(releaseSession!=token){releaseSession=token;lastReleaseCheck=-1L}
        val p=prefs(ctx);val now=System.currentTimeMillis()/1000
        val feed=goldAction(token,"chat","notifications");if(goldVault(ctx).read()!=token)return@withLock true
        GoldGameInvites.publish(token,feed)
        val settings=feed.optJSONObject("settings")?:JSONObject()
        GoldOverlayAuto.reconcile(ctx,feed.optJSONObject("overlay_schedule"))
        val manager=ctx.getSystemService(NotificationManager::class.java)
        clearInstalledUpdateNotices(ctx)
        // Security notices contain neither approval codes nor device identifiers.
        try {
            val fingerprint=ScmTrustedDeviceKey.fingerprint()
            val devices=gold("/auth/device/enroll/list",token).optJSONArray("devices")
            val trusted=devices!=null&&(0 until devices.length()).any{devices.optJSONObject(it)?.str("fingerprint")==fingerprint}
            val pending=if(trusted)gold("/auth/security/pending",token).rows("requests") else emptyList()
            if(goldVault(ctx).read()!=token)return@withLock true
            val activeRows=pending.filter{!it.optBoolean("code_issued")&&it.optLong("expires_in")>0&&it.str("request_id").isNotBlank()}.associateBy{"security:"+it.str("request_id")}
            val active=activeRows.keys
            manager.activeNotifications.filter{it.tag?.startsWith("security:")==true&&it.tag !in active}.forEach{manager.cancel(it.tag,it.id)}
            val previous=p.getStringSet("security_seen",emptySet()).orEmpty()
            val delivered=previous.intersect(active).toMutableSet()
            for(id in active-delivered){
                if(show(ctx,id,0,"SCM Security","Новое устройство запрашивает доступ. Откройте SCM Party для проверки.",true,false,"security",timeoutMs=activeRows.getValue(id).optLong("expires_in").coerceIn(1,300)*1000))delivered.add(id)
            }
            p.edit().putStringSet("security_seen",delivered).apply()
        }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){}
        if(goldVault(ctx).read()!=token)return@withLock true
        feed.rows("notifications").filter{it.optBoolean("read")&&it.str("kind")!="staff_receipt"}.forEach{val id=it.str("id");manager.cancel(id,id.hashCode())}
        val activeStaff=feed.optJSONArray("active_staff_tasks")?.let{a->(0 until a.length()).map{a.optString(it)}.toSet()}
        if(activeStaff!=null){
            val active=activeStaff
            manager.activeNotifications.filter{it.tag?.startsWith("staff_receipt:")==true&&it.tag !in active}.forEach{manager.cancel(it.tag,it.id)}
        }
        val seen=p.getStringSet("seen",emptySet()).orEmpty().toMutableSet();val cutoff=p.getLong("cutoff",0L);val valid=feed.rows("notifications").filter{(it.str("kind")!="staff_receipt"||activeStaff==null||it.str("id") in activeStaff)&&it.str("kind") !in listOf("update","reminder_15","reminder_5")&&(it.str("kind")!="reminder"||it.optInt("minutes") in listOf(10,30))&&!it.optBoolean("read")&&it.optDouble("expires")>now&&(it.str("id")==event||it.optDouble("created")>=cutoff||it.str("kind") in listOf("reminder","staff_receipt","invite"))}
        if(ScmNotifications.allowed(ctx)){valid.forEach{n->if(goldVault(ctx).read()!=token)return@withLock true;val id=n.str("id");if(id.isNotBlank()&&id !in seen){if((n.str("kind") in listOf("chat","support")&&GoldChatPresence.visible(n.str("room")))||show(ctx,id,n.optInt("slot"),n.str("title"),n.str("body"),settings.optBoolean("sound",true),settings.optBoolean("lockscreen_preview"),if(n.str("kind")=="reminder"&&n.optInt("minutes") in listOf(10,30))"reminder_${n.optInt("minutes")}" else n.str("kind"),n.optLong("target_uid"),n.optLong("topup_id"),n.str("room")))seen.add(id)}};p.edit().putStringSet("seen",seen.intersect(feed.rows("notifications").map{it.str("id")}.toSet())).apply()}
        p.edit().putLong("cutoff",cutoff).apply()
        // Release discovery is independent of the notification feed expiry/cutoff.
        if(scmShouldCheckRelease(event,android.os.SystemClock.elapsedRealtime(),lastReleaseCheck)&&settings.optBoolean("updates",true)&&!BuildConfig.DEBUG){
            lastReleaseCheck=android.os.SystemClock.elapsedRealtime()
            val release=try{latestRelease(token)}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){null}
            if(goldVault(ctx).read()==token&&release!=null){
                ScmUpdates.notify(ctx,JSONObject().put("code",release.code).put("version",release.name))
            }
        }
        if(goldVault(ctx).read()==token)p.edit().putLong("last_successful_sync",System.currentTimeMillis()).apply()
        ScmLiveIcon.refreshBadge(ctx)
        true
    }
}
/** A bounded catch-up window after boot or OS reclamation. Never launch a service from a job. */
class ScmDirectRecoveryWorker(ctx:Context,params:WorkerParameters):CoroutineWorker(ctx,params){
    override suspend fun doWork():Result=withContext(Dispatchers.IO){
        val app=applicationContext
        val token=goldVault(app).read()?:return@withContext Result.success()
        val prefs=ScmDirectPreferences(app)
        fun needed()=!GoldBackgroundDelivery.running&&!ScmDirectDelivery.foreground&&
            GoldBackgroundDelivery.enabled(app)&&prefs.background()&&ScmNotifications.allowed(app)&&goldVault(app).read()==token
        if(!needed())return@withContext Result.success()
        try{
            val uid=goldHttp("/chat/profile",token,JSONObject(),connectMs=7000,readMs=15000).json().optLong("uid")
            if(uid>0&&needed())kotlinx.coroutines.withTimeoutOrNull(45000L){
                val client=launch{ScmDirectDelivery.run(app,uid,token)}
                try{
                    while(client.isActive&&needed())kotlinx.coroutines.delay(1500)
                }finally{client.cancel()}
            }
            Result.success()
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){if(runAttemptCount<2)Result.retry() else Result.success()}
    }
}
class GoldPushRegisterWorker(ctx:Context,params:WorkerParameters):CoroutineWorker(ctx,params){override suspend fun doWork():Result=try{GoldPush.register(applicationContext);Result.success()}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:ApiError){if(e.status in listOf(401,403))Result.success()else Result.retry()}catch(_:Exception){Result.retry()}}
class GoldPushWorker(ctx:Context,params:WorkerParameters):CoroutineWorker(ctx,params){
    override suspend fun doWork():Result{
        val session=goldVault(applicationContext).read()?:return Result.success()
        return try{
            val event=inputData.getString("event").orEmpty()
            // A manual widget refresh must not depend on the notifications endpoint.
            if(event!="widget_refresh") { GoldPush.sync(applicationContext,event,session); GoldPush.enqueueRegistration(applicationContext) }
            if(ScmRoundWidget.hasWidgets(applicationContext) && goldVault(applicationContext).read()==session){
                try {
                    val home=goldHttp("/home",session,connectMs=7000,readMs=15000).json()
                    if(goldVault(applicationContext).read()==session) GoldHomeCache(applicationContext).save(session,home)
                } catch(e:kotlinx.coroutines.CancellationException){throw e} catch(e:Exception){
                    ScmRoundWidget.refresh(applicationContext)
                    if(event=="widget_refresh") throw e
                }
            }
            Result.success()
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:ApiError){
            if(e.status==401||(e.status==403&&e.detail=="access_denied")){
                if(goldVault(applicationContext).read()==session){goldVault(applicationContext).clear();GoldHomeCache(applicationContext).clear(session);GoldPush.clear(applicationContext)}
                Result.success()
            }else Result.retry()
        }catch(_:Exception){Result.retry()}
    }
}
class GoldFirebaseService:FirebaseMessagingService(){override fun onNewToken(token:String){GoldPush.schedule(this)};override fun onMessageReceived(message:RemoteMessage){if(message.data["type"]=="refresh"){GoldPush.enqueue(this,message.data["event"].orEmpty(),urgent=true);GoldPush.enqueueRegistration(this)}}}
class GoldBootReceiver:android.content.BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        GoldPush.schedule(context)
        if(intent.action in listOf(Intent.ACTION_BOOT_COMPLETED,Intent.ACTION_MY_PACKAGE_REPLACED)){
            GoldPush.enqueue(context,urgent=true)
            GoldPush.recoverDirect(context)
            // Boot recovery uses constrained WorkManager jobs. Foreground fallback starts from visible UI.
            GoldPush.enqueueRegistration(context)
        }
        ScmLiveIcon.reconcile(context)
    }
}

/** Explicit update events bypass the cooldown; normal polling does not. */
internal fun scmShouldCheckRelease(event:String,now:Long,last:Long):Boolean = event.startsWith("update:") || (event.isBlank()&&(last<0||now<last||now-last>=60000L))

class GoldHuaweiService:com.huawei.hms.push.HmsMessageService(){
    override fun onNewToken(token:String){GoldPush.schedule(this)}
    override fun onMessageReceived(message:com.huawei.hms.push.RemoteMessage){
        val data=runCatching{JSONObject(message.data)}.getOrNull()?:return
        if(data.optString("type")=="refresh"){GoldPush.enqueue(this,data.optString("event"),urgent=true);GoldPush.enqueueRegistration(this)}
    }
}
