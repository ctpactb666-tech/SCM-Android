package com.scm.party
fun checkStaffAccess(): Int {
    var count=0
    fun verify(ok:Boolean) { check(ok); count++ }
    val admin=staffIdentity(1,"admin","session-a")!!
    val root=staffIdentity(1,"superadmin","session-a")!!
    val other=staffIdentity(2,"admin","session-a")!!
    val newSession=staffIdentity(1,"admin","session-b")!!
    verify(staffIdentity(0,"admin","session-a")==null)
    verify(staffIdentity(1,"user","session-a")==null)
    verify(staffIdentity(1,"admin",null)==null)
    verify(staffIdentity(1,"admin","")==null)
    verify(!StaffAccess().allows(admin))
    val pending=StaffAccess().begin(admin)
    verify(!pending.allows(admin))
    val granted=pending.success(pending.serial,true)
    verify(granted.allows(admin))
    verify(granted.retainOnNavigation(admin))
    verify(STAFF_TRUST_MS==30*60*1000L)
    val rootPending=StaffAccess().begin(root)
    val trusted=rootPending.success(rootPending.serial,true,1000L)
    verify(trusted.retainOnNavigation(root,1001L))
    verify(!trusted.allows(root,1000L+STAFF_TRUST_MS))
    verify(!trusted.retainOnNavigation(newSession,1001L))
    verify(!trusted.background().allows(root,1001L))
    verify(!granted.allows(root))
    verify(!granted.allows(other))
    verify(!granted.allows(newSession))
    verify(!granted.allows(null))
    verify(!granted.background().allows(admin))
    verify(!granted.lock().allows(admin))
    verify(!pending.success(pending.serial,false).allows(admin))
    verify(!pending.fail(pending.serial).allows(admin))
    verify(!pending.lock().success(pending.serial,true).allows(admin))
    val second=pending.begin(root)
    verify(!second.success(pending.serial,true).allows(admin))
    verify(second.success(second.serial,true).allows(root))
    verify(second.fail(pending.serial)==second)
    verify(pending.background()==pending)
    verify(!admin.toString().contains("session-a"))
    verify(granted.fail(granted.serial)==granted)
    val app=appIdentity(1,"session-a")!!
    val ordinary=appIdentity(2,"session-a")!!
    verify(appIdentity(0,"session-a")==null)
    verify(appIdentity(1,null)==null)
    val appPending=StaffAccess().begin(app)
    val appGranted=appPending.success(appPending.serial,true,1000L)
    verify(appGranted.allows(appIdentity(1,"session-a"),1000L+STAFF_TRUST_MS+1))
    verify(!appGranted.allows(ordinary,1001L))
    verify(!appGranted.allows(appIdentity(1,"session-b"),1001L))
    verify(!appGranted.background().allows(app,1001L))
    verify(!appGranted.lock().allows(app,1001L))
    return count
}
