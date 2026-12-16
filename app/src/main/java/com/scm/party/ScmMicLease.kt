package com.scm.party

/** Process-wide exclusive microphone ownership; release only by the acquiring owner. */
internal object ScmMicLease {
    private var owner: Any? = null
    @Synchronized fun busy(): Boolean = owner != null
    @Synchronized fun acquire(key: Any): Boolean {
        if(owner != null) return false
        owner = key
        return true
    }
    @Synchronized fun release(key: Any) { if(owner === key) owner = null }
}
