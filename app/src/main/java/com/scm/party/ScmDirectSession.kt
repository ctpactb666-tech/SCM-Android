package com.scm.party

import android.content.Context
import org.json.JSONObject
import org.json.JSONArray
import java.util.UUID
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal val scmReceiptUpdates=kotlinx.coroutines.flow.MutableStateFlow(0L)
internal fun scmReceiptSlot(nonce:String)=UUID.nameUUIDFromBytes("direct-v1:state:$nonce".toByteArray())
internal data class DirectPeer(val id:String,val bundle:String)
internal class ScmDirectSession(context:Context,private val uid:Long,private val dialog:ScmPrivateDialog,private val token:String,private val transport:(suspend (String,JSONObject)->JSONObject)?=null){
    private val app=context.applicationContext
    private val media=ScmDirectDraft(context,uid,dialog.room)
    private val requests=java.util.concurrent.ConcurrentHashMap<UUID,Long>()
    private val acknowledgements=java.util.concurrent.ConcurrentHashMap<String,CompletableDeferred<Unit>>()
    @Volatile private var channel:ScmWire?=null
    val viaRelay get()=channel is ScmLivePipe
    private val vault=ScmPrivateVault(context,uid)
    private val history=ScmPrivateHistory(context,uid)
    private val room=dialog.room
    private val peer=dialog.peer
    private val mutex=Mutex()
    // Composing a new message must not wait for a remote ACK or a slow HTTP request.
    private val waitingLock=Mutex()
    private val crypto by lazy{ScmDirectCrypto.load(vault)}
    @Volatile private var self=""
    @Volatile private var lastRound=""
    @Volatile private var lastKnock=""
    @Volatile var lastPresence=0L
    @Volatile var peerActivity="offline"
    @Volatile var peerKeepAlive=false
    suspend fun presence(state:String,keepAlive:Boolean=false){
        val show=app.getSharedPreferences("scm_privacy_draft_$uid",Context.MODE_PRIVATE).getString("rule_2","all")=="all"
        channel?.send(JSONObject().put("action","presence").put("state",if(show)state else "offline").put("keep_alive",show&&keepAlive))
    }
    private val receiptLock=Any()
    val receiptVersion=kotlinx.coroutines.flow.MutableStateFlow(0L)
    private fun advanceReceipt(id:String,value:String)=synchronized(receiptLock){
        val key=scmReceiptSlot(id)
        val old=vault.get(room,key)?.decodeToString().orEmpty()
        val stages=listOf("pending","sent","delivered","read")
        if(stages.indexOf(value)>stages.indexOf(old)){
            vault.put(room,key,value.toByteArray())
            receiptVersion.value++
            scmReceiptUpdates.value++
        }
    }
    fun savedReceipts(messages:List<ScmPrivateMessage>):Map<String,String> =
        messages.asSequence().filter{it.sender==uid}.map{idOf(it.id)}.associateWith{id->
            vault.get(room,scmReceiptSlot(id))?.decodeToString().orEmpty()
        }
    fun hasWaiting()=json("waiting").length()>0
    suspend fun queue(message:ScmPrivateMessage)=waitingLock.withLock{
        require(message.sender==uid&&message.room==room)
        val waiting=json("waiting")
        waiting.put(message.id.toString(),System.currentTimeMillis())
        write("waiting",waiting)
        advanceReceipt(idOf(message.id),"pending")
    }
    suspend fun bindWaiting(remote:DirectPeer)=mutex.withLock{
        val keys=waitingLock.withLock{json("waiting").keys().asSequence().toList()}
        for(key in keys){
            val id=UUID.fromString(key)
            val item=history.load(room,id)
            if(item!=null){
                if(!json("out").has(key))pack(item,remote)
            }
            waitingLock.withLock{
                val waiting=json("waiting")
                waiting.remove(key)
                write("waiting",waiting)
            }
        }
    }
    suspend fun resolve(source:String?=null):DirectPeer?{
        prepare()
        val known=pin()
        val available=keys()
        if(known!=null)return known.takeIf{it in available}
        val first=if(source==null)available.firstOrNull() else available.firstOrNull{it.id==source}
        if(first==null)return null
        return mutex.withLock{
            pin()?:first.also{write("verified",JSONObject().put("kid",it.id).put("key",it.bundle))}
        }
    }
    fun pending(remote:DirectPeer):Boolean{
        fun contains(key:String):Boolean{
            val rows=json(key)
            return rows.keys().asSequence().any{
                val item=rows.getJSONObject(it)
                item.optString("source")==self&&item.optString("target")==remote.id
            }
        }
        return contains("out")||contains("changes")
    }
    suspend fun prepare(){
        if(self.isEmpty()||registration!=null)register()
    }
    suspend fun requested(remote:DirectPeer):Boolean{
        val value=signal(remote,null)?:return false
        val round=value.optString("round")
        if(round.isBlank())return false
        return if(uid<peer)value.optString("type")=="knock"&&round!=lastKnock
            else value.optString("type")=="offer"&&round!=lastRound
    }
    private fun slot(key:String)=UUID.nameUUIDFromBytes("direct-v1:$key".toByteArray())
    private fun messageId(hex:String)=UUID.fromString(hex.replace(Regex("(.{8})(.{4})(.{4})(.{4})(.{12})"),"$1-$2-$3-$4-$5"))
    private fun idOf(id:UUID)=id.toString().replace("-","")
    private fun nonce(id:UUID,i:Int,count:Int)=if(i==count-1)idOf(id) else idOf(slot("$id:$i"))
    private fun binding(source:String,target:String,from:Long,to:Long,n:String)=
        "SCM-DIRECT-1|$from|$to|$source|$target|$n".toByteArray()
    private fun json(key:String)=vault.get(room,slot(key))?.let{JSONObject(it.decodeToString())}?:JSONObject()
    private fun write(key:String,data:JSONObject)=vault.put(room,slot(key),data.toString().toByteArray())
    private suspend fun call(action:String,body:JSONObject)=transport?.invoke(action,body)?:goldHttp("/chat/direct_$action",token,body,max=1024*1024).json()
    private fun request()=JSONObject().put("peer",peer)
    fun pin():DirectPeer?{
        val value=json("verified")
        if(!value.has("kid"))return null
        return DirectPeer(value.getString("kid"),value.getString("key"))
    }
    suspend fun trust(remote:DirectPeer?)=mutex.withLock{
        if(remote==null)vault.remove(room,slot("verified"))
        else write("verified",JSONObject().put("kid",remote.id).put("key",remote.bundle))
    }
    suspend fun isBlocked():Boolean{
        val rows=call("blocks",JSONObject()).getJSONArray("peers")
        return (0 until rows.length()).any{rows.getLong(it)==peer}
    }
    suspend fun clear()=mutex.withLock{waitingLock.withLock{check(history.clearRoom(room))}}
    suspend fun block(value:Boolean){
        call("block",request().put("blocked",value))
        if(value)trust(null)
    }
    internal var registration:ScmDirectRegistration?=null
    suspend fun register():String{
        val request:suspend ()->String={call("register",JSONObject().put("public_key",crypto.bundle)).getString("kid")}
        self=registration?.key(request)?:request()
        return directCode(crypto.bundle)
    }
    suspend fun keys():List<DirectPeer>{
        val rows=call("keys",request()).getJSONArray("keys")
        return List(rows.length()){i->
            val row=rows.getJSONObject(i)
            DirectPeer(row.getString("kid"),row.getString("public_key"))
        }
    }

