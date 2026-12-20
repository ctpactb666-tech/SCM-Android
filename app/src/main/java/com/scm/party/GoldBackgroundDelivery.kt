package com.scm.party

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*

/** User-controlled, visible fallback for installations where FCM is not available.
 * A normal Recents swipe does not stop the service. Android still controls process
 * lifetime, networking and battery policy; a force-stop must be respected.
 */
internal object GoldBackgroundDelivery {
    private const val PREFS="scm_background_delivery"
    private const val ENABLED="enabled"
    @Volatile var running=false
        internal set
    fun enabled(ctx:Context)=ctx.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getBoolean(ENABLED,true)
    fun setEnabled(ctx:Context,value:Boolean){
        ctx.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putBoolean(ENABLED,value).apply()
        if(value){
            GoldPush.schedule(ctx)
            val started=startIfEnabled(ctx)
            val message=when{
                !ScmNotifications.allowed(ctx)->"Разрешите уведомления в настройках Android"
                goldVault(ctx).read()==null->"Фоновая доставка запустится после входа"
                started->"Фоновая доставка разрешена"
                else->"Не удалось запустить службу. Откройте SCM и повторите попытку."
            }
            android.widget.Toast.makeText(ctx,message,android.widget.Toast.LENGTH_SHORT).show()
        }else ctx.stopService(Intent(ctx,GoldBackgroundService::class.java))
    }
    fun startIfEnabled(ctx:Context):Boolean {
        if(!enabled(ctx)||goldVault(ctx).read()==null||!ScmNotifications.allowed(ctx))return false
        if(running)return true
        // Invoke only from a visible activity or explicit user action, not a boot worker.
        return runCatching{ContextCompat.startForegroundService(ctx,Intent(ctx,GoldBackgroundService::class.java));true}.getOrDefault(false)
    }
    fun status(ctx:Context):String=when{
        !enabled(ctx)->"Резервная доставка отключена"
        running->"Резервная служба активна"
        goldVault(ctx).read()==null->"Запустится после входа в аккаунт"
        !ScmNotifications.allowed(ctx)->"Сначала разрешите уведомления Android"
        else->"Разрешено · запустите службу"
    }
}

internal fun scmBackgroundPollDelay(failures:Int):Long=if(failures<=0)15000L else (15000L*(1L shl failures.coerceIn(1,4))).coerceAtMost(120000L)

class GoldBackgroundService:Service(){
    companion object{
        private const val CHANNEL="scm_background_status"
        private const val ID=41057
        private const val STOP="com.scm.party.STOP_BACKGROUND_DELIVERY"
    }
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var worker:Job?=null
    private var direct:Job?=null
    private suspend fun directDelivery(){
        val app=applicationContext
        val prefs=ScmDirectPreferences(app)
        while(currentCoroutineContext().isActive&&GoldBackgroundDelivery.enabled(app)){
            val token=goldVault(app).read()?:break
            if(!prefs.background()||!ScmNotifications.allowed(app)){delay(2000);continue}
            try{
                val uid=goldHttp("/chat/profile",token,org.json.JSONObject(),connectMs=7000,readMs=15000).json().optLong("uid")
                check(uid>0)
                coroutineScope{
                    val client=launch{ScmDirectDelivery.run(app,uid,token)}
                    try{
                        while(client.isActive&&prefs.background()&&GoldBackgroundDelivery.enabled(app)&&ScmNotifications.allowed(app)&&goldVault(app).read()==token)delay(1500)
                    }finally{client.cancelAndJoin()}
                }
            }catch(e:CancellationException){throw e}catch(_:Exception){delay(15000)}
            delay(1000)
        }
    }
    private val reconnect=kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    private var networkCallback:android.net.ConnectivityManager.NetworkCallback?=null
    override fun onCreate(){
        super.onCreate()
        val cm=getSystemService(android.net.ConnectivityManager::class.java)
        val callback=object:android.net.ConnectivityManager.NetworkCallback(){
            override fun onAvailable(network:android.net.Network){reconnect.trySend(Unit);ScmDirectDelivery.networkChanged()}
        }
        runCatching{cm.registerDefaultNetworkCallback(callback)}.onSuccess{networkCallback=callback}
    }
    override fun onBind(intent:Intent?):IBinder?=null

