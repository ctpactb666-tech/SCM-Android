package com.scm.party

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Encrypted local staging only. No network delivery or plaintext copies. */
internal class ScmDirectDraft(private val context:Context,uid:Long,private val room:UUID){
    private val vault=ScmPrivateVault(context,uid)
    private val index=UUID.nameUUIDFromBytes("scm-direct-draft-index-v1".toByteArray())
    private fun read()=vault.get(room,index)?.let{JSONArray(it.toString(Charsets.UTF_8))}?:JSONArray()
    private fun write(a:JSONArray)=vault.put(room,index,a.toString().toByteArray(Charsets.UTF_8))
    fun names():List<String> = synchronized(lock){val a=read();(0 until a.length()).map{a.getJSONObject(it).getString("name")}}
    fun add(uri:Uri)=synchronized(lock){
        val a=read()
        require(a.length()<50)
        val used=(0 until a.length()).sumOf{a.getJSONObject(it).getLong("size")}
        val name=context.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{if(it.moveToFirst())it.getString(0)else null}?.take(180)?:"Вложение"
        val chunks=JSONArray()
        val ids=mutableListOf<UUID>()
        var size=0L
        try{
            (context.contentResolver.openInputStream(uri)?:error("File unavailable")).use{input->
                val buffer=ByteArray(256*1024)
                while(true){
                    val n=input.read(buffer);if(n<0)break;if(n==0)continue
                    size+=n
                    require(size<=20L*1024*1024&&used+size<=100L*1024*1024)
                    val id=UUID.randomUUID()
                    vault.put(room,id,buffer.copyOf(n));ids.add(id);chunks.put(id.toString())
                }
            }
            require(size>0)
            a.put(JSONObject().put("name",name).put("size",size).put("mime",context.contentResolver.getType(uri)?:"application/octet-stream").put("chunks",chunks))
            write(a)
        }catch(e:Exception){ids.forEach{vault.remove(room,it)};throw e}
    }
    fun clear()=synchronized(lock){
        val a=read()
        for(i in 0 until a.length()){
            val chunks=a.getJSONObject(i).getJSONArray("chunks")
            for(j in 0 until chunks.length())vault.remove(room,UUID.fromString(chunks.getString(j)))
        }
        vault.remove(room,index)
    }
    companion object{private val lock=Any()}
}
