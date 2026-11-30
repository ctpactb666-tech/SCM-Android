package com.scm.party

fun checkRolePresentation(): Int {
    var count = 0
    fun verify(value: Boolean) { check(value); count++ }
    verify(placeCaption(null) == "Места уточняются")
    verify(placeCaption(-1) == "Места уточняются")
    verify(placeCaption(0) == "Нет свободных мест")
    verify(placeCaption(5) == "Свободно: 5")
    for (open in listOf(false,true)) for (offer in listOf(false,true)) for (free in listOf(null,-1,0,1)) for (blocked in listOf(false,true)) {
        verify(paidRoleEnabled(open,offer,free,blocked) == (open && offer && free != 0 && !blocked))
    }
    verify(roleAvailability(false,1,true,false)=="Сбор закрыт")
    verify(roleAvailability(true,0,true,false)=="Нет свободных мест")
    verify(roleAvailability(true,2,false,false).contains("профиля"))
    verify(roleAvailability(true,2,true,true).contains("операцию"))
    verify(roleAvailability(true,2,true,false)=="Свободно: 2")
    verify(guestAvailability("random",2,1,false).contains("рандомайзером"))
    verify(guestAvailability("none",2,1,false).contains("отключён"))
    verify(guestAvailability("e",0,1,false)=="Нет свободных мест")
    verify(guestAvailability("e",2,0,false).contains("профиля"))
    verify(guestAvailability("legacy",2,1,true).contains("операцию"))
    verify(guestAvailability("e",2,1,false).endsWith(": 1"))
    for (mode in listOf("e","legacy","random","none","")) {
        verify(guestRoleEnabled(true,true,mode,1,1,false)==(mode !in listOf("none","random")))
        verify(!guestRoleEnabled(false,true,mode,1,1,false))
        verify(!guestRoleEnabled(true,false,mode,1,1,false))
        verify(!guestRoleEnabled(true,true,mode,0,1,false))
        verify(!guestRoleEnabled(true,true,mode,1,0,false))
        verify(!guestRoleEnabled(true,true,mode,1,1,true))
    }
    verify(guestRoleEnabled(true,true,"e",null,1,false))
    return count
}
