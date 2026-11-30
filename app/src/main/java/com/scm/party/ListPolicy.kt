package com.scm.party

internal const val SCM_LIST_PAGE_SIZE = 15

internal data class ListWindow(val page: Int, val pages: Int, val from: Int, val until: Int)

internal fun listWindow(total: Int, requestedPage: Int, size: Int = SCM_LIST_PAGE_SIZE): ListWindow {
    require(total >= 0 && size > 0)
    val pages = if (total == 0) 1 else (total - 1) / size + 1
    val page = requestedPage.coerceIn(0, pages - 1)
    val from = page * size
    return ListWindow(page, pages, from, from + minOf(size, total - from))
}

internal fun matchesParticipant(nickname: String, tag: String, query: String): Boolean {
    val term = query.trim()
    return term.isEmpty() || nickname.contains(term, ignoreCase = true) || tag.contains(term, ignoreCase = true)
}

// Keep a result tied to its submitted filter and local authorization generation.
internal data class PeopleFilter(val section: String, val query: String, val staffSerial: Long)

internal fun staffActionLabel(kind: String): String = when (kind) {
    "transfer" -> "Перенос"
    "block" -> "Блокировка"
    "release" -> "Разблокировка"
    "registration" -> "Регистрация"
    "invite" -> "Приглашение"
    "round_close" -> "Закрытие сбора"
    else -> "Операция"
}
