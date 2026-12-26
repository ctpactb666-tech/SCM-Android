package com.scm.party

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Restore a session association only after proving possession of an already trusted key. */
private suspend fun restoreDirectDevice(ctx:Context,uid:Long,token:String):Boolean=withContext(Dispatchers.IO){
    if(uid<=0L||goldVault(ctx).read()!=token)return@withContext false
    val fingerprint=ScmTrustedDeviceKey.fingerprint()
    val key=ScmTrustedDeviceKey.publicKey()
    val ch=gold("/auth/device/enroll/rebind_start",token,json("public_key" to key))
    if(ch.getLong("uid")!=uid||ch.str("purpose")!="rebind"||ch.str("fingerprint")!=fingerprint||
        goldVault(ctx).read()!=token)return@withContext false
    val proof=ScmTrustedDeviceKey.sign(uid,ch.str("generation"),"rebind",ch.str("request_id"),ch.str("nonce"))
    if(ScmTrustedDeviceKey.fingerprint()!=fingerprint||goldVault(ctx).read()!=token)return@withContext false
    val result=gold("/auth/device/enroll/rebind_complete",token,json(
        "request_id" to ch.str("request_id"),"public_key" to key,"signature" to proof))
    result.str("status")=="trusted"&&result.str("fingerprint")==fingerprint&&goldVault(ctx).read()==token
}

internal class ScmDirectRegistration(private val restore:(suspend ()->Boolean)?=null){
    private var retryAfter=0L
    private val lock=Mutex()
    private var expires=0L
    private var kid=""
    suspend fun invalidate()=lock.withLock{expires=0L}
    suspend fun key(register:suspend ()->String):String=lock.withLock{
        if(kid.isBlank()||android.os.SystemClock.elapsedRealtime()>=expires){
            kid=try{register()}catch(e:ApiError){
                val now=android.os.SystemClock.elapsedRealtime()
                if(e.status!=403||e.detail!="direct_device_required"||restore==null||now<retryAfter)throw e
                retryAfter=now+60000L
                if(!restore.invoke())throw e
                register()
            }
            expires=android.os.SystemClock.elapsedRealtime()+3600000L
        }
        kid
    }
}

/** One connection per verified dialog, shared by the activity and the visible delivery service. */
internal class ScmDirectRoom(val session:ScmDirectSession){
    val inboxPending=java.util.concurrent.atomic.AtomicBoolean(false)
    val connected=MutableStateFlow(false)
    val revision=MutableStateFlow(0L)
    val transfers=MutableStateFlow<Map<UUID,Long>>(emptyMap())
    @Volatile var visible=false
    @Volatile var composingUntil=0L
    @Volatile var recording=false
    @Volatile var source:String?=null
    @Volatile var invited=false
    val peerStatus=MutableStateFlow("offline")
    fun typed(value:String){composingUntil=if(value.isBlank())0L else android.os.SystemClock.elapsedRealtime()+4000L}
    val status=MutableStateFlow("Подключаемся…")
    fun outgoing(){touch();nextPoll=0L}
    fun retry(){nextPoll=0L;if(!connected.value)job?.cancel()}
    
