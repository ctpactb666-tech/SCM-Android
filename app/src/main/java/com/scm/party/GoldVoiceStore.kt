package com.scm.party

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal object GoldVoiceStore {
    private var startupCleaned=false
    private var generation=0L
    @Synchronized fun sessionGeneration():Long = generation
    @Synchronized fun cleanInterruptedFiles(ctx:Context){
        if(startupCleaned)return
        startupCleaned=true
        ctx.cacheDir.listFiles()?.filter{it.isFile&&it.extension=="m4a"&&(it.name.startsWith("scm_voice_")||it.name.startsWith("scm_play_"))}?.forEach{it.delete()}
        root(ctx).walkTopDown().filter{it.isFile&&it.extension=="tmp"&&it.name.startsWith("voice_")}.forEach{it.delete()}
    }
    private const val ALIAS = "scm_voice_store_v1"
    private fun root(ctx: Context) = File(ctx.noBackupFilesDir,"voice_v1")
    private fun hash(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun roomDir(ctx: Context, uid: Long, room: String) = File(File(root(ctx),uid.toString()),hash(room))
    private fun key(): SecretKey {
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (ks.getKey(ALIAS,null) as? SecretKey)?.let{return it}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{
            init(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun aad(uid:Long,room:String,id:Long)="$uid:$room:$id".toByteArray()
    @Synchronized fun read(ctx:Context,uid:Long,room:String,id:Long):ByteArray? {
        val f=File(roomDir(ctx,uid,room),"$id.bin")
        if(!f.isFile)return null
        return try{
            require(f.length() in 29L..(GoldVoiceApi.MAX_BYTES+28L))
            val bytes=f.readBytes()
            val c=Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes.copyOfRange(0,12)))
            c.updateAAD(aad(uid,room,id))
            c.doFinal(bytes,12,bytes.size-12)
        }catch(e:Exception){f.delete();null}
    }
    @Synchronized fun write(ctx:Context,uid:Long,room:String,id:Long,audio:ByteArray,expectedGeneration:Long){
        if(expectedGeneration!=generation)return
        require(uid>0&&id>0&&audio.size in 1..GoldVoiceApi.MAX_BYTES)
        val dir=roomDir(ctx,uid,room);dir.mkdirs()
        val c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());c.updateAAD(aad(uid,room,id))
        val tmp=File.createTempFile("voice_",".tmp",dir)
        try{tmp.writeBytes(c.iv+c.doFinal(audio));check(tmp.renameTo(File(dir,"$id.bin")))}finally{tmp.delete()}
    }
    @Synchronized fun hasFiles(ctx:Context,uid:Long):Boolean = File(root(ctx),uid.toString()).walkTopDown().any{it.isFile&&it.extension=="bin"}
    @Synchronized fun ids(ctx:Context,uid:Long,room:String):List<Long> = roomDir(ctx,uid,room).listFiles()?.mapNotNull{if(it.extension=="bin")it.nameWithoutExtension.toLongOrNull() else null} ?: emptyList()
    @Synchronized fun remove(ctx:Context,uid:Long,room:String,ids:Collection<Long>){ids.forEach{File(roomDir(ctx,uid,room),"$it.bin").delete()}}
    @Synchronized fun clearRoom(ctx:Context,uid:Long,room:String){roomDir(ctx,uid,room).deleteRecursively()}
    @Synchronized fun clearAll(ctx:Context){generation++;root(ctx).deleteRecursively()}
}
