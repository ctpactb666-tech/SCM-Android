@file:Suppress("DEPRECATION")
package com.scm.party

import android.util.Base64
import com.google.crypto.tink.*
import com.google.crypto.tink.hybrid.HybridConfig
import com.google.crypto.tink.hybrid.HybridKeyTemplates
import com.google.crypto.tink.signature.SignatureConfig
import com.google.crypto.tink.signature.SignatureKeyTemplates
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import java.util.UUID
import org.json.JSONObject

internal fun ByteArray.direct64():String=Base64.encodeToString(this,Base64.NO_WRAP)
internal fun String.directBytes():ByteArray=Base64.decode(this,Base64.NO_WRAP)
internal fun directCode(bundle:String):String=MessageDigest.getInstance("SHA-256")
    .digest(bundle.directBytes()).joinToString(""){"%02x".format(it.toInt() and 255)}.chunked(8).joinToString(" ")

internal class ScmDirectCrypto private constructor(private val box:KeysetHandle,private val signer:KeysetHandle){
    val bundle=pack(box.publicKeysetHandle,signer.publicKeysetHandle,true).direct64()
    private val open=box.getPrimitive(HybridDecrypt::class.java)
    private val sign=signer.getPrimitive(PublicKeySign::class.java)
    private fun peer(bundle:String,name:String):KeysetHandle=KeysetHandle.readNoSecret(
        BinaryKeysetReader.withBytes(JSONObject(bundle.directBytes().decodeToString()).getString(name).directBytes()))
    fun seal(remote:String,context:ByteArray,body:ByteArray):ByteArray{
        val signature=sign.sign(context+body)
        val out=ByteArrayOutputStream()
        DataOutputStream(out).use{it.writeShort(signature.size);it.write(signature);it.write(body)}
        return peer(remote,"box").getPrimitive(HybridEncrypt::class.java).encrypt(out.toByteArray(),context)
    }
    fun unseal(remote:String,context:ByteArray,packet:ByteArray):ByteArray{
        val input=DataInputStream(open.decrypt(packet,context).inputStream())
        val signature=ByteArray(input.readUnsignedShort().also{require(it in 1..128)})
        input.readFully(signature)
        val body=input.readBytes()
        peer(remote,"sign").getPrimitive(PublicKeyVerify::class.java).verify(signature,context+body)
        return body
    }
    companion object{
        private fun pack(box:KeysetHandle,signer:KeysetHandle,publicOnly:Boolean):ByteArray{
            fun encode(handle:KeysetHandle):String{
                val out=ByteArrayOutputStream()
                val writer=BinaryKeysetWriter.withOutputStream(out)
                if(publicOnly)handle.writeNoSecret(writer) else CleartextKeysetHandle.write(handle,writer)
                return out.toByteArray().direct64()
            }
            return JSONObject().put("box",encode(box)).put("sign",encode(signer)).toString().toByteArray()
        }
        @Synchronized fun load(vault:ScmPrivateVault):ScmDirectCrypto{
            HybridConfig.register()
            SignatureConfig.register()
            val room=UUID.nameUUIDFromBytes("scm-direct-v1-identity".toByteArray())
            val slot=UUID.nameUUIDFromBytes("keysets".toByteArray())
            val saved=vault.get(room,slot)
            if(saved!=null){
                val json=JSONObject(saved.decodeToString())
                fun read(key:String)=CleartextKeysetHandle.read(BinaryKeysetReader.withBytes(json.getString(key).directBytes()))
                return ScmDirectCrypto(read("box"),read("sign"))
            }
            val box=KeysetHandle.generateNew(HybridKeyTemplates.ECIES_P256_HKDF_HMAC_SHA256_AES128_GCM)
            val signer=KeysetHandle.generateNew(SignatureKeyTemplates.ECDSA_P256)
            vault.put(room,slot,pack(box,signer,false))
            return ScmDirectCrypto(box,signer)
        }
    }
}
