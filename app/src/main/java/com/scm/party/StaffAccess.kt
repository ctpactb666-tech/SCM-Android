package com.scm.party

// Local screen protection only. Server-side role checks remain mandatory.
internal data class StaffIdentity(val userId: Long, val role: String, private val session: String) {
    override fun toString() = "StaffIdentity($userId, $role)"
}
internal fun staffIdentity(userId: Long, role: String?, session: String?): StaffIdentity? =
    if (userId > 0 && isStaffRole(role) && !session.isNullOrBlank()) StaffIdentity(userId, role!!, session) else null

// The application unlock is bound to the authenticated user and session,
 // not to their current role. Live server authorization still governs staff actions.
internal fun appIdentity(userId:Long,session:String?):StaffIdentity? =
    if(userId>0&&!session.isNullOrBlank())StaffIdentity(userId,"app",session) else null

internal const val STAFF_TRUST_MS = 30 * 60 * 1000L
internal fun staffClock() = System.nanoTime() / 1_000_000L
internal data class StaffAccess(val grant: StaffIdentity? = null, val pending: StaffIdentity? = null, val serial: Long = 0, val expiresAt: Long = 0) {
    fun allows(identity: StaffIdentity?, now:Long=staffClock()) = identity != null && grant == identity && now < expiresAt
    fun retainOnNavigation(identity:StaffIdentity?,now:Long=staffClock()) = allows(identity,now)
    fun begin(identity: StaffIdentity) = StaffAccess(pending = identity, serial = serial + 1)
    fun success(ticket: Long, foreground: Boolean, now:Long=staffClock()): StaffAccess =
        if (ticket != serial || pending == null) this
        else if (!foreground) lock() else StaffAccess(grant = pending, serial = serial, expiresAt = if(pending.role=="app") Long.MAX_VALUE else now + STAFF_TRUST_MS)
    fun fail(ticket: Long): StaffAccess = if (ticket == serial && pending != null) lock() else this
    fun lock() = StaffAccess(serial = serial + 1)
    // System credential UI may itself temporarily stop the Activity. Never
    // retain an existing grant, but allow a genuine outstanding prompt result.
    fun background() = if (grant != null) lock() else this
}

// Routine collection work is not the privileged administrative settings panel.
internal fun collectionWorkAllowed(role:String?,section:String):Boolean =
    isStaffRole(role) && section in setOf("create","inbox","receipts","topup","current_receipts")
