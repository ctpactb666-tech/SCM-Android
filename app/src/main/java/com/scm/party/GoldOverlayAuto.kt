package com.scm.party

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONObject

internal object GoldOverlayAuto {
    private fun prefs(ctx:Context)=ctx.getSharedPreferences("scm_overlay_schedule",Context.MODE_PRIVATE)
    private fun key(actor:Long,slot:Int,round:String)="opened:$actor:$slot:$round"
    private val pending=mutableMapOf<String,Long>()
    @Synchronized fun markOpened(ctx:Context,actor:Long,slot:Int,round:String){
        val k=key(actor,slot,round);pending.remove(k)
        prefs(ctx).edit().putLong(k,System.currentTimeMillis()).apply()
        NotificationManagerCompat.from(ctx).cancel("overlay:$round",8500+slot)
    }
    private fun alarm(ctx:Context,slot:Int,flags:Int)=PendingIntent.getBroadcast(ctx,8400+slot,Intent(ctx,GoldOverlayAlarm::class.java).putExtra("slot",slot),flags or PendingIntent.FLAG_IMMUTABLE)
    @Synchronized fun cancel(ctx:Context){
        val am=ctx.getSystemService(AlarmManager::class.java)
        for(slot in 1..2)alarm(ctx,slot,PendingIntent.FLAG_NO_CREATE)?.let{am.cancel(it);it.cancel()}
    }
    fun openIntent(ctx:Context,actor:Long,slot:Int,round:String,automatic:Boolean=false)=Intent(ctx,GoldRosterOverlay::class.java).putExtra("actor",actor).putExtra("slot",slot).putExtra("round",round).putExtra("automatic",automatic).putExtra("require_active",true)
    private fun notify(ctx:Context,actor:Long,slot:Int,round:String,start:Long){
        if(!ScmNotifications.allowed(ctx))return
        ScmNotifications.channels(ctx)
        val pi=PendingIntent.getForegroundService(ctx,8500+slot,openIntent(ctx,actor,slot,round),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n=NotificationCompat.Builder(ctx,ScmNotifications.CHANNEL).setSmallIcon(R.drawable.ic_scm_notification).setContentTitle("SCM Party · "+ScmTranslation.text(ctx,"Сбор №")+slot).setContentText(ScmTranslation.text(ctx,"До сбора не более 5 минут")).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setAutoCancel(true).setTimeoutAfter((start-System.currentTimeMillis()).coerceAtLeast(1L)).setContentIntent(pi).addAction(R.drawable.ic_scm_overlay_launch,ScmTranslation.text(ctx,"Открыть игровой список"),pi).build()
        if(android.os.Build.VERSION.SDK_INT>=33&&ContextCompat.checkSelfPermission(ctx,android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)return
        try{NotificationManagerCompat.from(ctx).notify("overlay:$round",8500+slot,n)}
        catch(_:SecurityException){/* Permission may be revoked between check and delivery. */}
    }
    @Synchronized fun reconcile(ctx:Context,schedule:JSONObject?,onlySlot:Int=0){
        if(onlySlot==0)cancel(ctx)
        val actor=schedule?.optLong("actor")?:0
        if(!GoldOverlayPreference.automatic(ctx,actor)||!Settings.canDrawOverlays(ctx)||goldVault(ctx).read()==null)return
        val now=System.currentTimeMillis()
        val p=prefs(ctx)
        val edit=p.edit()
        p.all.forEach{(k,v)->if(v is Long&&v<now-2*86400000L)edit.remove(k)}
        edit.apply()
        pending.entries.removeAll{now-it.value>600000L}
        for(row in schedule!!.rows("events").sortedBy{it.optLong("start_ms")}){
            val slot=row.optInt("slot");val round=row.str("round");val serverDue=row.optLong("due_ms");val start=row.optLong("start_ms");val due=start-300000L
            if(slot !in 1..2||round.isBlank()||round.length>128||start<=now||serverDue<=0L||serverDue>=start||(onlySlot!=0&&slot!=onlySlot))continue
            val k=key(actor,slot,round)
            if(p.contains(k))continue
            if(due>now){
                val am=ctx.getSystemService(AlarmManager::class.java)
                val pi=alarm(ctx,slot,PendingIntent.FLAG_UPDATE_CURRENT)?:continue
                try{if(ScmNotifications.exact(ctx))am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,due,pi)else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,due,pi)}catch(_:SecurityException){am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,due,pi)}
            }else{
                if(now-(pending[k]?:0L)<30000L)continue
                pending[k]=now
                if(!p.contains("notice:$k")){notify(ctx,actor,slot,round,start);p.edit().putLong("notice:$k",now).apply()}
                if(!ctx.getSystemService(KeyguardManager::class.java).isKeyguardLocked){
                    try{if(ScmDynamicOverlay.running)ctx.startService(Intent(ctx,ScmDynamicOverlay::class.java).setAction("show_roster").putExtra("actor",actor).putExtra("slot",slot).putExtra("round",round))else ContextCompat.startForegroundService(ctx,openIntent(ctx,actor,slot,round,true))}
                    catch(_:Exception){/* private notification provides user-initiated fallback */}
                }
            }
        }
    }
}

class GoldOverlayAlarm:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        val slot=intent.getIntExtra("slot",0)
        if(slot !in 1..2)return
        val result=goAsync()
        val ctx=context.applicationContext
        CoroutineScope(Dispatchers.IO).launch{
            try{
                val token=goldVault(ctx).read()?:return@launch
                val schedule=withTimeoutOrNull(8500){goldHttp("/collections/overlay_schedule",token,JSONObject(),connectMs=3000,readMs=5000).json()}
                if(goldVault(ctx).read()==token&&schedule!=null)GoldOverlayAuto.reconcile(ctx,schedule,slot)
            }catch(_:Exception){GoldPush.enqueue(ctx)}finally{result.finish()}
        }
    }
}

@Composable internal fun GoldOverlayQuickDialog(token:String,actor:Long,close:()->Unit){
    val ctx=LocalContext.current;val scope=rememberCoroutineScope()
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    ScmDialog(onDismissRequest={if(!busy)close()},title={Text(scmTr("Игровой оверлей"))},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(scmTr("Выберите сбор"))
            if(error.isNotBlank())ScmBanner(error,true)
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            for(slot in 1..2)ScmButton({
                if(!Settings.canDrawOverlays(ctx)){GoldOverlayPreference.set(ctx,actor,true);overlaySettings(ctx);return@ScmButton}
                scope.launch{
                    busy=true;error=""
                    try{
                        val d=goldAction(token,"collections","shortlist",json("slot" to slot))
                        if(d.str("status")!="active"||d.str("round").isBlank()){error="Нет активного сбора";return@launch}
                        if(goldVault(ctx).read()!=token)return@launch
                        GoldOverlayPreference.set(ctx,actor,true)
                        ContextCompat.startForegroundService(ctx,GoldOverlayAuto.openIntent(ctx,actor,slot,d.str("round")));close()
                    }catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{busy=false}
                }
            },Modifier.fillMaxWidth(),!busy){Text(scmTr("Сбор №")+slot)}
        }
    },confirmButton={TextButton(onClick=close,enabled=!busy){Text(scmTr("Закрыть"))}})
}
