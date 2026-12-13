package com.scm.party

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoldSessionRejectionTest {
    @Test fun onlyAuthenticatedSessionRevocationTriggersSignout(){
        assertTrue(goldSessionRejected(401,"unauthorized","session"))
        assertTrue(goldSessionRejected(401,"","session"))
        assertTrue(goldSessionRejected(403,"access_denied","session"))
        assertFalse(goldSessionRejected(403,"forbidden","session"))
        assertFalse(goldSessionRejected(403,"edit_window_expired","session"))
        assertFalse(goldSessionRejected(401,"invalid_signature","session"))
        assertFalse(goldSessionRejected(401,"invalid_credentials","session"))
        assertFalse(goldSessionRejected(500,"access_denied","session"))
        assertFalse(goldSessionRejected(401,"unauthorized",null))
        assertFalse(goldSessionRejected(401,"unauthorized",""))
    }
}
