package com.scm.party

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class ScmChatRefreshPolicyTest {
    @Test fun cachedHomeOnlyAppearsAfterFailureOrStartupGrace(){
        assertFalse(scmShowOfflineHome(false,true,false,false))
        assertTrue(scmShowOfflineHome(false,true,true,false))
        assertTrue(scmShowOfflineHome(false,true,false,true))
        assertFalse(scmShowOfflineHome(true,true,true,true))
        assertFalse(scmShowOfflineHome(false,false,true,true))
    }
    @Test fun deltaFallbackNeverBypassesAccessOrRateLimits(){
        for(status in listOf(401,403,429))assertFalse(chatMayFallback(status))
        for(status in listOf(400,404,405,408,409,422,500,502,503,504))assertTrue(chatMayFallback(status))
    }
    @Test fun historyRetriesAreBounded(){
        assertEquals(2000L,chatHistoryRetryDelay(1))
        assertEquals(4000L,chatHistoryRetryDelay(2))
        assertEquals(8000L,chatHistoryRetryDelay(3))
        assertEquals(15000L,chatHistoryRetryDelay(4))
        assertEquals(15000L,chatHistoryRetryDelay(100))
    }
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
    @Test fun pushReleaseChecksDoNotOverloadFeedPolling(){
        assertTrue(scmShouldCheckRelease("",0,-1))
        assertFalse(scmShouldCheckRelease("",5000,0))
        assertTrue(scmShouldCheckRelease("",60000,0))
        assertFalse(scmShouldCheckRelease("background",90000,0))
        assertTrue(scmShouldCheckRelease("update:158",5000,0))
    }
    @Test fun backgroundPollingBackoffIsBounded(){
        assertEquals(15000L,scmBackgroundPollDelay(0))
        assertEquals(30000L,scmBackgroundPollDelay(1))
        assertEquals(60000L,scmBackgroundPollDelay(2))
        assertEquals(120000L,scmBackgroundPollDelay(3))
        assertEquals(120000L,scmBackgroundPollDelay(100))
    }
    @Test fun stalledDeltaRequiresSnapshot(){
        assertFalse(chatDeltaAdvanced(7,2,7,2))
        assertFalse(chatDeltaAdvanced(7,2,6,2))
        assertTrue(chatDeltaAdvanced(7,2,8,2))
        assertTrue(chatDeltaAdvanced(7,2,1,3))
    }
}
