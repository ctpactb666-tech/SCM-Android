package com.scm.party

import android.content.Context
import android.media.RingtoneManager
import android.media.AudioAttributes
import android.os.SystemClock
import android.app.NotificationManager

/** Process-local foreground room; cleared immediately on Activity stop. */
internal object GoldChatPresence {
    @Volatile private var openRoom=""
    @Volatile private var active=false
    private var lastSound=0L
    fun enter(room:String){openRoom=room;active=true}
    fun leave(room:String){if(openRoom==room){active=false;openRoom=""}}
    fun background(){active=false;openRoom=""}
    fun visible(room:String)=active&&room.isNotBlank()&&room==openRoom
    fun sound(ctx:Context,room:String){
        if(!visible(room)||!ScmNotifications.allowed(ctx))return
        val now=SystemClock.elapsedRealtime()
        if(now-lastSound<650)return
        val manager=ctx.getSystemService(NotificationManager::class.java)
        if(manager.currentInterruptionFilter!=NotificationManager.INTERRUPTION_FILTER_ALL)return
        val channel=manager.getNotificationChannel(GoldPush.categoryChannel(ctx,if(room=="scm")"chat" else "support"))?:return
        if(channel.importance==NotificationManager.IMPORTANCE_NONE||channel.sound==null)return
        lastSound=now
        runCatching{
            RingtoneManager.getRingtone(ctx,channel.sound)?.apply{
                audioAttributes=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build()
                play()
            }
        }
    }
}
