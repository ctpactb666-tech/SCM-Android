package com.scm.party

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature

/** Installation-bound signing key. Never export the private key or use it as an account password. */
internal object ScmTrustedDeviceKey {
    private const val ALIAS = "scm_trusted_device_ec_v1"
    private const val FLAGS = Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP

    @Synchronized private fun keyPair(): KeyPair {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getEntry(ALIAS, null)
        if (existing != null) {
            require(existing is KeyStore.PrivateKeyEntry) { "Invalid device signing key" }
            return KeyPair(existing.certificate.publicKey, existing.privateKey)
        }
        return KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
            initialize(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                .setAlgorithmParameterSpec(java.security.spec.ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build())
        }.generateKeyPair()
    }

    fun publicKey(): String = Base64.encodeToString(keyPair().public.encoded, FLAGS)

    fun fingerprint(): String = MessageDigest.getInstance("SHA-256")
        .digest(keyPair().public.encoded).joinToString("") { "%02x".format(it.toInt() and 255) }

    /** Sign only a typed, server-issued challenge. Never sign arbitrary server text. */
    fun sign(uid: Long, generation: String, purpose: String, requestId: String, nonce: String): String {
        val pair = keyPair()
        val signerFingerprint = MessageDigest.getInstance("SHA-256").digest(pair.public.encoded)
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        val payload = scmDeviceChallengePayload(uid, generation, purpose, requestId, nonce, signerFingerprint)
        return Base64.encodeToString(Signature.getInstance("SHA256withECDSA").run {
            initSign(pair.private)
            update(payload)
            sign()
        }, FLAGS)
    }
}

internal fun scmDeviceChallengePayload(uid: Long, generation: String, purpose: String, requestId: String, nonce: String, fingerprint: String): ByteArray {
    require(uid > 0)
    require(generation.matches(Regex("[A-Za-z0-9_-]{0,64}")))
    require(purpose in setOf("enroll", "login", "approve", "deny", "verify_code", "revoke", "rebind"))
    require(requestId.matches(Regex("[0-9a-f]{32}")))
    require(nonce.matches(Regex("[A-Za-z0-9_-]{43}")))
    require(fingerprint.matches(Regex("[0-9a-f]{64}")))
    return listOf("SCM-DEVICE-V1", uid.toString(), generation, purpose, requestId, nonce, fingerprint)
        .joinToString("\n").toByteArray(Charsets.UTF_8)
}
