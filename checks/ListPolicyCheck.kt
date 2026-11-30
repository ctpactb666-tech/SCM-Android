package com.scm.party

fun checkListPolicy(): Int {
    var count = 0
    fun verify(condition: Boolean) { check(condition); count++ }
    verify(listWindow(0, 0) == ListWindow(0, 1, 0, 0))
    verify(listWindow(1, 0) == ListWindow(0, 1, 0, 1))
    verify(listWindow(15, 0) == ListWindow(0, 1, 0, 15))
    verify(listWindow(16, 0) == ListWindow(0, 2, 0, 15))
    verify(listWindow(16, 1) == ListWindow(1, 2, 15, 16))
    verify(listWindow(16, 99) == ListWindow(1, 2, 15, 16))
    verify(listWindow(16, -2) == ListWindow(0, 2, 0, 15))
    verify(listWindow(14, 3) == ListWindow(0, 1, 0, 14))
    verify(listWindow(30, 1) == ListWindow(1, 2, 15, 30))
    verify(listWindow(31, 2) == ListWindow(2, 3, 30, 31))
    verify(listWindow(Int.MAX_VALUE, Int.MAX_VALUE).until == Int.MAX_VALUE)
    verify(runCatching { listWindow(-1, 0) }.isFailure)
    verify(runCatching { listWindow(1, 0, 0) }.isFailure)
    for (total in listOf(1, 15, 16, 31, 1000, 10000)) {
        val pages = listWindow(total, 0).pages
        val all = (0 until pages).flatMap { p -> listWindow(total, p).let { it.from until it.until } }
        verify(all == (0 until total).toList())
        verify((0 until pages).all { p -> listWindow(total,p).let { it.until - it.from <= SCM_LIST_PAGE_SIZE } })
    }
    verify(matchesParticipant("Иван", "#ABC", " иВаН "))
    verify(matchesParticipant("Иван", "#ABC", "abc"))
    verify(matchesParticipant("Иван", "#ABC", "   "))
    verify(!matchesParticipant("Иван", "#ABC", "Пётр"))
    verify(matchesParticipant("", "#XYZ", "xyz"))
    val entries = (1..1000).map { "Игрок $it" to "#TAG$it" }
    verify(entries.filter { matchesParticipant(it.first,it.second,"#TAG1000") }.size == 1)
    val filter = PeopleFilter("telegram", "Иван", 1)
    verify(filter == PeopleFilter("telegram", "Иван", 1))
    verify(filter != PeopleFilter("telegram", "Пётр", 1))
    verify(filter != PeopleFilter("no_registration", "Иван", 1))
    verify(filter != PeopleFilter("telegram", "Иван", 2))
    verify(staffActionLabel("invite") == "Приглашение")
    verify(staffActionLabel("round_close") == "Закрытие сбора")
    verify(staffActionLabel("release") == "Разблокировка")
    verify(staffActionLabel("unexpected") == "Операция")
    return count
}
