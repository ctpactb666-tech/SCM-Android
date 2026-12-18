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

/** Local private-message records only. Not a transport encryption protocol.
 * No cache eviction, plaintext fallback, or automatic deletion on authentication failure.
 * Call on an IO dispatcher after authenticating the account.
 */
internal class ScmPrivateVault(context:Context,private val uid:Long){
    init { require(uid>0) }
    private val root=File(context.noBackupFilesDir,"private_v1/$uid")
    private val alias="scm_private_v1_$uid"
    private fun key(create:Boolean):SecretKey{
        val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (store.getKey(alias,null) as? SecretKey)?.let{return it}
        check(create){"Private vault key unavailable"}
        check(!root.exists()||root.walkTopDown().none{it.isFile}){"Existing private vault key unavailable"}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun file(room:UUID,record:UUID)=File(File(root,room.toString()),"$record.bin")
    private fun aad(room:UUID,record:UUID)="scm-private-v1:$uid:$room:$record".toByteArray(Charsets.UTF_8)
    fun put(room:UUID,record:UUID,data:ByteArray)=synchronized(lock){
        require(data.size in 1..MAX_RECORD)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key(true))
        check(cipher.iv.size==12)
        cipher.updateAAD(aad(room,record))
        val encrypted=cipher.iv+cipher.doFinal(data)
        val target=file(room,record)
        check(target.parentFile?.let{it.isDirectory||it.mkdirs()}==true)
        val atomic=AtomicFile(target)
        val stream=atomic.startWrite()
        try{stream.write(encrypted);atomic.finishWrite(stream)}catch(e:Exception){atomic.failWrite(stream);throw e}
    }
    fun get(room:UUID,record:UUID):ByteArray?=synchronized(lock){
        val target=file(room,record)
        if(!target.exists()&&!File(target.path+".bak").exists())return@synchronized null
        val bytes=AtomicFile(target).openRead().use{input->
            val output=java.io.ByteArrayOutputStream()
            val buffer=ByteArray(8192)
            while(true){
                val count=input.read(buffer)
                if(count<0)break
                require(output.size()+count<=MAX_RECORD+28){"Private record exceeds size limit"}
                output.write(buffer,0,count)
            }
            val result=output.toByteArray()
            require(result.size in 29..(MAX_RECORD+28))
            result
        }
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(false),GCMParameterSpec(128,bytes.copyOfRange(0,12)))
        cipher.updateAAD(aad(room,record))
        cipher.doFinal(bytes,12,bytes.size-12)
    }
    fun remove(room:UUID,record:UUID)=synchronized(lock){AtomicFile(file(room,record)).delete()}
    fun records(room:UUID):List<UUID> = synchronized(lock){
        File(root,room.toString()).listFiles()?.mapNotNull{f->if(f.name.endsWith(".bin"))runCatching{UUID.fromString(f.name.removeSuffix(".bin"))}.getOrNull()else null}?:emptyList()
    }
    fun clearRoom(room:UUID):Boolean=synchronized(lock){File(root,room.toString()).deleteRecursively()}
    companion object{
        private val lock=Any()
        private const val MAX_RECORD=2*1024*1024
    }
}
