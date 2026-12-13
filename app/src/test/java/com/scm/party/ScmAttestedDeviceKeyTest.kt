package com.scm.party

import org.junit.Assert.*
import org.junit.Test

class ScmAttestedDeviceKeyTest {
    @Test fun serverNonceIsUsedVerbatimAndAliasIsBoundToRequest(){
        val request="ab".repeat(16)
        val nonce="A".repeat(43)
        val (alias,bytes)=scmAttestationParameters(request,nonce)
        assertEquals("scm_attest_$request",alias)
        assertArrayEquals(nonce.toByteArray(Charsets.US_ASCII),bytes)
    }

    @Test fun malformedInputIsRejected(){
        for((request,nonce) in listOf("../bad" to "A".repeat(43),"a".repeat(32) to "A".repeat(42),"a".repeat(32) to "я".repeat(43))){
            try{scmAttestationParameters(request,nonce);fail("invalid input accepted")}
            catch(_:IllegalArgumentException){}
        }
    }
}
