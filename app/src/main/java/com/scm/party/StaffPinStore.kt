package com.scm.party

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

internal fun validStaffPin(pin:String)=pin.length==4&&pin.all{it in '0'..'9'}

/** Device-local screen protection; never replaces server-side authorization. */
internal class StaffPinStore(context:Context){
    private val prefs=context.getSharedPreferences("scm_staff_pin_v1",Context.MODE_PRIVATE)
    private fun key():SecretKey{
        val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (store.getKey("scm_staff_pin_hmac_v1",null) as? SecretKey)?.let{return it}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256,"AndroidKeyStore").apply{
            init(KeyGenParameterSpec.Builder("scm_staff_pin_hmac_v1",KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY).build())
        }.generateKey()
    }
    private fun digest(uid:Long,salt:ByteArray,pin:String):ByteArray=Mac.getInstance("HmacSHA256").apply{init(key());update(uid.toString().toByteArray());update(salt)}.doFinal(pin.toByteArray())
    private fun field(uid:Long,suffix:String)="${uid}_$suffix"
    @Synchronized fun has(uid:Long)=prefs.contains(field(uid,"hash"))
    @Synchronized fun create(uid:Long,pin:String):String?{
        if(!validStaffPin(pin)||has(uid))return "PIN уже создан или недопустим."
        val salt=ByteArray(16).also{SecureRandom().nextBytes(it)}
        val hash=digest(uid,salt,pin)
        check(prefs.edit().putString(field(uid,"salt"),Base64.encodeToString(salt,Base64.NO_WRAP))
            .putString(field(uid,"hash"),Base64.encodeToString(hash,Base64.NO_WRAP)).commit())
        return null
    }
    @Synchronized fun verify(uid:Long,pin:String):String?{
        if(!validStaffPin(pin)||!has(uid))return "PIN не настроен."
        val now=System.currentTimeMillis()
        val until=prefs.getLong(field(uid,"until"),0)
        if(until>now)return "Слишком много попыток. Повторите через ${((until-now+59999)/60000).coerceAtLeast(1)} мин."
        val failures=if(until!=0L)0 else prefs.getInt(field(uid,"failures"),0)
        val salt=Base64.decode(prefs.getString(field(uid,"salt"),null)?:error("salt"),Base64.NO_WRAP)
        val expected=Base64.decode(prefs.getString(field(uid,"hash"),null)?:error("hash"),Base64.NO_WRAP)
        if(MessageDigest.isEqual(expected,digest(uid,salt,pin))){
            check(prefs.edit().remove(field(uid,"failures")).remove(field(uid,"until")).commit());return null
        }
        val count=failures+1
        check(prefs.edit().putInt(field(uid,"failures"),count).putLong(field(uid,"until"),if(count>=5)now+300000 else 0).commit())
        return if(count>=5)"Пять неверных попыток. Повторите через 5 минут." else "Неверный PIN. Осталось попыток: ${5-count}."
    }
}
