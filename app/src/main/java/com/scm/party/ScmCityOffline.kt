package com.scm.party

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

internal class ScmCityOffline(private val context: Context) {
    private val alias="scm_city_offline_v1"
    private val file=AtomicFile(File(context.noBackupFilesDir,"city_offline.bin"))
    private fun boot()=Settings.Global.getInt(context.contentResolver,Settings.Global.BOOT_COUNT,-1)
    private fun aad(token:String)=MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8))
    private fun key():SecretKey {
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (ks.getKey(alias,null) as? SecretKey)?.let{return it}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    @Synchronized fun clear(){file.delete()}
    @Synchronized fun write(token:String,uid:Long,catalog:JSONObject) {
        require(uid>0 && boot()>=0)
        val plain=JSONObject().put("uid",uid).put("boot",boot()).put("issued",SystemClock.elapsedRealtime())
            .put("catalog",catalog).toString().toByteArray(Charsets.UTF_8)
        require(plain.size<4*1024*1024)
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE,key());c.updateAAD(aad(token))
        val encrypted=c.doFinal(plain)
        require(c.iv.size==12)
        val out=file.startWrite()
        try{out.write(c.iv);out.write(encrypted);file.finishWrite(out)}
        catch(e:Exception){file.failWrite(out);throw e}
    }
    @Synchronized fun read(token:String):JSONObject?=try{
        val bytes=file.openRead().use{it.readBytes()}
        require(bytes.size in 29..(4*1024*1024+64))
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes.copyOfRange(0,12)))
        c.updateAAD(aad(token))
        val data=JSONObject(String(c.doFinal(bytes.copyOfRange(12,bytes.size)),Charsets.UTF_8))
        require(boot()>=0 && data.getInt("boot")==boot())
        require(SystemClock.elapsedRealtime()-data.getLong("issued") in 0L..86400000L)
        require(data.getLong("uid")>0)
        data
    }catch(_:Exception){null}
}
