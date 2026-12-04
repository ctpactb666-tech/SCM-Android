package com.scm.party

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** In-memory snapshots owned by one authenticated UI session. Never persisted. */
internal class ReceiptSessionSnapshots{
    private val ownLock=Mutex()
    private val staffLock=Mutex()
    var own:JSONObject?=null
        private set
    var staff:JSONObject?=null
        private set
    private var ownAt=0L
    private var staffAt=0L
    private var revision=0L
    fun invalidate(){revision++;ownAt=0;staffAt=0}
    fun forgetStaff(){revision++;staff=null;staffAt=0}
    suspend fun own(fetch:suspend ()->JSONObject):JSONObject=ownLock.withLock{
        val before=android.os.SystemClock.elapsedRealtime()
        val cached=own
        if(cached!=null&&ownAt>0&&before-ownAt<1500L)return@withLock cached
        val epoch=revision
        val fresh=fetch()
        if(epoch==revision){own=fresh;ownAt=android.os.SystemClock.elapsedRealtime()}
        fresh
    }
    suspend fun staff(fetch:suspend ()->JSONObject):JSONObject=staffLock.withLock{
        val before=android.os.SystemClock.elapsedRealtime()
        val cached=staff
        if(cached!=null&&staffAt>0&&before-staffAt<1500L)return@withLock cached
        val epoch=revision
        val fresh=fetch()
        if(epoch==revision){staff=fresh;staffAt=android.os.SystemClock.elapsedRealtime()}
        fresh
    }
}
internal val LocalReceiptSessionSnapshots=staticCompositionLocalOf<ReceiptSessionSnapshots?>{null}
