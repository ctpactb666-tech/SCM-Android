package com.scm.party

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

/** Local defense in depth. Server-side attestation is still required. */
internal object ScmPackageSignature {
    fun validSigner(packageName:String, expected:String, signers:Set<String>, debuggable:Boolean):Boolean =
        !debuggable && packageName=="com.scm.party" &&
            expected.matches(Regex("[0-9a-f]{64}")) && signers.size==1 && signers.single()==expected

    fun permitsStartup(context:Context):Boolean {
        if(BuildConfig.DEBUG) return true
        return runCatching {
            val flags=if(Build.VERSION.SDK_INT>=28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
            val info=context.packageManager.getPackageInfo(context.packageName,flags)
            val signatures=(if(Build.VERSION.SDK_INT>=28) info.signingInfo?.apkContentsSigners else info.signatures).orEmpty()
            val digests=signatures.map{sig->MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString(""){"%02x".format(it.toInt() and 255)}}.toSet()
            val debuggable=(requireNotNull(info.applicationInfo).flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0
            validSigner(info.packageName,BuildConfig.SCM_RELEASE_SIGNER_SHA256,digests,debuggable)
        }.getOrDefault(false)
    }
}
