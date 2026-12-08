package com.scm.party

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

internal class ScmCityIntegrityLog(context:Context,private val uid:Long) {
    init { require(uid>0) }
    private val alias="scm_city_integrity_$uid"
    private val file=AtomicFile(File(context.noBackupFilesDir,"city_integrity_$uid.bin"))
    private val aad=alias.toByteArray(Charsets.UTF_8)
    private fun key():SecretKey {
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (ks.getKey(alias,null) as? SecretKey)?.let{return it}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    @Synchronized fun read():JSONArray {
        if(!file.baseFile.exists()) return JSONArray()
        val bytes=file.openRead().use{it.readBytes()}
        require(bytes.size in 29..262144)
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes.copyOfRange(0,12)))
        c.updateAAD(aad)
        return JSONArray(String(c.doFinal(bytes.copyOfRange(12,bytes.size)),Charsets.UTF_8))
    }
    private fun write(rows:JSONArray){
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE,key());c.updateAAD(aad)
        val bytes=c.doFinal(rows.toString().toByteArray(Charsets.UTF_8))
        require(c.iv.size==12)
        val out=file.startWrite()
        try{out.write(c.iv);out.write(bytes);file.finishWrite(out)}
        catch(e:Exception){file.failWrite(out);throw e}
    }
    @Synchronized fun append(finding:ScmCityAntiCheat.Finding){
        require(finding.code.matches(Regex("[a-z_]{1,64}")))
        val old=read()
        val rows=JSONArray()
        for(i in maxOf(0,old.length()-199) until old.length()) rows.put(old.getJSONObject(i))
        rows.put(JSONObject().put("id",UUID.randomUUID().toString()).put("code",finding.code)
            .put("severe",finding.severe).put("time",System.currentTimeMillis()))
        write(rows)
    }
    private val uploadLock=kotlinx.coroutines.sync.Mutex()
    suspend fun upload(token:String) {
        uploadLock.lock()
        try {
            val rows=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){read()}
            val batch=JSONArray()
            val sent=mutableSetOf<String>()
            for(i in 0 until minOf(50,rows.length())){
                val event=rows.getJSONObject(i)
                batch.put(event);sent.add(event.getString("id"))
            }
            if(sent.isEmpty())return
            val response=request("/api/city/integrity",token,true,JSONObject().put("events",batch))
            val ack=response.getJSONArray("ack")
            val confirmed=(0 until ack.length()).map{ack.getString(it)}.toSet().intersect(sent)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){acknowledge(confirmed)}
        } finally {uploadLock.unlock()}
    }
    @Synchronized fun acknowledge(ids:Set<String>){
        val old=read();val rows=JSONArray()
        for(i in 0 until old.length()) if(old.getJSONObject(i).optString("id") !in ids) rows.put(old.getJSONObject(i))
        write(rows)
    }
}

internal fun cityInstrumentationSignals():List<ScmCityAntiCheat.Finding>{
    val markers=listOf("frida","xposed","lsposed","substrate")
    val detected=runCatching {
        File("/proc/self/maps").useLines { lines -> lines.any { line -> markers.any { line.contains(it,ignoreCase=true) } } }
    }.getOrDefault(false)
    return if(detected) listOf(ScmCityAntiCheat.Finding("instrumentation_signal",false)) else emptyList()
}
