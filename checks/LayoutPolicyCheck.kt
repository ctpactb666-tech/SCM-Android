package com.scm.party

internal fun checkLayoutPolicy(): Int {
    var count = 0
    fun verify(condition: Boolean) { check(condition); count++ }
    for (w in listOf(280, 320, 360, 412, 559)) for (h in listOf(300, 479, 480, 800)) verify(!useSideNavigation(w,h))
    for (w in listOf(560, 600, 719)) { verify(useSideNavigation(w,479)); verify(!useSideNavigation(w,480)) }
    for (w in listOf(720, 840, 1200)) for (h in listOf(300, 480, 900)) verify(useSideNavigation(w,h))
    verify(!useRoundColumns(559)); verify(!useRoundColumns(599)); verify(useRoundColumns(600)); verify(useRoundColumns(840))
    for (w in listOf(280,320,360,412,599,600,720,840,1200)) for (wide in listOf(false,true)) {
        val size = dialogWidth(w,wide)
        verify(size in 1..w-24)
        verify(size <= if(wide) 780 else 560)
    }
    verify(dialogWidth(360,false)==336); verify(dialogWidth(840,true)==780); verify(dialogWidth(840,false)==560)
    for (w in listOf(0, 200, 275)) verify(!useCompactPlaces(w))
    for (w in listOf(276, 320, 600, 1200)) verify(useCompactPlaces(w))
    verify(placeCountLabel(-1)=="—"); verify(placeCountLabel(-10)=="—")
    verify(placeCountLabel(0)=="0 · Нет мест"); verify(placeCountLabel(1)=="1"); verify(placeCountLabel(1000)=="1000")
    for (role in listOf("user", "admin", "superadmin", null)) {
        verify(ScmPage.NOTIFICATIONS in allowedPages(role))
        verify(permittedPage(ScmPage.NOTIFICATIONS,role)==ScmPage.NOTIFICATIONS)
    }
    for (w in listOf(280,320,399,400,720)) for (page in ScmPage.entries) {
        verify(navLabel(page,5,w).isNotBlank())
        verify(navLabel(page,4,w)==page.label)
    }
    for (r in listOf(false,true)) for(t in listOf(false,true)) for(d in listOf(false,true))
        verify(hasParticipantActions(r,t,d)==(r||t||d))
    verify(useCompactPlaces(320,1.2f)); verify(!useCompactPlaces(320,1.21f)); verify(!useCompactPlaces(1200,2f))
    verify(navLabel(ScmPage.NOTIFICATIONS,5,320)=="Уведом."); verify(navLabel(ScmPage.STAFF,5,320)=="Управл.")
    verify(navLabel(ScmPage.NOTIFICATIONS,5,400)=="Уведомления")
    return count
}
