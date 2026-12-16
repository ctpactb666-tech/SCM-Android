package com.scm.party

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class ScmMicLeaseTest {
    @Test fun onlyOwnerCanRelease() {
        val voice = Any()
        val radio = Any()
        try {
            assertTrue(ScmMicLease.acquire(voice))
            assertFalse(ScmMicLease.acquire(radio))
            ScmMicLease.release(radio)
            assertTrue(ScmMicLease.busy())
            ScmMicLease.release(voice)
            assertTrue(ScmMicLease.acquire(radio))
            ScmMicLease.release(voice)
            assertTrue(ScmMicLease.busy())
        } finally {
            ScmMicLease.release(voice)
            ScmMicLease.release(radio)
        }
        assertFalse(ScmMicLease.busy())
    }

    @Test fun concurrentRequestsHaveOneWinner() {
        val keys = List(8) { Any() }
        val start = CountDownLatch(1)
        val wins = AtomicInteger()
        val threads = keys.map { key ->
            Thread {
                start.await()
                if (ScmMicLease.acquire(key)) wins.incrementAndGet()
            }.apply { start() }
        }
        try {
            start.countDown()
            threads.forEach { it.join(5000); assertFalse(it.isAlive) }
            assertEquals(1, wins.get())
        } finally {
            keys.forEach { ScmMicLease.release(it) }
        }
        assertFalse(ScmMicLease.busy())
    }
}
