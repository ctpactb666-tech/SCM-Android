package com.scm.party

// Local screen protection only. Server-side role checks remain mandatory.
internal data class StaffIdentity(val userId: Long, val role: String, private val session: String) {
    override fun toString() = "StaffIdentity($userId, $role)"
}
internal fun staffIdentity(userId: Long, role: String?, session: String?): StaffIdentity? =
    if (userId > 0 && isStaffRole(role) && !session.isNullOrBlank()) StaffIdentity(userId, role!!, session) else null

internal data class StaffAccess(val grant: StaffIdentity? = null, val pending: StaffIdentity? = null, val serial: Long = 0) {
    fun allows(identity: StaffIdentity?) = identity != null && grant == identity
    fun begin(identity: StaffIdentity) = StaffAccess(pending = identity, serial = serial + 1)
    fun success(ticket: Long, foreground: Boolean): StaffAccess =
        if (ticket != serial || pending == null) this
        else if (!foreground) lock() else StaffAccess(grant = pending, serial = serial)
    fun fail(ticket: Long): StaffAccess = if (ticket == serial && pending != null) lock() else this
    fun lock() = StaffAccess(serial = serial + 1)
    // System credential UI may itself temporarily stop the Activity. Never
    // retain an existing grant, but allow a genuine outstanding prompt result.
    fun background() = if (grant != null) lock() else this
}
