package com.scm.party

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class ScmChatRefreshPolicyTest {
    @Test fun reconnectBackoffIsBounded(){
        assertEquals(5000L,chatReconnectDelay(0))
        assertEquals(10000L,chatReconnectDelay(1))
        assertEquals(20000L,chatReconnectDelay(2))
        assertEquals(30000L,chatReconnectDelay(3))
        assertEquals(30000L,chatReconnectDelay(100))
    }
    @Test fun homeRetryBackoffRecoversAfterSuccess(){
        assertEquals(5000L,scmHomeRefreshDelay(false,0))
        assertEquals(30000L,scmHomeRefreshDelay(true,0))
        assertEquals(5000L,scmHomeRefreshDelay(false,1))
        assertEquals(10000L,scmHomeRefreshDelay(false,2))
        assertEquals(20000L,scmHomeRefreshDelay(true,3))
        assertEquals(40000L,scmHomeRefreshDelay(true,4))
        assertEquals(60000L,scmHomeRefreshDelay(true,5))
        assertEquals(60000L,scmHomeRefreshDelay(false,100))
    }
    @Test fun stalledDeltaRequiresSnapshot(){
        assertFalse(chatDeltaAdvanced(7,2,7,2))
        assertFalse(chatDeltaAdvanced(7,2,6,2))
        assertTrue(chatDeltaAdvanced(7,2,8,2))
        assertTrue(chatDeltaAdvanced(7,2,1,3))
    }
}
