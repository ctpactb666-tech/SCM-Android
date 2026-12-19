package com.scm.party

import android.content.Context
import org.json.JSONObject
import java.util.UUID

/** Local record format; transport and delivery acknowledgements are deliberately separate. */
internal data class ScmPrivateMessage(
    val id:UUID,
    val room:UUID,
    val sender:Long,
    val createdMillis:Long,
    val text:String?,
    val voice:UUID?,
    val replyTo:UUID?=null,
    val reaction:String?=null,
    val edited:Boolean=false,
    val attachment:ScmDirectDraft.Entry?=null,
    val downloaded:Boolean=true,
    val peerReaction:String?=null,
    val forwarded:Boolean=false
){
    init{
        require(sender>0&&createdMillis>0)
        require((text!=null) xor (voice!=null))
        require(text==null||text.isNotBlank()&&text.length<=16000)
    }
    fun encode():ByteArray=JSONObject().put("schema",1).put("id",id.toString())
        .put("media",attachment?.let{JSONObject().put("id",it.id.toString()).put("name",it.name).put("mime",it.mime).put("size",it.size)})
        .put("downloaded",downloaded).put("peerReaction",peerReaction).put("forwarded",forwarded)
        .put("room",room.toString()).put("sender",sender).put("created",createdMillis)
        .put("text",text?:JSONObject.NULL).put("voice",voice?.toString()?:JSONObject.NULL)
        .put("replyTo",replyTo?.toString()?:JSONObject.NULL).put("reaction",reaction?:JSONObject.NULL).put("edited",edited)
        .toString().toByteArray(Charsets.UTF_8)
    companion object{
        fun decode(bytes:ByteArray):ScmPrivateMessage{
            val obj=JSONObject(bytes.toString(Charsets.UTF_8))
            require(obj.getInt("schema")==1)
            return ScmPrivateMessage(UUID.fromString(obj.getString("id")),UUID.fromString(obj.getString("room")),
                obj.getLong("sender"),obj.getLong("created"),
                if(obj.isNull("text"))null else obj.getString("text"),
                if(obj.isNull("voice"))null else UUID.fromString(obj.getString("voice")),
                if(obj.isNull("replyTo"))null else UUID.fromString(obj.getString("replyTo")),
                if(obj.isNull("reaction"))null else obj.getString("reaction"),obj.optBoolean("edited",false),
                obj.optJSONObject("media")?.let{ScmDirectDraft.Entry(UUID.fromString(it.getString("id")),it.getString("name"),it.getLong("size"),it.getString("mime"))},
                obj.optBoolean("downloaded",true),obj.optString("peerReaction").takeIf{it.isNotBlank()},obj.optBoolean("forwarded"))
        }
    }
}

