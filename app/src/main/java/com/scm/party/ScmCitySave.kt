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
import org.json.JSONObject

internal class ScmCitySave(context: Context, private val uid: Long) {
    init { require(uid > 0) }
    private val alias = "scm_city_local_v1_$uid"
    private val file = AtomicFile(File(context.noBackupFilesDir,"city_practice_$uid.bin"))
    private val aad = "SCM-CITY-PRACTICE-v1:$uid".toByteArray(Charsets.UTF_8)
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias,null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true).build())
        }.generateKey()
    }
    @Synchronized fun write(x: Float,y: Float,heading: Float,model: String,fuel: Float) {
        require(listOf(x,y,heading,fuel).all { it.isFinite() })
        require(fuel in 0f..100f)
        require(model in MODELS)
        val plain=JSONObject().put("version",1).put("x",x.toDouble()).put("y",y.toDouble())
            .put("heading",heading.toDouble()).put("model",model).put("fuel",fuel.toDouble()).toString().toByteArray(Charsets.UTF_8)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key())
        cipher.updateAAD(aad)
        val encrypted=cipher.doFinal(plain)
        val iv=cipher.iv
        require(iv.size==12)
        val output=file.startWrite()
        try {
            output.write(iv)
            output.write(encrypted)
            file.finishWrite(output)
        } catch(e: Exception) { file.failWrite(output); throw e }
    }
    @Synchronized fun read(): JSONObject? {
        return try {
            val bytes=file.openRead().use { it.readBytes() }
            require(bytes.size in 29..4096)
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes.copyOfRange(0,12)))
            cipher.updateAAD(aad)
            val value=JSONObject(String(cipher.doFinal(bytes.copyOfRange(12,bytes.size)),Charsets.UTF_8))
            require(value.getInt("version")==1 && value.getString("model") in MODELS)
            require(listOf("x","y","heading","fuel").all { value.getDouble(it).isFinite() })
            require(value.getDouble("fuel") in 0.0..100.0)
            value
        } catch(_: Exception) { null }
    }
    companion object {
        private val MODELS=setOf("compact","sedan","sport","g_class","gt_r","hyper")
    }
}
