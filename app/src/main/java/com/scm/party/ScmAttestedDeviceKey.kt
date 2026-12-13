package com.scm.party

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.spec.ECGenParameterSpec

/** Experimental key generation only: a certificate chain is not proof until the server validates it. */
internal object ScmAttestedDeviceKey {
    private const val FLAGS = Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP

    @Synchronized fun create(requestId:String,nonce:String):List<String>{
        val (alias,challenge)=scmAttestationParameters(requestId,nonce)
        val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        require(!store.containsAlias(alias)){"Attestation key already exists"}
        try{
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC,"AndroidKeyStore").apply{
                initialize(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .setAttestationChallenge(challenge)
                    .build())
            }.generateKeyPair()
            val chain=store.getCertificateChain(alias) ?: error("Attestation unavailable")
            require(chain.size in 2..8){"Attestation unavailable"}
            return chain.map{certificate->
                val encoded=certificate.encoded
                require(encoded.size in 1..16384){"Invalid certificate"}
                Base64.encodeToString(encoded,FLAGS)
            }
        }catch(e:Exception){
            store.deleteEntry(alias)
            throw e
        }
    }

    @Synchronized fun delete(requestId:String){
        require(requestId.matches(Regex("[0-9a-f]{32}")))
        KeyStore.getInstance("AndroidKeyStore").apply{load(null)}.deleteEntry("scm_attest_$requestId")
    }
}

/** Exact ASCII nonce used by the server; never use a client-supplied result as a verdict. */
internal fun scmAttestationParameters(requestId:String,nonce:String):Pair<String,ByteArray>{
    require(requestId.matches(Regex("[0-9a-f]{32}")))
    require(nonce.matches(Regex("[A-Za-z0-9_-]{43}")))
    return "scm_attest_$requestId" to nonce.toByteArray(Charsets.US_ASCII)
}
