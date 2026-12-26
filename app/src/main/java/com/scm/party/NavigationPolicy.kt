package com.scm.party

internal enum class ScmPage(val label: String) {
    HOME("Главная"), COLLECTIONS("Сборы"), CHAT("Чаты"), NOTIFICATIONS("Уведомления"), PROFILE("Профиль"), SETTINGS("Настройки"), STAFF("Управление")
}

internal fun isStaffRole(role: String?) = role == "admin" || role == "superadmin"
// SCM Party is a collection-management client, not SCM Bank or SCM Games.
private val partyPages = listOf(ScmPage.HOME, ScmPage.COLLECTIONS, ScmPage.CHAT, ScmPage.NOTIFICATIONS, ScmPage.PROFILE, ScmPage.SETTINGS)
internal fun allowedPages(role: String?): List<ScmPage> =
    if (isStaffRole(role)) partyPages + ScmPage.STAFF else partyPages
internal fun permittedPage(page: ScmPage, role: String?) = if (page in allowedPages(role)) page else ScmPage.HOME
internal fun validCollectionSlot(slot: Int) = if (slot in 1..2) slot else 0

internal fun roleLabel(role: String) = when (role) { "donat" -> "Дилер"; "ruby" -> "Спонсор"; "guest" -> "Гость"; else -> "Заявка" }
internal fun sourceLabel(source: String) = when (source) { "android" -> "Android"; "telegram" -> "Telegram"; else -> "Источник не определён" }
internal fun receiptLabel(status: String) = when (status) {
    "approved" -> "Подтверждён"; "pending" -> "На проверке"; "rejected" -> "Отклонён"
    "not_submitted" -> "Ожидает подтверждения"; "redeemed_e" -> "Оплачено Е"
    "not_required" -> "Не требуется"; "none", "" -> "Нет чека"; else -> "Уточняется"
}

// UI labels only. The protocol and server authorization names are unchanged.
internal fun staffRoleLabel(role: String?) = when(role) {
    "superadmin" -> "Администратор"
    "admin" -> "Модератор"
    "user" -> "Пользователь"
    else -> "Статус не указан"
}
internal enum class StaffSection { COLLECTIONS, PEOPLE, REPORTS, RELEASES }
internal fun staffSections(role: String?, reports: Boolean): List<StaffSection> = when(role) {
    "superadmin" -> listOf(StaffSection.COLLECTIONS, StaffSection.PEOPLE) +
        (if(reports) listOf(StaffSection.REPORTS) else emptyList()) + StaffSection.RELEASES
    "admin" -> listOf(StaffSection.COLLECTIONS, StaffSection.PEOPLE)
    else -> emptyList()
}

internal fun mainNavigation() = listOf(ScmPage.HOME, ScmPage.COLLECTIONS, ScmPage.CHAT, ScmPage.SETTINGS)

// A complete horizontal swipe moves exactly one tab and never wraps at the ends.
internal fun adjacentMainPage(page: ScmPage, distanceDp: Float): ScmPage? {
    if (!distanceDp.isFinite() || kotlin.math.abs(distanceDp) < 72f) return null
    val pages = mainNavigation()
    val index = pages.indexOf(page)
    if (index < 0) return null
    return pages.getOrNull(index + if (distanceDp < 0) 1 else -1)
}