    @Volatile var nextPoll=0L
    @Volatile var job:Job?=null
    @Volatile var removed=false
    @Volatile var activity=0L
    fun touch(){activity=android.os.SystemClock.elapsedRealtime()}
    fun focus(value:Boolean){visible=value;touch();if(value)nextPoll=0}
    suspend fun exchange(remote:DirectPeer,notify:(UUID)->Unit,refresh:()->Unit)=coroutineScope{
        var sent=""
        var nextBeat=0L
        var nextMedia=0L
        var nextMailbox=0L
        var unsent=false
        suspend fun syncInbox(){
            if(session.sync(remote,notify)){
                revision.update{it+1}
                refresh()
            }
        }
        val link=async{
            session.link(remote,{open->
                connected.value=open
                status.value=if(!open)"Повторяем подключение…" else if(session.viaRelay)"Защищённая пересылка" else "Прямая связь"
                if(!open){transfers.value=emptyMap();peerStatus.value="offline"}
                touch()
            },{
                touch()
                revision.update{it+1}
                refresh()
            },{id,amount->
                touch()
                if(visible)transfers.update{it+(id to amount)}
            },notify)
        }
        try{
            while(isActive&&!link.isCompleted){
                if(!connected.value){
                    val now=android.os.SystemClock.elapsedRealtime()
                    if(session.hasWaiting())unsent=true
                    if(now>=nextMailbox&&(inboxPending.getAndSet(false)||unsent)){
                        // Messages written while ICE or the relay is connecting need not wait for it.
                        if(session.hasWaiting())session.bindWaiting(remote)
                        syncInbox()
                        unsent=false
                        nextMailbox=now+1500L
                    }
                    session.advertiseQueued(remote)
                }
                if(connected.value){
                    val now=android.os.SystemClock.elapsedRealtime()
                    if(!visible&&now-activity>60000L&&!(session.peerKeepAlive&&now-session.lastPresence<10000L))break
                    val state=when{
                        visible&&recording->"recording"
                        visible&&now<composingUntil->"typing"
                        else->"online"
                    }
                    if(state!=sent||now>=nextBeat){
                        session.presence(state,visible)
                        sent=state;nextBeat=now+3500
                    }
                    peerStatus.value=if(now-session.lastPresence<10000L)session.peerActivity else "offline"
                    if(session.hasWaiting())session.bindWaiting(remote)
                    if(now>=nextMedia){
                        nextMedia=now+2500L
                        session.waitingMedia()?.let{session.download(it,remote,false)}
                    }
                    if(inboxPending.getAndSet(false)||session.pending(remote)){
                        syncInbox()
                        touch()
                    }
                }
                delay(if(visible)500L else 1500L)
            }
            if(link.isCompleted)link.await()
        }finally{link.cancel()}
    }
}

