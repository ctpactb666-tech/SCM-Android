package com.scm.party

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Local staging; each attachment has an independent encrypted manifest and deterministic chunk IDs. */
internal class ScmDirectDraft(private val context:Context,uid:Long,private val room:UUID){
    private val vault=ScmPrivateVault(context,uid)
    private val draftRoom=UUID.nameUUIDFromBytes("scm-direct-v2:$room".toByteArray())
    private val legacyIndex=UUID.nameUUIDFromBytes("scm-direct-draft-index-v1".toByteArray())
    private fun chunk(id:UUID,n:Long)=UUID.nameUUIDFromBytes("scm-direct-chunk:$id:$n".toByteArray())
    private fun legacy()=vault.get(room,legacyIndex)?.let{JSONArray(it.toString(Charsets.UTF_8))}?:JSONArray()
    private fun manifests()=vault.records(draftRoom).mapNotNull{id->
        if(id.version()!=4)null else vault.get(draftRoom,id)?.let{ id to JSONObject(it.toString(Charsets.UTF_8)) }
    }
    data class Entry(val id:UUID?,val name:String,val size:Long,val mime:String="")
    fun entries():List<Entry>{
        val a=legacy()
        return (0 until a.length()).map{val m=a.getJSONObject(it);Entry(null,m.getString("name"),m.getLong("size"))}+manifests().filter{it.second.optBoolean("complete")&&!it.second.optBoolean("chat")}.map{(id,m)->Entry(id,m.getString("name"),m.getLong("size"),m.optString("mime"))}
    }
    private fun manifest(id:UUID)=JSONObject(checkNotNull(vault.get(draftRoom,id)).decodeToString())
    private fun persist(id:UUID,m:JSONObject)=vault.put(draftRoom,id,m.toString().toByteArray())
    fun contains(id:UUID)=vault.get(draftRoom,id)!=null
    fun publish(id:UUID){
        val m=manifest(id)
        require(m.getBoolean("complete"))
        persist(id,m.put("chat",true))
    }
    fun eraseHistory(){manifests().filter{it.second.optBoolean("chat")}.forEach{(id,m)->remove(id,m)}}
    fun startTransfer(entry:Entry):Long{
        val id=checkNotNull(entry.id)
        require(id.version()==4&&entry.size in 1..SCM_FILE_LIMIT&&entry.name.length in 1..180&&entry.mime.length<=160)
        if(vault.get(draftRoom,id)==null){
            persist(id,JSONObject().put("name",entry.name).put("mime",entry.mime).put("size",entry.size)
                .put("chunks",0L).put("blockBytes",262144).put("complete",false).put("chat",true).put("incoming",true))
        }
        val m=manifest(id)
        check(m.optBoolean("incoming")&&m.getLong("size")==entry.size)
        return minOf(entry.size,m.getLong("chunks")*262144L)
    }
    fun acceptBlock(id:UUID,offset:Long,data:ByteArray):Boolean{
        val m=manifest(id)
        val count=m.getLong("chunks")
        val remaining=m.getLong("size")-offset
        check(m.optBoolean("incoming")&&!m.optBoolean("complete")&&count*262144L==offset)
        require(remaining>0&&data.size.toLong()==minOf(262144L,remaining))
        check(context.noBackupFilesDir.usableSpace>data.size+131072L)
        vault.put(draftRoom,chunk(id,count),data)
        val complete=data.size.toLong()==remaining
        persist(id,m.put("chunks",count+1).put("complete",complete))
        return complete
    }
    fun openMedia(entry:Entry):android.media.MediaDataSource{
        val id=checkNotNull(entry.id)
        require(id.version()==4)
        val meta=JSONObject(checkNotNull(vault.get(draftRoom,id)).toString(Charsets.UTF_8))
        check(meta.getBoolean("complete")&&meta.getLong("size")==entry.size)
        val count=meta.getLong("chunks")
        val fixedBlocks=meta.optInt("blockBytes")==256*1024
        return object:android.media.MediaDataSource(){
            private val offsets=mutableListOf(0L)
            private var cached=-1L
            private var data=ByteArray(0)
            private var closed=false
            private fun block(index:Long){
                if(index==cached)return
                check(index in 0L until count)
                data=checkNotNull(vault.get(draftRoom,chunk(id,index)))
                check(data.isNotEmpty())
                cached=index
            }
            override fun getSize()=entry.size
            @Synchronized override fun readAt(position:Long,buffer:ByteArray,offset:Int,size:Int):Int{
                if(size==0)return 0
                if(closed||position<0||position>=entry.size)return -1
                try{
                    if(fixedBlocks){
                        block(position/(256*1024))
                        val start=(position%(256*1024)).toInt()
                        val sizeToRead=minOf(size,data.size-start)
                        check(sizeToRead>0)
                        data.copyInto(buffer,offset,start,start+sizeToRead)
                        return sizeToRead
                    }
                    while(offsets.last()<=position){
                        block(offsets.lastIndex.toLong())
                        offsets.add(offsets.last()+data.size)
                    }
                    val found=offsets.binarySearch(position)
                    val index=if(found>=0)found else -found-2
                    block(index.toLong())
                    val start=(position-offsets[index]).toInt()
                    val length=minOf(size,data.size-start)
                    data.copyInto(buffer,offset,start,start+length)
                    return length
                }catch(e:Exception){throw java.io.IOException(e)}
            }
            @Synchronized override fun close(){closed=true;data=ByteArray(0)}
        }
    }
    fun delete(id:UUID){require(id.version()==4);val m=vault.get(draftRoom,id)?.let{JSONObject(it.toString(Charsets.UTF_8))}?:return;remove(id,m)}
    fun names():List<String>{
        val a=legacy()
        return (0 until a.length()).map{a.getJSONObject(it).getString("name")}+manifests().filter{it.second.optBoolean("complete")}.map{it.second.getString("name")}
    }
    suspend fun add(uri:Uri,onProgress:(Long)->Unit={}){
        val id=UUID.randomUUID()
        val name=context.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{if(it.moveToFirst())it.getString(0)else null}?.take(180)?:"Вложение"
        val mime=context.contentResolver.getType(uri)?.takeUnless{it=="application/octet-stream"}
            ?:android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension((if(name=="Вложение")uri.lastPathSegment.orEmpty()else name).substringAfterLast('.',"").lowercase())
            ?:"application/octet-stream"
        val original=runCatching{context.contentResolver.openAssetFileDescriptor(uri,"r")?.use{it.length}?:-1L}.getOrDefault(-1L)
        val compressed=if(mime.startsWith("video/"))compactVideo(context,uri,original,onProgress)else null
        if(compressed==null && original>SCM_FILE_LIMIT)throw ScmFileTooLarge()
        val meta=JSONObject().put("name",if(compressed==null)name else name.substringBeforeLast('.').take(176)+".mp4")
            .put("mime",if(compressed==null)mime else "video/mp4").put("complete",false).put("chunks",0L)
        fun save(){vault.put(draftRoom,id,meta.toString().toByteArray(Charsets.UTF_8))}
        var count=0L
        var size=0L
        val digest=MessageDigest.getInstance("SHA-256")
        try{
            save()
            (compressed?.inputStream()?:context.contentResolver.openInputStream(uri)?:error("File unavailable")).use{input->
                val buffer=ByteArray(256*1024)
                while(true){
                    currentCoroutineContext().ensureActive()
                    var n=0
                    while(n<buffer.size){
                        currentCoroutineContext().ensureActive()
                        val read=input.read(buffer,n,buffer.size-n)
                        if(read<0)break
                        check(read>0)
                        n+=read
                    }
                    if(n==0)break
                    if(size+n>SCM_FILE_LIMIT)throw ScmFileTooLarge()
                    check(context.noBackupFilesDir.usableSpace>n.toLong()+65536L){"Insufficient storage"}
                    meta.put("chunks",count+1);save()
                    vault.put(draftRoom,chunk(id,count),buffer.copyOf(n))
                    digest.update(buffer,0,n)
                    count++;size+=n
                    if(count%16L==0L)onProgress(size)
                }
            }
            onProgress(size)
            meta.put("blockBytes",256*1024).put("size",size).put("sha256",digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}).put("complete",true);save()
        }catch(e:Exception){remove(id,meta);throw e}finally{compressed?.delete()}
    }
    private fun remove(id:UUID,meta:JSONObject){
        var n=0L
        while(n<meta.getLong("chunks")){vault.remove(draftRoom,chunk(id,n));n++}
        vault.remove(draftRoom,id)
    }
    fun addVoice(recording:GoldVoiceRecorder.Recording){
        val id=UUID.randomUUID()
        val bytes=recording.audio
        require(bytes.isNotEmpty())
        val meta=JSONObject().put("name","Голосовое сообщение.m4a").put("mime","audio/mp4").put("complete",false).put("chunks",0L).put("durationMs",recording.durationMs)
        vault.put(draftRoom,id,meta.toString().toByteArray(Charsets.UTF_8))
        try{
            var offset=0
            var count=0L
            while(offset<bytes.size){
                val end=minOf(bytes.size,offset+256*1024)
                meta.put("chunks",count+1)
                vault.put(draftRoom,id,meta.toString().toByteArray(Charsets.UTF_8))
                vault.put(draftRoom,chunk(id,count),bytes.copyOfRange(offset,end))
                offset=end;count++
            }
            meta.put("size",bytes.size.toLong()).put("sha256",MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it.toInt() and 255)}).put("complete",true)
            vault.put(draftRoom,id,meta.toString().toByteArray(Charsets.UTF_8))
        }catch(e:Exception){remove(id,meta);throw e}
    }
    fun clear(){
        manifests().filterNot{it.second.optBoolean("chat")}.forEach{(id,meta)->remove(id,meta)}
        val a=legacy()
        for(i in 0 until a.length()){
            val chunks=a.getJSONObject(i).getJSONArray("chunks")
            for(j in 0 until chunks.length())vault.remove(room,UUID.fromString(chunks.getString(j)))
        }
        vault.remove(room,legacyIndex)
    }
}
