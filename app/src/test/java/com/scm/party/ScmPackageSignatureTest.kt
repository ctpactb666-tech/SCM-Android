package com.scm.party

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScmPackageSignatureTest {
    private val official="ab".repeat(32)
    private val foreign="cd".repeat(32)

    @Test fun acceptsOnlyTheConfiguredSingleReleaseSigner(){
        assertTrue(ScmPackageSignature.validSigner("com.scm.party",official,setOf(official),false))
        assertFalse(ScmPackageSignature.validSigner("com.scm.party",official,setOf(foreign),false))
        assertFalse(ScmPackageSignature.validSigner("com.scm.party",official,setOf(official,foreign),false))
        assertFalse(ScmPackageSignature.validSigner("com.scm.party",official,emptySet(),false))
        assertFalse(ScmPackageSignature.validSigner("com.other",official,setOf(official),false))
        assertFalse(ScmPackageSignature.validSigner("com.scm.party",official,setOf(official),true))
        assertFalse(ScmPackageSignature.validSigner("com.scm.party","",setOf(official),false))
    }
}