    private fun promote(){
        val manager=getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL,ScmTranslation.text(this,"SCM · фоновая доставка"),NotificationManager.IMPORTANCE_LOW).apply{
            setSound(null,null);enableVibration(false);setShowBadge(false);lockscreenVisibility=android.app.Notification.VISIBILITY_PRIVATE
        })
        val open=PendingIntent.getActivity(this,ID,Intent(this,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("scm_notice_kind","notifications"),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop=PendingIntent.getService(this,ID+1,Intent(this,GoldBackgroundService::class.java).setAction(STOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n=NotificationCompat.Builder(this,CHANNEL)
            .setSmallIcon(R.drawable.ic_scm_notification).setContentTitle("SCM Party")
            .setContentText(ScmTranslation.text(this,"Резервная доставка · Android требует служебное уведомление")).setContentIntent(open)
            .addAction(R.drawable.ic_scm_close_small,ScmTranslation.text(this,"Выключить"),stop)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build()
        ServiceCompat.startForeground(this,ID,n,if(Build.VERSION.SDK_INT>=34)ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
    }

    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action==STOP){GoldBackgroundDelivery.setEnabled(this,false);stopSelf();return START_NOT_STICKY}
        try{promote()}catch(_:Exception){stopSelf();return START_NOT_STICKY}
        if(!GoldBackgroundDelivery.enabled(this)||goldVault(this).read()==null||!ScmNotifications.allowed(this)){
            stopSelf();return START_NOT_STICKY
        }
        GoldBackgroundDelivery.running=true
        if(direct?.isActive!=true)direct=scope.launch(Dispatchers.IO){directDelivery()}
        if(worker?.isActive!=true)worker=scope.launch{
            var cycle=0
            var failures=0
            while(isActive&&GoldBackgroundDelivery.enabled(this@GoldBackgroundService)&&goldVault(this@GoldBackgroundService).read()!=null&&ScmNotifications.allowed(this@GoldBackgroundService)){
                val session=goldVault(this@GoldBackgroundService).read()?:break
                try{
                    // Check every 15 seconds when connected. Release polling is less frequent.
                    if(cycle%8==0)GoldPush.enqueueRegistration(this@GoldBackgroundService)
                    GoldPush.sync(this@GoldBackgroundService,if(cycle++%8==0)"" else "background",session)
                    failures=0
                }catch(e:CancellationException){throw e}
                catch(e:ApiError){
                    if(e.status==401||(e.status==403&&e.detail=="access_denied")){
                        // A response for a previous login must not clear a newer session.
                        if(goldVault(this@GoldBackgroundService).read()==session){
                            goldVault(this@GoldBackgroundService).clear()
                            GoldPush.clear(this@GoldBackgroundService)
                            break
                        }
                        failures=0;cycle=0;continue
                    }
                    failures=(failures+1).coerceAtMost(4)
                }catch(_:Exception){failures=(failures+1).coerceAtMost(4)}
                if(goldVault(this@GoldBackgroundService).read()!=session){failures=0;cycle=0;continue}
                val restored=withTimeoutOrNull(scmBackgroundPollDelay(failures)){reconnect.receive();true}?:false
                if(restored){failures=0;cycle=0}
            }
            stopSelf()
        }
        return START_STICKY
    }
    override fun onDestroy(){
        GoldBackgroundDelivery.running=false
        networkCallback?.let{callback->runCatching{getSystemService(android.net.ConnectivityManager::class.java).unregisterNetworkCallback(callback)}}
        networkCallback=null
        scope.cancel()
        reconnect.close()
        ServiceCompat.stopForeground(this,ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
