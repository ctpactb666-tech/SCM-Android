package com.scm.party

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Private encrypted cache: only one active announcement per slot, never MediaStore. */
internal class GoldArtworkCache(ctx:Context){
    private val dir=File(ctx.noBackupFilesDir,"scm_announcement_media").apply{mkdirs();File(this,".nomedia").createNewFile()}
    private fun key():SecretKey=synchronized(lock){
        val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (store.getKey(ALIAS,null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{
            init(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun file(slot:Int):File{require(slot in 0..2);return File(dir,"slot_$slot.enc")}
    private fun aad(slot:Int,revision:String,mime:String)=("$slot|$revision|$mime").toByteArray(Charsets.UTF_8)
    fun read(slot:Int,revision:String,mime:String):ByteArray?=synchronized(lock){
        val f=file(slot)
        if(!f.isFile||f.length() !in 29L..(20L*1024*1024+64))return@synchronized null
        runCatching{
            val data=f.readBytes()
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,data.copyOfRange(0,12)))
            cipher.updateAAD(aad(slot,revision,mime))
            cipher.doFinal(data,12,data.size-12)
        }.getOrNull()
    }
    fun write(slot:Int,revision:String,mime:String,raw:ByteArray)=synchronized(lock){
        require(raw.isNotEmpty()&&raw.size<=20*1024*1024)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key())
        require(cipher.iv.size==12)
        cipher.updateAAD(aad(slot,revision,mime))
        val data=cipher.iv+cipher.doFinal(raw)
        val f=AtomicFile(file(slot))
        val stream=f.startWrite()
        try{stream.write(data);f.finishWrite(stream)}catch(e:Exception){f.failWrite(stream);throw e}
    }
    fun clear(slot:Int)=synchronized(lock){AtomicFile(file(slot)).delete()}
    fun clearAll(){for(slot in 0..2)clear(slot)}
    companion object{
        private const val ALIAS="scm_announcement_aes_v1"
        private val lock=Any()
    }
}