    // Only explicit sends after verification enter this queue. Old history is never scanned for delivery.
    suspend fun enqueue(message:ScmPrivateMessage,remote:DirectPeer)=mutex.withLock{pack(message,remote)}
    private fun pack(message:ScmPrivateMessage,remote:DirectPeer){
        require(message.sender==uid&&message.room==room&&pin()==remote)
        val audio=message.voice?.let{checkNotNull(history.loadVoice(room,it))}
        val count=if(audio==null)1 else (audio.size+59999)/60000
        val id=message.id
        val out=json("out")

        repeat(count){i->
            val n=nonce(id,i,count)
            val body=JSONObject().put("id",id.toString()).put("part",i).put("count",count)
                .put("reply",message.replyTo?.toString()).put("forwarded",message.forwarded)
            message.attachment?.let{file->
                body.put("media",JSONObject().put("name",file.name).put("mime",file.mime).put("size",file.size))
            }
            if(audio==null)body.put("text",message.text)
            else body.put("voice",audio.copyOfRange(i*60000,minOf(audio.size,(i+1)*60000)).direct64())
            val packet=crypto.seal(remote.bundle,binding(self,remote.id,uid,peer,n),body.toString().toByteArray())
            require(packet.size<=96*1024)
            vault.put(room,slot("tx:$n"),packet)
        }
        write("owner:$id",JSONObject().put("target",remote.id))
        out.put(id.toString(),JSONObject().put("count",count).put("target",remote.id).put("source",self)
            .put("created",System.currentTimeMillis()).put("next",0))
        write("out",out)
    }
    // Commands travel over the same authenticated WebRTC channel as media.
    // Keep only the latest operation per field until the peer acknowledges it.
    private val changesLock=Any()
    private val reactions=ScmReactions.all + ""
    private fun stage(remote:DirectPeer,id:UUID,op:String,value:String=""){
        check(self.isNotBlank()&&pin()==remote)
        synchronized(changesLock){
            val changes=json("changes")
            val rev=json("serial").optLong("last")+1
            write("serial",JSONObject().put("last",rev))
            if(op=="delete"){
                changes.remove("edit:$id")
                changes.remove("react:$id")
            }
            changes.put("$op:$id",JSONObject().put("action","change").put("id",id.toString()).put("op",op)
                .put("value",value).put("serial",rev).put("target",remote.id).put("source",self))
            write("changes",changes)
        }
    }
    fun changeStatus(remote:DirectPeer):String{
        val pending=synchronized(changesLock){
            val changes=json("changes")
            changes.keys().asSequence().any{changes.getJSONObject(it).optString("target")==remote.id}
        }
        return when{
            !pending->"В сети · прямое соединение"
            channel?.supportsChanges==true->"Передаём изменения…"
            else->"Для правок нужна версия 303 у обоих"
        }
    }
    private fun known(remote:DirectPeer,id:UUID)=json("owner:$id").optString("target")==remote.id
    suspend fun edit(remote:DirectPeer,id:UUID,value:String)=mutex.withLock{
        val item=checkNotNull(history.load(room,id))
        require(item.sender==uid&&item.voice==null&&item.attachment==null&&known(remote,id))
        require(value.isNotBlank()&&value.length<=16000&&System.currentTimeMillis()-item.createdMillis in 0L..300000L)
        stage(remote,id,"edit",value)
        history.update(room,id){it.copy(text=value,edited=true)}
    }
    suspend fun react(remote:DirectPeer,id:UUID,reaction:String?)=mutex.withLock{
        val item=checkNotNull(history.load(room,id))
        require(known(remote,id)&&reaction.orEmpty() in reactions)
        val desired=reaction?.takeIf{it.isNotEmpty()}
        if(item.reaction!=desired){
            stage(remote,id,"react",desired.orEmpty())
            history.update(room,id){it.copy(reaction=desired)}
        }
        Unit
    }
    suspend fun remove(ids:Set<UUID>,alsoFor:DirectPeer?=null)=mutex.withLock{
        if(alsoFor!=null){
            require(ids.all{history.load(room,it)?.sender==uid&&known(alsoFor,it)})
            ids.forEach{stage(alsoFor,it,"delete")}
        }
        ids.forEach{requests.remove(it)}
        history.deleteSelected(room,ids)
    }
    private suspend fun sendChanges(remote:DirectPeer){
        val pipe=channel?:return
        if(!pipe.supportsChanges)return
        val rows=synchronized(changesLock){
            val changes=json("changes")
            changes.keys().asSequence().map{changes.getJSONObject(it)}
                .filter{it.optString("source")==self&&it.optString("target")==remote.id}.take(24).toList()
        }
        for(row in rows)pipe.send(row)
    }
    private fun receivedAck(remote:DirectPeer,row:JSONObject)=synchronized(changesLock){
        val changes=json("changes")
        val key=row.getString("op")+":"+row.getString("id")
        val old=changes.optJSONObject(key)
        if(old!=null&&old.optString("target")==remote.id&&old.optString("source")==self&&old.getLong("serial")==row.getLong("serial")){
            changes.remove(key)
            write("changes",changes)
        }
    }
    private fun applyChange(remote:DirectPeer,row:JSONObject):Boolean{
        require(row.getString("source")==remote.id&&row.getString("target")==self)
        val id=UUID.fromString(row.getString("id"))
        val op=row.getString("op")
        val revision=row.getLong("serial")
        val value=row.getString("value")
        if(!known(remote,id))return false
        val item=history.load(room,id)?:return false
        val key="applied:"+remote.id+":"+op+":"+id
        if(revision<=json(key).optLong("serial"))return false
        val changed=when(op){
            "edit"->{
                if(item.sender!=peer||item.voice!=null||item.attachment!=null||value.isBlank()||value.length>16000)return false
                history.update(room,id){it.copy(text=value,edited=true)}
            }
            "react"->{
                if(value !in reactions)return false
                history.update(room,id){it.copy(peerReaction=value.ifEmpty{null})}
            }
            "delete"->{
                if(item.sender!=peer)return false
                requests.remove(id)
                history.deleteSelected(room,setOf(id))
                true
            }
            else->return false
        }
        write(key,JSONObject().put("serial",revision))
        return changed
    }
    private suspend fun flush(remote:DirectPeer){
        val out=json("out")
        for(key in out.keys().asSequence().toList()){
            val info=out.getJSONObject(key)
            val id=UUID.fromString(key)
            val count=info.getInt("count")
            if(history.load(room,id)==null){
                repeat(count){vault.remove(room,slot("tx:"+nonce(id,it,count)))}
                out.remove(key);write("out",out);continue
            }
            // Never discard or redirect ciphertext bound to a different device key.
            if(info.getString("target")!=remote.id||info.getString("source")!=self)continue
            for(i in info.getInt("next") until count){
                val n=nonce(id,i,count)
                val bytes=checkNotNull(vault.get(room,slot("tx:$n")))
                val packet=request().put("target",remote.id).put("nonce",n).put("payload",bytes.direct64())
                if(channel==null){
                    val response=call("put",packet)
                    check(response.getString("state") in setOf("pending","delivered","read"))
                    if(i==count-1)advanceReceipt(n,"sent")
                }else{
                    val pipe=checkNotNull(channel)
                    val wait=CompletableDeferred<Unit>()
                    acknowledgements[n]=wait
                    try{
                        pipe.send(packet.put("action","packet").put("source",self).put("sender",uid))
                        if(i==count-1)advanceReceipt(n,"sent")
                        withTimeout(15000){wait.await()}
                    }finally{acknowledgements.remove(n)}
                }
                info.put("next",i+1);write("out",out)
                vault.remove(room,slot("tx:$n"))
            }
            out.remove(key);write("out",out)
        }
    }
    private suspend fun ack(remote:DirectPeer,n:String,state:String){
        call("ack",request().put("source",remote.id).put("nonce",n).put("state",state))
    }
    @Synchronized private fun receive(remote:DirectPeer,row:JSONObject):Boolean{
        require(row.getLong("sender")==peer&&row.getString("source")==remote.id)
        val n=row.getString("nonce")
        val bytes=crypto.unseal(remote.bundle,binding(remote.id,self,peer,uid,n),row.getString("payload").directBytes())
        val body=JSONObject(bytes.decodeToString())
        val id=UUID.fromString(body.getString("id"))
        val part=body.getInt("part")
        val count=body.getInt("count")
        require(id.version()==4&&count in 1..35&&part in 0 until count&&nonce(id,part,count)==n)
        val reply=if(body.isNull("reply"))null else UUID.fromString(body.getString("reply"))
        val marker=slot("seen:$id")
        if(vault.get(room,marker)!=null)return false
        val previous=history.load(room,id)
        if(previous!=null){require(previous.sender==peer);return false}
        val voice=body.has("voice")
        val value=if(voice)null else body.getString("text").also{require(count==1&&it.isNotBlank()&&it.length<=16000)}
        if(voice){
            val data=body.getString("voice").directBytes()
            require(data.size in 1..60000)
            vault.put(room,slot("rx:$id:$part"),data)
            if(part<count-1)return false
            val out=ByteArrayOutputStream()
            repeat(count){out.write(checkNotNull(vault.get(room,slot("rx:$id:$it"))))}
            history.saveVoice(room,id,out.toByteArray())
        }
        val attachment=body.optJSONObject("media")?.let{m->
            val entry=ScmDirectDraft.Entry(id,m.getString("name"),m.getLong("size"),m.getString("mime"))
            require(!voice&&entry.size in 1..SCM_FILE_LIMIT&&entry.name.length in 1..180&&entry.mime.length<=160)
            check(!media.contains(id))
            entry
        }
        write("owner:$id",JSONObject().put("target",remote.id))
        history.save(ScmPrivateMessage(id,room,peer,System.currentTimeMillis(),value,if(voice)id else null,replyTo=reply,attachment=attachment,downloaded=attachment==null,forwarded=body.optBoolean("forwarded")))
        vault.put(room,marker,byteArrayOf(1))
        if(attachment!=null)rememberTransfer(id,false)
        if(voice)repeat(count){vault.remove(room,slot("rx:$id:$it"))}
        return true
    }
    suspend fun sync(remote:DirectPeer,incoming:((UUID)->Unit)?=null):Boolean=mutex.withLock{
        check(pin()==remote)
        var changed=false
        // The server caps each pull at four packets. A voice note can span 35.
        var pages=0
        do{
            val rows=call("pull",request().put("source",remote.id)).getJSONArray("packets")
            for(i in 0 until rows.length()){
                val row=rows.getJSONObject(i)
                val saved=receive(remote,row)
                if(saved){
                    if(!changed)incoming?.invoke(messageId(row.getString("nonce")))
                    changed=true
                }
                vault.put(room,slot("mailbox:"+row.getString("nonce")),byteArrayOf(1))
                ack(remote,row.getString("nonce"),"delivered")
            }
        }while(rows.length()==4&&++pages<10)
        try{flush(remote)}catch(e:ApiError){
            // A disabled mailbox does not disable direct or live relay delivery.
            if(e.detail!="direct_mailbox_disabled"||channel!=null)throw e
        }
        sendChanges(remote)
        changed
    }
    suspend fun receipts(remote:DirectPeer,messages:List<ScmPrivateMessage>,visible:Set<String>):Map<String,String>{
        val incoming=messages.filter{it.sender==peer&&it.id.toString() in visible}
        for(m in incoming){
            val marker=slot("seen:"+m.id)
            if(vault.get(room,marker)?.firstOrNull()!=1.toByte())continue
            if(vault.get(room,slot("mailbox:"+idOf(m.id)))!=null){
                try{ack(remote,idOf(m.id),"read")}catch(e:ApiError){if(e.detail!="direct_missing")throw e}
            }
            else (channel?:continue).send(JSONObject().put("action","read").put("nonce",idOf(m.id)))
            vault.put(room,marker,byteArrayOf(2))
        }
        // Give visible outgoing messages priority when older history is open.
        val ids=messages.filter{it.sender==uid}.sortedByDescending{it.id.toString() in visible}
            .take(100).map{idOf(it.id)}
        if(ids.isEmpty())return emptyMap()
        val states=call("status",request().put("target",remote.id).put("nonces",JSONArray(ids))).getJSONObject("states")
        val result=mutableMapOf<String,String>()
        for(id in ids){
            val key=scmReceiptSlot(id)
            val state=states.optString(id)
            if(state.isNotBlank())advanceReceipt(id,state)
            result[id]=vault.get(room,key)?.decodeToString().orEmpty()
        }
        return result
    }
    private val deadlines=java.util.concurrent.ConcurrentHashMap<UUID,Long>()
    private val transferLock=Any()
    private val transferPrefs=ScmDirectPreferences(app)
    private fun autoAllowed(file:ScmDirectDraft.Entry):Boolean{
        val cm=app.getSystemService(android.net.ConnectivityManager::class.java)?:return false
        val caps=cm.getNetworkCapabilities(cm.activeNetwork)?:return false
        val free=caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val kind=when(file.mime.substringBefore('/')){
            "video"->ScmDirectPreferences.Kind.VIDEO
            "image"->ScmDirectPreferences.Kind.PHOTO
            "audio"->ScmDirectPreferences.Kind.AUDIO
            else->ScmDirectPreferences.Kind.FILE
        }
        return file.size in 1..(if(free)100L else 12L)*1024*1024 &&
            file.size<app.noBackupFilesDir.usableSpace-64L*1024*1024 && transferPrefs.autoDownload(kind,free)
    }
    private fun rememberTransfer(id:UUID,manual:Boolean)=synchronized(transferLock){
        val q=json("downloads")
        if(q.length()<128 || manual){
            q.put(id.toString(),JSONObject().put("time",System.currentTimeMillis()).put("manual",manual))
            write("downloads",q)
        }
    }
    private fun forgetTransfer(id:UUID)=synchronized(transferLock){
        val q=json("downloads")
        if(q.remove(id.toString())!=null)write("downloads",q)
    }
    fun waitingMedia():ScmPrivateMessage?{
        if(requests.isNotEmpty())return null
        val q=synchronized(transferLock){json("downloads")}
        for(key in q.keys()){
            val id=UUID.fromString(key)
            val row=q.getJSONObject(key)
            val message=history.load(room,id)
            val file=message?.attachment
            if(message==null||file==null||message.downloaded||System.currentTimeMillis()-row.getLong("time")>=23*3600000L){
                forgetTransfer(id);continue
            }
            if(json("owner:$id").optString("target")!=pin()?.id)continue
            if(row.optBoolean("manual")||autoAllowed(file))return message
        }
        return null
    }
    suspend fun download(item:ScmPrivateMessage,remote:DirectPeer,manual:Boolean=true){
        require(item.sender==peer&&item.room==room&&!item.downloaded&&pin()==remote)
        check(json("owner:"+item.id).getString("target")==remote.id)
        val file=checkNotNull(item.attachment)
        if(requests.putIfAbsent(item.id,-1L)!=null)return
        try{
            if(manual)rememberTransfer(item.id,true)
            if(channel==null&&manual){requests.remove(item.id);return}
            val offset=media.startTransfer(file)
            if(offset==file.size){
                history.update(room,item.id){it.copy(downloaded=true)}
                forgetTransfer(item.id);requests.remove(item.id);return
            }
            next(checkNotNull(channel),item.id,offset)
        }catch(e:Exception){requests.remove(item.id);throw e}
    }
    fun cancel(id:UUID){requests.remove(id);deadlines.remove(id);forgetTransfer(id)}
    private suspend fun next(pipe:ScmWire,id:UUID,offset:Long){
        deadlines[id]=android.os.SystemClock.elapsedRealtime()+45000L
        requests[id]=offset
        pipe.send(JSONObject().put("action","get").put("id",id.toString()).put("offset",offset))
    }
    private val signaling=Mutex()
    private var announcement:JSONObject?=null
    private var announcedPending=false
    private var lastWakeAt:Long?=null
    private suspend fun wakePending(remote:DirectPeer){
        if(transport!=null || (!pending(remote)&&waitingMedia()==null))return
        val now=android.os.SystemClock.elapsedRealtime()
        if(lastWakeAt?.let{now-it<30000L}==true)return
        try{
            call("wake",request().put("target",remote.id).put("nonce",idOf(UUID.randomUUID())))
            lastWakeAt=now
        }catch(e:Exception){
            currentCoroutineContext().ensureActive()
            // Older servers can still discover the existing RTC invitation.
            lastWakeAt=now
        }
    }
    suspend fun advertiseQueued(remote:DirectPeer){
        if(hasWaiting())bindWaiting(remote)
        signaling.withLock{
            if(channel==null)wakePending(remote)
            if(channel==null && !announcedPending && pending(remote)){
                announcement?.let{publishSignal(remote,it)}
            }
        }
    }
    private suspend fun publishSignal(remote:DirectPeer,body:JSONObject){
        val n=idOf(UUID.randomUUID())
        val bytes=crypto.seal(remote.bundle,binding(self,remote.id,uid,peer,"rtc:$n"),body.toString().toByteArray())
        val start=pending(remote)||waitingMedia()!=null
        call("signal",request().put("target",remote.id).put("payload",bytes.direct64()).put("nonce",n).put("start",start))
        announcement=body
        announcedPending=start
    }
    private suspend fun signal(remote:DirectPeer,body:JSONObject?):JSONObject?{
        val arg=request().put("target",remote.id)
        if(body!=null){
            signaling.withLock{publishSignal(remote,body)}
            return null
        }
        val value=call("signal_get",arg).optJSONObject("signal")?:return null
        val n=value.getString("nonce")
        val bytes=crypto.unseal(remote.bundle,binding(remote.id,self,peer,uid,"rtc:$n"),value.getString("payload").directBytes())
        return JSONObject(bytes.decodeToString())
    }
    suspend fun link(remote:DirectPeer,connected:(Boolean)->Unit,changed:()->Unit,progress:(UUID,Long)->Unit,incoming:(UUID)->Unit={})=coroutineScope{
        check(pin()==remote)
        signaling.withLock{announcement=null;announcedPending=false}
        if(uid>peer)signal(remote,JSONObject().put("type","knock").put("round",UUID.randomUUID().toString()))
        var pipe:ScmWire=ScmPeerPipe(app,uid<peer){local->
            val other=signal(remote,local)
            if(other?.optString("type")=="knock")lastKnock=other.optString("round")
            if(other?.optString("type")=="offer"&&other.optString("round")==lastRound)null else other
        }
        try{
            try{
                pipe.connect()
            }catch(e:Exception){
                currentCoroutineContext().ensureActive()
                if(transport!=null || e is ApiError)throw e
                if(pipe.acceptedRound.isNotEmpty())lastRound=pipe.acceptedRound
                val previous=pipe
                pipe=ScmLivePipe(token,peer,self,remote,crypto)
                previous.close()
                pipe.connect()
            }
            if(pipe.acceptedRound.isNotEmpty())lastRound=pipe.acceptedRound
            channel=pipe
            connected(true)
            val monitor=launch{
                while(true){
                    delay(15000)
                    val now=android.os.SystemClock.elapsedRealtime()
                    deadlines.forEach{(id,due)->
                        if(now>=due&&deadlines.remove(id,due)&&requests.remove(id)!=null){
                            progress(id,-1L)
                        }
                    }
                    check(lastPresence==0L || android.os.SystemClock.elapsedRealtime()-lastPresence<24000L)
                    check(pin()==remote&&remote in keys())
                }
            }
            try{
                while(isActive){
                    val row=pipe.read()?:break
                    check(pin()==remote)
                    when(val action=row.getString("action")){
                        "presence"->{
                            val state=row.optString("state")
                            if(state in listOf("online","offline","typing","recording")){
                                peerActivity=state
                                peerKeepAlive=row.optBoolean("keep_alive")
                                lastPresence=android.os.SystemClock.elapsedRealtime()
                            }
                        }
                        "change"->{
                            val fresh=applyChange(remote,row)
                            pipe.send(JSONObject().put("action","change_ack").put("serial",row.getLong("serial"))
                                .put("id",row.getString("id")).put("op",row.getString("op")))
                            if(fresh)changed()
                        }
                        "change_ack"->receivedAck(remote,row)
                        "packet"->{
                            val fresh=receive(remote,row)
                            pipe.send(JSONObject().put("action","delivered").put("nonce",row.getString("nonce")))
                            if(fresh){
                                val hex=row.getString("nonce")
                                incoming(messageId(hex))
                                changed()
                            }
                        }
                        "read","delivered"->{
                            val n=row.getString("nonce")
                            require(n.matches(Regex("[a-f0-9]{32}")))
                            advanceReceipt(n,action)
                            acknowledgements[n]?.complete(Unit)
                        }
                        "get"->{
                            val id=UUID.fromString(row.getString("id"))
                            val offset=row.getLong("offset")
                            val m=history.load(room,id)
                            val file=m?.attachment
                            if(m==null||file==null||m.sender!=uid||json("owner:$id").optString("target")!=remote.id||offset !in 0L until file.size||offset%262144L!=0L){
                                pipe.send(JSONObject().put("action","unavailable").put("id",id.toString()).put("offset",offset))
                                continue
                            }
                            val data=ByteArray(minOf(262144L,file.size-offset).toInt())
                            media.openMedia(file).use{source->
                                var at=0
                                while(at<data.size){
                                    val n=source.readAt(offset+at,data,at,data.size-at)
                                    check(n>0);at+=n
                                }
                            }
                            pipe.send(row.put("action","block").put("data",data.direct64()))
                            progress(id,offset+data.size)
                        }
                        "unavailable"->{
                            val id=UUID.fromString(row.getString("id"))
                            if(requests.remove(id,row.getLong("offset"))){
                                deadlines.remove(id);forgetTransfer(id);progress(id,-1L)
                            }
                        }
                        "block"->{
                            val id=UUID.fromString(row.getString("id"))
                            val offset=row.getLong("offset")
                            if(requests[id]!=offset)continue
                            val m=history.load(room,id)?:continue
                            if(m.sender!=peer||m.downloaded||m.attachment==null)continue
                            val bytes=row.getString("data").directBytes()
                            val done=media.acceptBlock(id,offset,bytes)
                            progress(id,offset+bytes.size)
                            if(done){
                                history.update(room,id){it.copy(downloaded=true)}
                                requests.remove(id);deadlines.remove(id);forgetTransfer(id)
                                changed()
                            }else if(requests[id]==offset)next(pipe,id,offset+bytes.size)
                        }
                    }
                }
            }finally{monitor.cancel()}
        }finally{
            if(pipe.acceptedRound.isNotEmpty())lastRound=pipe.acceptedRound
            lastPresence=0L;peerActivity="offline";peerKeepAlive=false
            channel=null
            connected(false)
            requests.clear();deadlines.clear()
            acknowledgements.values.forEach{it.completeExceptionally(java.io.IOException("Disconnected"))}
            withContext(NonCancellable){pipe.close()}
        }
    }
}