internal object ScmDirectDelivery{
    @Volatile var foreground=false
    val changes=MutableStateFlow(0L)
    private const val CHANNEL="scm_direct_local_v1"
    private const val NOTICE=41061
    private fun tag(uid:Long,room:UUID)="direct:$uid:$room"
    private fun prefs(ctx:Context,uid:Long)=ctx.getSharedPreferences("scm_private_chat_options_$uid",Context.MODE_PRIVATE)
    val badgeRevision=MutableStateFlow(0L)
    fun unread(ctx:Context,uid:Long,id:UUID):Int{
        val p=prefs(ctx,uid)
        return if(p.getBoolean("$id:unread",false))p.getInt("$id:count",1).coerceAtLeast(1) else 0
    }
    fun total(ctx:Context,uid:Long):Int{
        if(uid<=0)return 0
        val all=prefs(ctx,uid).all
        return all.entries.filter{it.key.endsWith(":unread")&&it.value==true}.sumOf{
            (all[it.key.removeSuffix(":unread")+":count"] as? Int)?:1
        }.coerceIn(0,999)
    }
    @Synchronized fun markUnread(ctx:Context,uid:Long,id:UUID):Int{
        val count=(unread(ctx,uid,id)+1).coerceAtMost(999)
        prefs(ctx,uid).edit().putBoolean("$id:unread",true).putInt("$id:count",count).apply()
        badgeRevision.update{it+1}
        return count
    }
    @Synchronized fun seen(ctx:Context,uid:Long,id:UUID){
        prefs(ctx,uid).edit().putBoolean("$id:unread",false).remove("$id:count").apply()
        badgeRevision.update{it+1}
        ctx.getSystemService(NotificationManager::class.java).cancel(tag(uid,id),NOTICE)
    }
    private fun ensureChannel(ctx:Context):NotificationManager{
        val nm=ctx.getSystemService(NotificationManager::class.java)
        if(nm.getNotificationChannel(CHANNEL)!=null)return nm
        nm.createNotificationChannel(NotificationChannel(CHANNEL,"SCM · Личные сообщения",NotificationManager.IMPORTANCE_HIGH).apply{
            setShowBadge(false)
            lockscreenVisibility=android.app.Notification.VISIBILITY_PRIVATE
        })
        return nm
    }
    fun channelSettings(ctx:Context):Intent{
        ensureChannel(ctx)
        return Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,ctx.packageName)
            .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID,CHANNEL)
    }
    fun soundEnabled(ctx:Context):Boolean{
        val channel=ensureChannel(ctx).getNotificationChannel(CHANNEL)
        return ScmNotifications.allowed(ctx)&&channel!=null&&channel.importance>=NotificationManager.IMPORTANCE_DEFAULT&&channel.sound!=null
    }
    private fun notify(ctx:Context,uid:Long,id:UUID,token:String){
        val preview=runCatching{
            val d=ScmPrivateDirectory(ctx,uid).list().find{it.room==id}?:return@runCatching null
            val m=ScmPrivateHistory(ctx,uid).page(id,limit=12).firstOrNull{it.sender==d.peer}?:return@runCatching null
            val mime=m.attachment?.mime.orEmpty()
            val body=when{
                m.voice!=null -> "Голосовое сообщение"
                mime.startsWith("image/")->"Фото"
                mime.startsWith("video/")->"Видео"
                m.attachment!=null -> "Файл"
                else -> m.text.orEmpty()
            }
            directSnippet(d.nickname,48) to directSnippet(body,92)
        }.getOrNull()
        if(goldVault(ctx).read()==token)postDirect(ctx,uid,id,preview)
    }
    @android.annotation.SuppressLint("MissingPermission")
    @Synchronized private fun postDirect(ctx:Context,uid:Long,id:UUID,preview:Pair<String,String>?){
        val prefs=prefs(ctx,uid)
        val count=markUnread(ctx,uid,id)
        if(prefs.getLong("$id:mute",0L)>System.currentTimeMillis()||!ScmNotifications.allowed(ctx))return
        val nm=ensureChannel(ctx)
        val intent=Intent(ctx,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("scm_notice_kind","direct").putExtra("scm_notice_room",id.toString())
        intent.data=android.net.Uri.parse("scm-notice://direct/$id")
        val open=PendingIntent.getActivity(ctx,id.hashCode(),intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val locked=ctx.getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked
        val show=!locked&&prefs.getBoolean("$id:preview",true)
        val generic=if(count==1)"Новое личное сообщение" else "Личные сообщения · $count"
        val redacted=NotificationCompat.Builder(ctx,CHANNEL).setSmallIcon(R.drawable.ic_scm_notification)
            .setContentTitle("SCM Party").setContentText(generic).build()
        val n=NotificationCompat.Builder(ctx,CHANNEL).setSmallIcon(R.drawable.ic_scm_notification)
            .setPublicVersion(redacted)
            .setContentTitle(if(!locked&&!preview?.first.isNullOrBlank())preview?.first else "SCM Party")
            .setSubText("Личные сообщения")
            .setContentText(if(show&&!preview?.second.isNullOrBlank())preview?.second else generic).setNumber(count).setContentIntent(open)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setOnlyAlertOnce(false).setAutoCancel(true).build()
        nm.notify(tag(uid,id),NOTICE,n)
    }
    private class Account(val ctx:Context,val uid:Long,val token:String){
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val rooms=ConcurrentHashMap<UUID,ScmDirectRoom>()
        val registration=ScmDirectRegistration{restoreDirectDevice(ctx,uid,token)}
        val slots=Semaphore(4)
        var users=0
        fun room(d:ScmPrivateDialog)=rooms.computeIfAbsent(d.room){ScmDirectRoom(ScmDirectSession(ctx,uid,d,token).also{it.registration=registration})}
        private val crypto by lazy{ScmDirectCrypto.load(ScmPrivateVault(ctx,uid))}
        @Volatile private var inboxWorks=false
        private val seenSignals=LinkedHashSet<String>()
        suspend fun discover(directory:ScmPrivateDirectory){
            registration.key{
                goldHttp("/chat/direct_register",token,org.json.JSONObject().put("public_key",crypto.bundle)).json().getString("kid")
            }
            val requests=goldHttp("/chat/direct_inbox",token,org.json.JSONObject()).json().getJSONArray("requests")
            inboxWorks=true
            if(requests.length()==0)return
            val dialogs=directory.list().associateBy{it.peer}.toMutableMap()
            for(i in 0 until requests.length()){
                val row=requests.getJSONObject(i)
                val peer=row.getLong("peer")
                val nonce=row.getString("nonce")
                val signalKey="$peer:${row.getString("source")}:$nonce"
                val repeated=signalKey in seenSignals
                // Pending ciphertext remains discoverable until the receiver acknowledges it.
                if(peer<=0L||peer==uid||(repeated&&!row.optBoolean("pending")))continue
                val d=dialogs[peer]?:kotlin.run{
                    if(!row.optBoolean("start"))return@run null
                    val profile=try{
                        goldHttp("/chat/user_profile",token,org.json.JSONObject().put("room","scm").put("uid",peer)).json().takeIf{it.optLong("uid")==peer}
                    }catch(e:CancellationException){throw e}catch(_:Exception){null}
                    if(goldVault(ctx).read()!=token)return
                    directory.open(peer,profile?.str("nickname").orEmpty().ifBlank{"Участник SCM"},profile?.str("tag").orEmpty(),profile?.str("avatar_version")).also{dialogs[peer]=it}
                }?:continue
                val r=room(d)
                if(row.optBoolean("start"))r.inboxPending.set(true)
                if(!r.connected.value){
                    r.source=row.getString("source")
                    r.invited=true;if(!repeated)r.nextPoll=0
                }
                seenSignals.add(signalKey)
                if(seenSignals.size>256)seenSignals.remove(seenSignals.first())
            }
        }
        fun start()=scope.launch{
            val directoryForInbox=ScmPrivateDirectory(ctx,uid)
            launch{
                val privacy=ctx.getSharedPreferences("scm_privacy_draft_$uid",Context.MODE_PRIVATE)
                while(isActive){
                    if(privacy.getString("rule_2","all")=="all" && goldVault(ctx).read()==token){
                        try{goldAction(token,"chat","heartbeat")}
                        catch(e:CancellationException){throw e}catch(_:Exception){}
                    }
                    delay(45000L)
                }
            }
            launch{
                while(isActive){
                    try{discover(directoryForInbox)}catch(e:CancellationException){throw e}catch(e:Exception){if(e is ApiError&&e.detail in setOf("direct_registration_required","direct_device_required"))registration.invalidate();inboxWorks=false;delay(8000)}
                    delay(if(foreground)6000L else 12000L)
                }
            }
            val directory=ScmPrivateDirectory(ctx,uid)
            var cursor=0
            var refresh=0L
            var list=emptyList<ScmPrivateDialog>()
            while(isActive){
                try{
                    if(goldVault(ctx).read()!=token){scope.cancel();break}
                    val now=android.os.SystemClock.elapsedRealtime()
                    if(now>=refresh){
                        list=directory.list()
                        refresh=now+8000
                        val valid=list.map{it.room}.toSet()
                        rooms.entries.forEach{(id,r)->if(id !in valid&&!r.visible){r.removed=true;r.job?.cancel();rooms.remove(id,r)}}
                    }
                    rooms.forEach{(id,r)->if((r.visible||r.invited)&&!r.removed)launchRoom(r,id,directory,now)}
                    if(list.isNotEmpty()){
                        repeat(minOf(4,list.size)){
                            val d=list[cursor%list.size]
                            cursor=(cursor+1)%list.size
                            val r=room(d)
                            if(!r.visible)launchRoom(r,d.room,directory,now)
                        }
                    }
                }catch(e:CancellationException){throw e}catch(_:Exception){delay(3000)}
                delay(1000)
            }
        }
        private fun launchRoom(r:ScmDirectRoom,id:UUID,directory:ScmPrivateDirectory,now:Long){
            if(r.removed||r.job?.isCompleted==false||now<r.nextPoll)return
            val bg=!r.visible
            if(bg&&!slots.tryAcquire())return
            r.nextPoll=now+12000L
            r.job=scope.launch{
                try{
                    val s=r.session
                    val resumeMedia=!r.visible&&s.waitingMedia()!=null
                    if(!r.visible&&!r.invited&&!s.hasWaiting()&&!resumeMedia){
                        val previous=s.pin()?:return@launch
                        if(!s.pending(previous)){
                            if(inboxWorks)return@launch
                            s.prepare()
                            if(!s.requested(previous))return@launch
                        }
                    }
                    r.status.value="Подключаемся…"
                    val remote=s.resolve(r.source)?:run{
                        r.status.value=if(s.pin()!=null)"Проверьте устройство собеседника" else "Устройство пока недоступно"
                        r.source=null
                        return@launch
                    }
                    r.source=null
                    if(r.removed||goldVault(ctx).read()!=token||s.pin()!=remote)return@launch
                    s.bindWaiting(remote)
                    r.inboxPending.set(false)
                    if(s.sync(remote)){
                        r.revision.update{it+1}
                        if(!r.visible&&!r.removed&&goldVault(ctx).read()==token)runCatching{notify(ctx,uid,id,token)}
                        if(!r.removed)runCatching{directory.touch(id)}
                        changes.update{it+1}
                    }
                    if(!r.visible&&!r.invited&&!resumeMedia&&!s.pending(remote)&&!s.requested(remote)){r.invited=false;return@launch}
                    r.invited=false
                    r.exchange(remote,{
                        if(!r.visible&&!r.removed&&goldVault(ctx).read()==token)runCatching{notify(ctx,uid,id,token)}
                    },{
                        if(!r.removed)runCatching{directory.touch(id)}
                        changes.update{it+1}
                    })
                }catch(_:TimeoutCancellationException){
                    r.status.value="Нет прямого соединения"
                    if(!r.visible)r.nextPoll=android.os.SystemClock.elapsedRealtime()+30000L
                }catch(e:CancellationException){throw e}catch(e:Exception){
                    if(e is ApiError && e.detail in setOf("direct_registration_required","direct_device_required"))registration.invalidate()
                    r.status.value=when{
                        e is ApiError && e.detail in setOf("direct_device_required","device_proof_invalid")->"Не подтверждён сеанс · проверьте вход"
                        e is ApiError && e.status==404->"Обновите сервер SCM"
                        e is ApiError && e.detail=="direct_key_conflict"->"Конфликт ключей устройства"
                        e is ApiError && e.detail=="direct_unavailable"->"Переписка недоступна"
                        e is ApiError && e.status==429->"Слишком много попыток"
                        e is ApiError->"Сервис чата недоступен (${e.status})"
                        e is java.net.UnknownHostException->"Нет связи с сервером"
                        else->"Нет прямого соединения"
                    }
                    if(!r.visible)r.nextPoll=android.os.SystemClock.elapsedRealtime()+15000L
                }finally{
                    if(r.visible&&r.nextPoll!=0L)r.nextPoll=android.os.SystemClock.elapsedRealtime()+3000L
                    if(bg)slots.release()
                }
            }
        }
    }
    private var current:Account?=null
    @Synchronized fun networkChanged(){
        current?.rooms?.values?.forEach{room->
            if(!room.connected.value && !room.removed)room.retry()
        }
    }
    @Synchronized private fun account(ctx:Context,uid:Long,token:String):Account{
        val old=current
        if(old!=null&&old.uid==uid&&old.token==token&&old.scope.isActive)return old
        old?.scope?.cancel()
        return Account(ctx.applicationContext,uid,token).also{current=it}
    }
    @Synchronized fun room(ctx:Context,uid:Long,token:String,d:ScmPrivateDialog):ScmDirectRoom{
        if(token.isBlank())return ScmDirectRoom(ScmDirectSession(ctx,uid,d,token))
        return account(ctx,uid,token).room(d)
    }
    suspend fun remove(ctx:Context,uid:Long,id:UUID){
        val r=synchronized(this){current?.takeIf{it.uid==uid}?.rooms?.get(id)}
        r?.removed=true
        r?.job?.cancelAndJoin()
        seen(ctx,uid,id)
    }
    suspend fun run(ctx:Context,uid:Long,token:String){
        if(uid<=0||token.isBlank()||goldVault(ctx).read()!=token)return
        val owner=synchronized(this){
            account(ctx,uid,token).also{if(it.users++==0)it.start()}
        }
        try{owner.scope.coroutineContext.job.join()}finally{
            synchronized(this){
                if(--owner.users==0){
                    owner.scope.cancel()
                    if(current===owner)current=null
                }
            }
        }
    }
}

internal fun directSnippet(text:String,limit:Int):String{
    val clean=text.replace(Regex("""[\s\p{Cc}\u202A-\u202E\u2066-\u2069]+""")," ").trim()
    return if(clean.codePointCount(0,clean.length)<=limit)clean else clean.substring(0,clean.offsetByCodePoints(0,limit))+"…"
}
