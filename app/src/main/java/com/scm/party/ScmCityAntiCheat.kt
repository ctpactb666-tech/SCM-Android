package com.scm.party

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Debug
import android.os.SystemClock
import java.security.MessageDigest
import kotlin.math.*

internal class ScmCityAntiCheat {
    data class Finding(val code:String,val severe:Boolean)
    private var lastTime=SystemClock.elapsedRealtime()
    private var lastX:Float?=null
    private var lastY:Float?=null
    fun reset(){lastX=null;lastY=null;lastTime=SystemClock.elapsedRealtime()}
    fun inspect(x:Float,y:Float,speed:Float,fuel:Float,cap:Float,width:Float,height:Float):List<Finding>{
        val findings=mutableListOf<Finding>()
        val now=SystemClock.elapsedRealtime()
        val dt=(now-lastTime).coerceAtLeast(0L)/1000f
        if(!listOf(x,y,speed,fuel,cap,width,height).all{it.isFinite()} ||
            x !in 0f..width || y !in 0f..height || fuel !in 0f..100f ||
            cap !in 0f..400f || abs(speed)>cap*1.15f+5f) {
            findings.add(Finding("simulation_bounds",true))
        }
        val px=lastX;val py=lastY
        if(px!=null && py!=null && dt in 0f..2f &&
            hypot(x-px,y-py)>max(58f,cap)*dt*1.3f+100f)
            findings.add(Finding("movement_anomaly",false))
        if(Debug.isDebuggerConnected() || Debug.waitingForDebugger())
            findings.add(Finding("debugger_present",false))
        lastX=x;lastY=y;lastTime=now
        return findings
    }
    companion object {
        @Suppress("DEPRECATION")
        fun signingCheck(context:Context, trustedSha256:Set<String>):Finding? {
            if(trustedSha256.isEmpty()) return Finding("signing_pin_not_configured",false)
            return try {
                val pm=context.packageManager
                val signatures=if(Build.VERSION.SDK_INT>=28)
                    pm.getPackageInfo(context.packageName,PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
                else pm.getPackageInfo(context.packageName,PackageManager.GET_SIGNATURES).signatures
                val actual=signatures.orEmpty().map{signature->
                    MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString(""){ "%02x".format(it.toInt() and 255) }
                }.toSet()
                if(actual.isEmpty() || !actual.all{it in trustedSha256}) Finding("signature_mismatch",true) else null
            }catch(_:Exception){Finding("signature_unavailable",false)}
        }
    }
}