/** Authenticated local account storage. No network calls or plaintext files. */
internal class ScmPrivateHistory(private val context:Context,private val uid:Long){
    private val vault=ScmPrivateVault(context,uid)
    private fun slot(kind:String,id:UUID)=UUID.nameUUIDFromBytes("scm-private-v1:$kind:$id".toByteArray(Charsets.UTF_8))
    private data class Entry(val id:UUID,val time:Long)
    private fun indexSlot()=UUID.fromString("00000000-0000-0000-0000-000000000003")
    private fun index(room:UUID):List<Entry>{
        val bytes=vault.get(room,indexSlot())?:return emptyList()
        val rows=org.json.JSONArray(bytes.toString(Charsets.UTF_8))
        return List(rows.length()){i->val row=rows.getJSONObject(i);Entry(UUID.fromString(row.getString("id")),row.getLong("time"))}
    }
    private fun writeIndex(room:UUID,entries:List<Entry>){
        val rows=org.json.JSONArray()
        entries.forEach{rows.put(JSONObject().put("id",it.id.toString()).put("time",it.time))}
        vault.put(room,indexSlot(),rows.toString().toByteArray(Charsets.UTF_8))
    }
    fun save(message:ScmPrivateMessage)=synchronized(historyLock){
        val entries=index(message.room).filterNot{it.id==message.id}+Entry(message.id,message.createdMillis)
        vault.put(message.room,slot("message",message.id),message.encode())
        writeIndex(message.room,entries)
    }
    fun update(room:UUID,id:UUID,transform:(ScmPrivateMessage)->ScmPrivateMessage):Boolean=synchronized(historyLock){
        val old=load(room,id)?:return@synchronized false
        val next=transform(old)
        if(old==next)return@synchronized false
        require(next.id==id&&next.room==room&&next.sender==old.sender)
        vault.put(room,slot("message",id),next.encode())
        true
    }
    fun page(room:UUID,before:UUID?=null,limit:Int=50):List<ScmPrivateMessage> = synchronized(historyLock){
        require(limit in 1..100)
        val sorted=index(room).sortedWith(compareByDescending<Entry>{it.time}.thenByDescending{it.id.toString()})
        val offset=if(before==null)0 else sorted.indexOfFirst{it.id==before}.also{require(it>=0)}+1
        sorted.drop(offset).take(limit).map{entry->checkNotNull(load(room,entry.id)){"Private history record missing"}}
    }
    fun search(room:UUID,query:String,before:UUID?=null,limit:Int=50):List<ScmPrivateMessage> = synchronized(historyLock){
        require(query.isNotBlank()&&limit in 1..100)
        val sorted=index(room).sortedWith(compareByDescending<Entry>{it.time}.thenByDescending{it.id.toString()})
        val offset=if(before==null)0 else sorted.indexOfFirst{it.id==before}.also{require(it>=0)}+1
        sorted.asSequence().drop(offset).mapNotNull{load(room,it.id)}.filter{it.text?.contains(query,ignoreCase=true)==true}.take(limit).toList()
    }
    fun load(room:UUID,id:UUID):ScmPrivateMessage?=vault.get(room,slot("message",id))?.let{
        ScmPrivateMessage.decode(it).also{message->require(message.room==room&&message.id==id)}
    }
    fun saveRecording(room:UUID,sender:Long,recording:GoldVoiceRecorder.Recording,replyTo:UUID?=null):ScmPrivateMessage=synchronized(historyLock){
        val id=UUID.randomUUID()
        val message=ScmPrivateMessage(id,room,sender,System.currentTimeMillis(),null,id,replyTo=replyTo)
        saveVoice(room,id,recording.audio)
        try{save(message)}catch(e:Exception){removeVoice(room,id);throw e}
        message
    }
    fun saveVoice(room:UUID,id:UUID,audio:ByteArray){require(audio.size in 1..GoldVoiceRecorder.DIRECT_BYTES);vault.put(room,slot("voice",id),audio)}
    fun loadVoice(room:UUID,id:UUID):ByteArray?=vault.get(room,slot("voice",id))
    fun deleteSelected(room:UUID,ids:Set<UUID>)=synchronized(historyLock){
        val entries=index(room)
        val rows=entries.filter{it.id in ids}.map{checkNotNull(load(room,it.id))}
        writeIndex(room,entries.filterNot{it.id in ids})
        rows.forEach{row->
            row.voice?.let{removeVoice(room,it)}
            row.attachment?.id?.let{ScmDirectDraft(context,uid,room).delete(it)}
            vault.remove(room,slot("message",row.id))
        }
    }

    fun forwardLocal(from:UUID,to:UUID,sender:Long,ids:Set<UUID>)=synchronized(historyLock){
        require(from!=to&&ids.isNotEmpty())
        val rows=ids.map{checkNotNull(load(from,it))}.sortedBy{it.createdMillis}
        require(rows.all{it.downloaded})
        val source=ScmDirectDraft(context,uid,from)
        val destination=ScmDirectDraft(context,uid,to)
        val copies=mutableListOf<ScmPrivateMessage>()
        val existing=index(to)
        val start=maxOf(System.currentTimeMillis(),(existing.maxOfOrNull{it.time}?:0L)+1)
        val added=mutableListOf<Entry>()
        try{
            rows.forEachIndexed{i,row->
                val id=UUID.randomUUID()
                added.add(Entry(id,start+i))
                row.voice?.let{saveVoice(to,id,checkNotNull(loadVoice(from,it)))}
                val media=row.attachment?.let{file->
                    val clone=file.copy(id=id)
                    destination.startTransfer(clone)
                    source.openMedia(file).use{input->
                        var offset=0L
                        while(offset<file.size){
                            val bytes=ByteArray(minOf(262144L,file.size-offset).toInt())
                            var pos=0
                            while(pos<bytes.size){
                                val read=input.readAt(offset+pos,bytes,pos,bytes.size-pos)
                                check(read>0)
                                pos+=read
                            }
                            destination.acceptBlock(id,offset,bytes)
                            offset+=bytes.size
                        }
                    }
                    clone
                }
                val copy=ScmPrivateMessage(id,to,sender,start+i,row.text,row.voice?.let{id},attachment=media,forwarded=true)
                copies.add(copy)
                vault.put(to,slot("message",id),copy.encode())
            }
            writeIndex(to,existing+added)
            copies.toList()
        }catch(e:Exception){
            added.forEach{entry->runCatching{destination.delete(entry.id);removeVoice(to,entry.id);vault.remove(to,slot("message",entry.id))}}
            throw e
        }
    }
    fun removeMessage(room:UUID,id:UUID)=synchronized(historyLock){writeIndex(room,index(room).filterNot{it.id==id});vault.remove(room,slot("message",id))}
    fun removeVoice(room:UUID,id:UUID){vault.remove(room,slot("voice",id))}
    fun clearRoom(room:UUID):Boolean=synchronized(historyLock){ScmDirectDraft(context,uid,room).eraseHistory();vault.clearRoom(room)}
    companion object{private val historyLock=Any()}
}
