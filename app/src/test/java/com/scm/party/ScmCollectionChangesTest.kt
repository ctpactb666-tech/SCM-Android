package com.scm.party

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class ScmCollectionChangesTest {
    @Test fun changesDuringRefreshTriggerAnotherFetch() = runBlocking {
        val events=MutableStateFlow(0L)
        val started=CompletableDeferred<Unit>()
        val resume=CompletableDeferred<Unit>()
        val second=CompletableDeferred<Unit>()
        var calls=0
        val job=launch(start=CoroutineStart.UNDISPATCHED){
            scmConsumeCollectionChanges(events){
                calls++
                if(calls==1){started.complete(Unit);resume.await()}
                if(calls==2)second.complete(Unit)
            }
        }
        try {
            withTimeout(3000L){
                events.value=1L
                started.await()
                events.value=2L
                events.value=3L
                resume.complete(Unit)
                second.await()
                assertEquals(2,calls)
            }
        }finally{job.cancelAndJoin()}
    }
}
